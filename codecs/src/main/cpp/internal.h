// What the codecs share. They report failures by throwing Error.
#pragma once

#include <stdexcept>
#include <vector>

#include "codecs.h"

// Without it, Error would be mixed up with the class of that name in libheif.
namespace cat {

using Bytes = std::vector<uint8_t>;

struct Error : std::runtime_error {
  using std::runtime_error::runtime_error;
};

struct Info {
  int width = 0;
  int height = 0;
  bool opaque = true;
  bool srgb = true;
  Bytes exif;
};

/// A decoded image with four bytes per pixel, RGBA, and straight alpha.
struct Pixels {
  const uint8_t *data;
  size_t row_bytes;
  int width;
  int height;
};

int thread_count();

/// 3, or 4 when any pixel is not fully opaque.
int channels_of(const cat_bitmap &bitmap);

/// Copies a part of the bitmap as RGB or RGBA with straight alpha. Outside of the bitmap, its edge is repeated.
void copy_part(const cat_bitmap &bitmap, int left, int top, int width, int height, int channels,
               uint8_t *to, size_t row_bytes);

/// Writes the image into the bitmap, averaging blocks of shrink × shrink pixels.
void write_shrunk(const Pixels &pixels, int shrink, const cat_bitmap &bitmap);

Bytes encode_webp(const cat_bitmap &bitmap, const cat_options &options);
Bytes encode_heif(const cat_bitmap &bitmap, const cat_options &options, bool avif);
Bytes encode_jxl(const cat_bitmap &bitmap, const cat_options &options);

Info read_heif_info(const uint8_t *file, size_t size);
void decode_heif(const uint8_t *file, size_t size, int shrink, const cat_bitmap &bitmap);

bool is_jxl(const uint8_t *file, size_t size);
Info read_jxl_info(const uint8_t *file, size_t size);
void decode_jxl(const uint8_t *file, size_t size, int shrink, const cat_bitmap &bitmap);

}  // namespace cat
