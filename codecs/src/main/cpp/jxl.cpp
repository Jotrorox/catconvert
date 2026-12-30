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
#include <cstdint>
#include <cstring>
#include <memory>
#include <utility>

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

/// The parts of writing a file that single images and animations have in common.
class Encoder {
 public:
  Encoder(int width, int height, uint32_t channels, const cat_animation *animation, const cat_options &options)
      : runner_(JxlThreadParallelRunnerMake(nullptr, thread_count())),
        encoder_(JxlEncoderMake(nullptr)),
        format_{channels, JXL_TYPE_UINT8, JXL_NATIVE_ENDIAN, 0} {
    if (!runner_ || !encoder_) throw std::bad_alloc();
    check(JxlEncoderSetParallelRunner(encoder_.get(), JxlThreadParallelRunner, runner_.get()));

    JxlBasicInfo info;
    JxlEncoderInitBasicInfo(&info);
    info.xsize = width;
    info.ysize = height;
    info.bits_per_sample = 8;
    info.num_color_channels = 3;
    info.uses_original_profile = options.lossless ? JXL_TRUE : JXL_FALSE;
    if (channels == 4) {
      info.num_extra_channels = 1;
      info.alpha_bits = 8;
    }
    if (animation) {
      info.have_animation = JXL_TRUE;
      info.animation.tps_numerator = 1000;
      info.animation.tps_denominator = 1;
      info.animation.num_loops = animation->plays;
    }
    check(JxlEncoderSetBasicInfo(encoder_.get(), &info));
    // Without this, very large images are refused.
    check(JxlEncoderSetCodestreamLevel(encoder_.get(), -1));

    JxlColorEncoding color = {};
    JxlColorEncodingSetToSRGB(&color, JXL_FALSE);
    check(JxlEncoderSetColorEncoding(encoder_.get(), &color));

    if (options.exif_size > 0 || options.xmp_size > 0) {
      check(JxlEncoderUseBoxes(encoder_.get()));
      if (options.exif_size > 0) add_box(encoder_.get(), "Exif", options.exif, options.exif_size, kExifOffsetSize);
      if (options.xmp_size > 0) add_box(encoder_.get(), "xml ", options.xmp, options.xmp_size, 0);
      JxlEncoderCloseBoxes(encoder_.get());
    }

    settings_ = JxlEncoderFrameSettingsCreate(encoder_.get(), nullptr);
    // 9 needs far more time and memory than a phone has for a large photo.
    constexpr int kLossyEfforts[] = {3, 5, 7, 8};
    constexpr int kLosslessEfforts[] = {2, 4, 7, 8};
    const int effort = (options.lossless ? kLosslessEfforts : kLossyEfforts)[options.effort];
    check(JxlEncoderFrameSettingsSetOption(settings_, JXL_ENC_FRAME_SETTING_EFFORT, effort));
    if (options.lossless) {
      check(JxlEncoderSetFrameLossless(settings_, JXL_TRUE));
    } else {
      // 0 would be lossless.
      const float distance = std::max(0.05f, JxlEncoderDistanceFromQuality(float(options.quality)));
      check(JxlEncoderSetFrameDistance(settings_, distance));
    }
  }

  JxlEncoderFrameSettings *settings() { return settings_; }

  /// Encodes one picture. The last one has to be marked, or the file is incomplete.
  void add(const Bytes &pixels, bool is_last) {
    check(JxlEncoderAddImageFrame(settings_, &format_, pixels.data(), pixels.size()));
    if (is_last) JxlEncoderCloseInput(encoder_.get());
    JxlEncoderStatus status = JXL_ENC_NEED_MORE_OUTPUT;
    while (status == JXL_ENC_NEED_MORE_OUTPUT) {
      if (file_.size() - used_ < size_t(1) << 15) file_.resize(std::max<size_t>(1 << 16, file_.size() * 2));
      uint8_t *next = file_.data() + used_;
      size_t available = file_.size() - used_;
      status = JxlEncoderProcessOutput(encoder_.get(), &next, &available);
      used_ = next - file_.data();
    }
    check(status);
  }

  Bytes finish() {
    file_.resize(used_);
    return std::move(file_);
  }

