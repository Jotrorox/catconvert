#include "codecs.h"

#include <algorithm>
#include <cstdlib>
#include <cstring>
#include <new>
#include <string>
#include <thread>

#include "internal.h"

namespace cat {

int thread_count() { return std::max(1u, std::thread::hardware_concurrency()); }

int channels_of(const cat_bitmap &bitmap) {
  if (bitmap.opaque) return 3;
  for (int y = 0; y < bitmap.height; y++) {
    const uint8_t *row = bitmap.pixels + y * bitmap.row_bytes;
    for (int x = 0; x < bitmap.width; x++) {
      if (row[x * 4 + 3] != 255) return 4;
    }
  }
  return 3;
}

void copy_part(const cat_bitmap &bitmap, int left, int top, int width, int height, int channels,
               uint8_t *to, size_t row_bytes) {
  const int red = bitmap.order == CAT_BGRA ? 2 : 0;
  for (int y = 0; y < height; y++) {
    const uint8_t *row = bitmap.pixels + std::min(top + y, bitmap.height - 1) * bitmap.row_bytes;
    uint8_t *out = to + y * row_bytes;
    for (int x = 0; x < width; x++, out += channels) {
      const uint8_t *in = row + std::min(left + x, bitmap.width - 1) * 4;
      out[0] = in[red];
      out[1] = in[1];
      out[2] = in[2 - red];
      if (channels == 3) continue;
      const int alpha = in[3];
      out[3] = alpha;
      if (alpha == 0 || alpha == 255) continue;
      for (int i = 0; i < 3; i++) out[i] = std::min(255, (out[i] * 255 + alpha / 2) / alpha);
    }
  }
}

void write_shrunk(const Pixels &pixels, int shrink, const cat_bitmap &bitmap) {
  if (shrink < 1 || bitmap.width != (pixels.width + shrink - 1) / shrink ||
      bitmap.height != (pixels.height + shrink - 1) / shrink) {
    throw Error("The bitmap has the wrong size");
  }
  const int red = bitmap.order == CAT_BGRA ? 2 : 0;
  for (int y = 0; y < bitmap.height; y++) {
    const int top = y * shrink;
    const int bottom = std::min(top + shrink, pixels.height);
    uint8_t *out = bitmap.pixels + y * bitmap.row_bytes;
    for (int x = 0; x < bitmap.width; x++, out += 4) {
      const int left = x * shrink;
      const int right = std::min(left + shrink, pixels.width);
      // Colours are weighted with their alpha, which also premultiplies them.
      uint64_t sum[4] = {};
      for (int from_y = top; from_y < bottom; from_y++) {
        const uint8_t *in = pixels.data + from_y * pixels.row_bytes + left * 4;
        for (int from_x = left; from_x < right; from_x++, in += 4) {
          for (int i = 0; i < 3; i++) sum[i] += in[i] * in[3];
          sum[3] += in[3];
        }
      }
      const uint64_t count = uint64_t(bottom - top) * (right - left);
      const uint64_t scale = count * 255;
      out[red] = (sum[0] + scale / 2) / scale;
      out[1] = (sum[1] + scale / 2) / scale;
      out[2 - red] = (sum[2] + scale / 2) / scale;
      out[3] = (sum[3] + count / 2) / count;
    }
  }
}

namespace {

uint8_t *copy(const Bytes &bytes) {
  auto *result = static_cast<uint8_t *>(malloc(bytes.size()));
  if (!result) throw std::bad_alloc();
  memcpy(result, bytes.data(), bytes.size());
  return result;
}

/// Runs the block. No exception may leave this library.
template <typename Block>
const char *catching(Block block) {
  thread_local std::string message;
  try {
    block();
    return nullptr;
  } catch (const std::bad_alloc &) {
    message = "Not enough memory";
  } catch (const std::exception &e) {
    message = e.what();
  }
  return message.c_str();
}

Bytes encode(cat_format format, const cat_bitmap &bitmap, const cat_options &options) {
  switch (format) {
#ifndef __ANDROID__
    case CAT_WEBP: return encode_webp(bitmap, options);
#endif
    case CAT_AVIF: return encode_heif(bitmap, options, true);
    case CAT_HEIC: return encode_heif(bitmap, options, false);
    case CAT_JXL: return encode_jxl(bitmap, options);
    default: throw Error("This format isn't built in");
  }
}

}  // namespace
}  // namespace cat

using namespace cat;

const char *cat_encode(cat_format format, const cat_bitmap *bitmap, const cat_options *options,
                       uint8_t **file, size_t *file_size) {
  return catching([&] {
    if (bitmap->width < 1 || bitmap->height < 1) throw Error("The image is empty");
    const Bytes bytes = encode(format, *bitmap, *options);
    *file = copy(bytes);
    *file_size = bytes.size();
  });
}

const char *cat_read_info(const uint8_t *file, size_t file_size, cat_info *info) {
  *info = {};
  return catching([&] {
    const Info read = is_jxl(file, file_size) ? read_jxl_info(file, file_size) : read_heif_info(file, file_size);
    info->width = read.width;
    info->height = read.height;
    info->opaque = read.opaque;
    info->srgb = read.srgb;
    if (!read.exif.empty()) {
      info->exif = copy(read.exif);
      info->exif_size = read.exif.size();
    }
  });
}

const char *cat_decode(const uint8_t *file, size_t file_size, int shrink, const cat_bitmap *bitmap) {
  return catching([&] {
    if (is_jxl(file, file_size)) {
      decode_jxl(file, file_size, shrink, *bitmap);
    } else {
      decode_heif(file, file_size, shrink, *bitmap);
    }
  });
}

void cat_free_info(cat_info *info) {
  free(info->exif);
  *info = {};
}

void cat_free(void *memory) { free(memory); }
