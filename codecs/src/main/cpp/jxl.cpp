// JPEG XL.
#include <jxl/cms.h>
#include <jxl/codestream_header.h>
#include <jxl/color_encoding.h>
#include <jxl/decode.h>
#include <jxl/decode_cxx.h>
#include <jxl/encode.h>
#include <jxl/encode_cxx.h>
#include <jxl/thread_parallel_runner.h>
#include <jxl/thread_parallel_runner_cxx.h>

#include <algorithm>
#include <cstring>

#include "internal.h"

namespace cat {
namespace {

void check(JxlEncoderStatus status) {
  if (status != JXL_ENC_SUCCESS) throw Error("JPEG XL can't encode this image");
}

void check(JxlDecoderStatus status) {
  if (status != JXL_DEC_SUCCESS) throw Error("JPEG XL can't decode this file");
}

/// The Exif box starts with the distance from there to the TIFF structure.
constexpr size_t kExifOffsetSize = 4;

void add_box(JxlEncoder *encoder, const char *type, const uint8_t *data, size_t size, size_t offset_size) {
  Bytes box(offset_size);
  box.insert(box.end(), data, data + size);
  // Not compressed, as many apps can't read it otherwise.
  check(JxlEncoderAddBox(encoder, type, box.data(), box.size(), JXL_FALSE));
}

}  // namespace

Bytes encode_jxl(const cat_bitmap &bitmap, const cat_options &options) {
  const auto runner = JxlThreadParallelRunnerMake(nullptr, thread_count());
  const auto encoder = JxlEncoderMake(nullptr);
  if (!runner || !encoder) throw std::bad_alloc();
  check(JxlEncoderSetParallelRunner(encoder.get(), JxlThreadParallelRunner, runner.get()));

  const uint32_t channels = channels_of(bitmap);
  JxlBasicInfo info;
  JxlEncoderInitBasicInfo(&info);
  info.xsize = bitmap.width;
  info.ysize = bitmap.height;
  info.bits_per_sample = 8;
  info.num_color_channels = 3;
  info.uses_original_profile = options.lossless ? JXL_TRUE : JXL_FALSE;
  if (channels == 4) {
    info.num_extra_channels = 1;
    info.alpha_bits = 8;
  }
  check(JxlEncoderSetBasicInfo(encoder.get(), &info));
  // Without this, very large images are refused.
  check(JxlEncoderSetCodestreamLevel(encoder.get(), -1));

  JxlColorEncoding color = {};
  JxlColorEncodingSetToSRGB(&color, JXL_FALSE);
  check(JxlEncoderSetColorEncoding(encoder.get(), &color));

  if (options.exif_size > 0 || options.xmp_size > 0) {
    check(JxlEncoderUseBoxes(encoder.get()));
    if (options.exif_size > 0) add_box(encoder.get(), "Exif", options.exif, options.exif_size, kExifOffsetSize);
    if (options.xmp_size > 0) add_box(encoder.get(), "xml ", options.xmp, options.xmp_size, 0);
    JxlEncoderCloseBoxes(encoder.get());
  }

  JxlEncoderFrameSettings *frame = JxlEncoderFrameSettingsCreate(encoder.get(), nullptr);
  if (options.lossless) {
    check(JxlEncoderSetFrameLossless(frame, JXL_TRUE));
    check(JxlEncoderFrameSettingsSetOption(frame, JXL_ENC_FRAME_SETTING_EFFORT, 4));
  } else {
    // 0 would be lossless.
    const float distance = std::max(0.05f, JxlEncoderDistanceFromQuality(float(options.quality)));
    check(JxlEncoderSetFrameDistance(frame, distance));
    check(JxlEncoderFrameSettingsSetOption(frame, JXL_ENC_FRAME_SETTING_EFFORT, 5));
  }

  Bytes file;
  {
    const size_t row_bytes = size_t(bitmap.width) * channels;
    Bytes pixels(row_bytes * bitmap.height);
    copy_part(bitmap, 0, 0, bitmap.width, bitmap.height, channels, pixels.data(), row_bytes);
    const JxlPixelFormat format = {channels, JXL_TYPE_UINT8, JXL_NATIVE_ENDIAN, 0};
    check(JxlEncoderAddImageFrame(frame, &format, pixels.data(), pixels.size()));
  }
  JxlEncoderCloseInput(encoder.get());

  size_t used = 0;
  JxlEncoderStatus status = JXL_ENC_NEED_MORE_OUTPUT;
  while (status == JXL_ENC_NEED_MORE_OUTPUT) {
    file.resize(std::max<size_t>(1 << 16, file.size() * 2));
    uint8_t *next = file.data() + used;
    size_t available = file.size() - used;
    status = JxlEncoderProcessOutput(encoder.get(), &next, &available);
    used = next - file.data();
  }
  check(status);
  file.resize(used);
  return file;
}

bool is_jxl(const uint8_t *file, size_t size) {
  const JxlSignature signature = JxlSignatureCheck(file, size);
  return signature == JXL_SIG_CODESTREAM || signature == JXL_SIG_CONTAINER;
}

Info read_jxl_info(const uint8_t *file, size_t size) {
  const auto decoder = JxlDecoderMake(nullptr);
  if (!decoder) throw std::bad_alloc();
  check(JxlDecoderSubscribeEvents(decoder.get(), JXL_DEC_BASIC_INFO | JXL_DEC_BOX | JXL_DEC_BOX_COMPLETE));
  check(JxlDecoderSetDecompressBoxes(decoder.get(), JXL_TRUE));
  check(JxlDecoderSetInput(decoder.get(), file, size));
  JxlDecoderCloseInput(decoder.get());

  Info result;
  Bytes exif;
  size_t used = 0;
  bool in_exif = false;
  // Hands out more room for the Exif box, which may be compressed and doesn't say its size then.
  const auto grow = [&] {
    if (exif.size() > 16 << 20) throw Error("The metadata is too large");
    exif.resize(std::max<size_t>(1 << 14, exif.size() * 2));
    check(JxlDecoderSetBoxBuffer(decoder.get(), exif.data() + used, exif.size() - used));
  };
  for (;;) {
    const JxlDecoderStatus status = JxlDecoderProcessInput(decoder.get());
    if (status == JXL_DEC_BASIC_INFO) {
      JxlBasicInfo info;
      check(JxlDecoderGetBasicInfo(decoder.get(), &info));
      // The decoder turns the image upright.
      const bool swapped = info.orientation >= JXL_ORIENT_TRANSPOSE;
      result.width = int(swapped ? info.ysize : info.xsize);
      result.height = int(swapped ? info.xsize : info.ysize);
      result.opaque = info.alpha_bits == 0;
    } else if (status == JXL_DEC_BOX) {
      JxlBoxType type;
      check(JxlDecoderGetBoxType(decoder.get(), type, JXL_TRUE));
      in_exif = exif.empty() && memcmp(type, "Exif", 4) == 0;
      if (in_exif) grow();
    } else if (status == JXL_DEC_BOX_NEED_MORE_OUTPUT && in_exif) {
      used = exif.size() - JxlDecoderReleaseBoxBuffer(decoder.get());
      grow();
    } else if (status == JXL_DEC_BOX_COMPLETE) {
      if (in_exif) used = exif.size() - JxlDecoderReleaseBoxBuffer(decoder.get());
      in_exif = false;
    } else {
      break;  // The end of the file, or what is left of a damaged one.
    }
  }
  if (result.width == 0) throw Error("Not a JPEG XL file");
  if (used > kExifOffsetSize) {
    const size_t offset =
        kExifOffsetSize + (size_t(exif[0]) << 24 | exif[1] << 16 | exif[2] << 8 | exif[3]);
    if (offset < used) result.exif.assign(exif.begin() + offset, exif.begin() + used);
  }
  return result;
}

void decode_jxl(const uint8_t *file, size_t size, int shrink, const cat_bitmap &bitmap) {
  const auto runner = JxlThreadParallelRunnerMake(nullptr, thread_count());
  const auto decoder = JxlDecoderMake(nullptr);
  if (!runner || !decoder) throw std::bad_alloc();
  check(JxlDecoderSetParallelRunner(decoder.get(), JxlThreadParallelRunner, runner.get()));
  check(JxlDecoderSubscribeEvents(decoder.get(), JXL_DEC_BASIC_INFO | JXL_DEC_COLOR_ENCODING | JXL_DEC_FULL_IMAGE));
  check(JxlDecoderSetUnpremultiplyAlpha(decoder.get(), JXL_TRUE));
  check(JxlDecoderSetCms(decoder.get(), *JxlGetDefaultCms()));
  check(JxlDecoderSetInput(decoder.get(), file, size));
  JxlDecoderCloseInput(decoder.get());

  const JxlPixelFormat format = {4, JXL_TYPE_UINT8, JXL_NATIVE_ENDIAN, 0};
  JxlBasicInfo info = {};
  Bytes pixels;
  for (;;) {
    switch (JxlDecoderProcessInput(decoder.get())) {
      case JXL_DEC_BASIC_INFO: {
        check(JxlDecoderGetBasicInfo(decoder.get(), &info));
        if (info.orientation >= JXL_ORIENT_TRANSPOSE) std::swap(info.xsize, info.ysize);
        // Brings the brightness of HDR images into the range of a normal one.
        if (info.intensity_target > 255) check(JxlDecoderSetDesiredIntensityTarget(decoder.get(), 255));
        break;
      }
      case JXL_DEC_COLOR_ENCODING: {
        JxlColorEncoding srgb = {};
        JxlColorEncodingSetToSRGB(&srgb, JXL_FALSE);
        check(JxlDecoderSetOutputColorProfile(decoder.get(), &srgb, nullptr, 0));
        break;
      }
      case JXL_DEC_NEED_IMAGE_OUT_BUFFER: {
        size_t needed = 0;
        check(JxlDecoderImageOutBufferSize(decoder.get(), &format, &needed));
        pixels.resize(needed);
        check(JxlDecoderSetImageOutBuffer(decoder.get(), &format, pixels.data(), needed));
        break;
      }
      case JXL_DEC_FULL_IMAGE:  // Of an animation, only the first image.
        write_shrunk({pixels.data(), size_t(info.xsize) * 4, int(info.xsize), int(info.ysize)}, shrink, bitmap);
        return;
      default: throw Error("JPEG XL can't decode this file");
    }
  }
}

}  // namespace cat