 private:
  const JxlThreadParallelRunnerPtr runner_;
  const JxlEncoderPtr encoder_;
  const JxlPixelFormat format_;
  JxlEncoderFrameSettings *settings_;
  Bytes file_;
  size_t used_ = 0;
};

class JxlWriter : public ChangeWriter {
 public:
  JxlWriter(const cat_animation &animation, const cat_options &options)
      : ChangeWriter(animation.width, animation.height, 0),
        encoder_(animation.width, animation.height, 4, &animation, options) {}

 protected:
  void write(const Bytes &picture, int duration, const Bytes *next) override {
    Rect rect = {0, 0, width_, height_};
    if (!shown_.empty()) {
      rect = find(shown_, picture, [](const uint8_t *a, const uint8_t *b) { return memcmp(a, b, 4) != 0; });
    }
    // The next picture then only replaces a part of this one.
    constexpr uint32_t kReference = 1;
    JxlFrameHeader header;
    JxlEncoderInitFrameHeader(&header);
    header.duration = duration;
    header.layer_info.have_crop = JXL_TRUE;
    header.layer_info.crop_x0 = rect.left;
    header.layer_info.crop_y0 = rect.top;
    header.layer_info.xsize = rect.width();
    header.layer_info.ysize = rect.height();
    header.layer_info.blend_info.blendmode = JXL_BLEND_REPLACE;
    header.layer_info.blend_info.source = kReference;
    header.layer_info.save_as_reference = kReference;
    check(JxlEncoderSetFrameHeader(encoder_.settings(), &header));
    check(JxlEncoderSetExtraChannelBlendInfo(encoder_.settings(), 0, &header.layer_info.blend_info));

    const size_t row_bytes = size_t(rect.width()) * 4;
    Bytes part(row_bytes * rect.height());
    for (int y = 0; y < rect.height(); y++) {
      memcpy(&part[y * row_bytes], &picture[(size_t(rect.top + y) * width_ + rect.left) * 4], row_bytes);
    }
    encoder_.add(part, next == nullptr);
    shown_ = picture;
  }

  Bytes close() override { return encoder_.finish(); }

 private:
  Encoder encoder_;
  Bytes shown_;
};

class JxlReader : public Reader {
 public:
  JxlReader(const uint8_t *file, size_t size)
      : runner_(JxlThreadParallelRunnerMake(nullptr, thread_count())), decoder_(JxlDecoderMake(nullptr)) {
    if (!runner_ || !decoder_) throw std::bad_alloc();
    check(JxlDecoderSetParallelRunner(decoder_.get(), JxlThreadParallelRunner, runner_.get()));
    check(JxlDecoderSubscribeEvents(
        decoder_.get(), JXL_DEC_BASIC_INFO | JXL_DEC_COLOR_ENCODING | JXL_DEC_FRAME | JXL_DEC_FULL_IMAGE));
    check(JxlDecoderSetUnpremultiplyAlpha(decoder_.get(), JXL_TRUE));
    check(JxlDecoderSetCms(decoder_.get(), *JxlGetDefaultCms()));
    check(JxlDecoderSetInput(decoder_.get(), file, size));
    JxlDecoderCloseInput(decoder_.get());
  }

  bool next(Pixels &pixels, int &duration) override {
    const JxlPixelFormat format = {4, JXL_TYPE_UINT8, JXL_NATIVE_ENDIAN, 0};
    duration = kDefaultDuration;
    for (;;) {
      switch (JxlDecoderProcessInput(decoder_.get())) {
        case JXL_DEC_BASIC_INFO: {
          check(JxlDecoderGetBasicInfo(decoder_.get(), &basic_));
          // The decoder turns the image upright.
          if (basic_.orientation >= JXL_ORIENT_TRANSPOSE) std::swap(basic_.xsize, basic_.ysize);
          // Brings the brightness of HDR images into the range of a normal one.
          if (basic_.intensity_target > 255) check(JxlDecoderSetDesiredIntensityTarget(decoder_.get(), 255));
          break;
        }
        case JXL_DEC_COLOR_ENCODING: {
          JxlColorEncoding srgb = {};
          JxlColorEncodingSetToSRGB(&srgb, JXL_FALSE);
          check(JxlDecoderSetOutputColorProfile(decoder_.get(), &srgb, nullptr, 0));
          break;
        }
        case JXL_DEC_FRAME: {
          JxlFrameHeader header;
          check(JxlDecoderGetFrameHeader(decoder_.get(), &header));
          if (basic_.have_animation && header.duration > 0 && basic_.animation.tps_numerator > 0) {
            const double ticks = double(header.duration) * basic_.animation.tps_denominator;
            duration = int(std::clamp(ticks * 1000 / basic_.animation.tps_numerator + 0.5, 1.0, 1e9));
          }
          break;
        }
        case JXL_DEC_NEED_IMAGE_OUT_BUFFER: {
          size_t needed = 0;
          check(JxlDecoderImageOutBufferSize(decoder_.get(), &format, &needed));
          pixels_.resize(needed);
          check(JxlDecoderSetImageOutBuffer(decoder_.get(), &format, pixels_.data(), needed));
          break;
        }
        case JXL_DEC_FULL_IMAGE:
          pixels = {pixels_.data(), size_t(basic_.xsize) * 4, int(basic_.xsize), int(basic_.ysize)};
          return true;
        case JXL_DEC_SUCCESS: return false;
        default: throw Error("JPEG XL can't decode this file");
      }
    }
  }

 private:
  const JxlThreadParallelRunnerPtr runner_;
  const JxlDecoderPtr decoder_;
  JxlBasicInfo basic_ = {};
  Bytes pixels_;
};

/// Goes through the file without decoding the pictures.
cat_animation read_animation(const uint8_t *file, size_t size) {
  const auto decoder = JxlDecoderMake(nullptr);
  if (!decoder) throw std::bad_alloc();
  check(JxlDecoderSubscribeEvents(decoder.get(), JXL_DEC_BASIC_INFO | JXL_DEC_FRAME));
  check(JxlDecoderSetInput(decoder.get(), file, size));
  JxlDecoderCloseInput(decoder.get());
  cat_animation result = {0, 0, 0, 1};
  for (;;) {
    const JxlDecoderStatus status = JxlDecoderProcessInput(decoder.get());
    if (status == JXL_DEC_BASIC_INFO) {
      JxlBasicInfo info;
      check(JxlDecoderGetBasicInfo(decoder.get(), &info));
      const bool swapped = info.orientation >= JXL_ORIENT_TRANSPOSE;
      result.width = int(swapped ? info.ysize : info.xsize);
      result.height = int(swapped ? info.xsize : info.ysize);
      if (info.have_animation) result.plays = int(std::min<uint32_t>(info.animation.num_loops, INT32_MAX));
    } else if (status == JXL_DEC_FRAME) {
      result.frames++;
    } else {
      return result;  // The end of the file, or what is left of a damaged one.
    }
  }
}

}  // namespace

Bytes encode_jxl(const cat_bitmap &bitmap, const cat_options &options) {
  const uint32_t channels = channels_of(bitmap);
  Encoder encoder(bitmap.width, bitmap.height, channels, nullptr, options);
  const size_t row_bytes = size_t(bitmap.width) * channels;
  Bytes pixels(row_bytes * bitmap.height);
  copy_part(bitmap, 0, 0, bitmap.width, bitmap.height, channels, pixels.data(), row_bytes);
  encoder.add(pixels, true);
  return encoder.finish();
}

std::unique_ptr<Writer> write_jxl(const cat_animation &animation, const cat_options &options) {
  return std::make_unique<JxlWriter>(animation, options);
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
  JxlReader reader(file, size);
  Pixels pixels;
  int duration;
  // Of an animation, only the first picture.
  if (!reader.next(pixels, duration)) throw Error("JPEG XL can't decode this file");
  write_shrunk(pixels, shrink, bitmap);
}

std::unique_ptr<Reader> read_jxl(const uint8_t *file, size_t size) {
  auto reader = std::make_unique<JxlReader>(file, size);
  reader->info = read_animation(file, size);
  return reader;
}

}  // namespace cat
