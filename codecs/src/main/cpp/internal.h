// What the codecs share. They report failures by throwing Error.
#pragma once

#include <algorithm>
#include <memory>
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

/// Reads the pictures of an animation. The file must stay in memory.
class Reader {
 public:
  virtual ~Reader() = default;

  /// Reads the next picture, which stays valid until the next call. False after the last one.
  virtual bool next(Pixels &pixels, int &duration) = 0;

  cat_animation info = {0, 0, 0, 1};
};

/// Writes an animation. All pictures have its size.
class Writer {
 public:
  virtual ~Writer() = default;
  virtual void add(const cat_bitmap &bitmap, int duration) = 0;
  virtual Bytes finish() = 0;
};

struct Rect {
  int left, top, right, bottom;

  int width() const { return right - left; }
  int height() const { return bottom - top; }
  bool empty() const { return left >= right || top >= bottom; }
};

/// For formats that only store what changes. Holds each picture back until the next different one is known.
class ChangeWriter : public Writer {
 public:
  /// Pictures shown for less than min_duration milliseconds are left out.
  ChangeWriter(int width, int height, int min_duration)
      : width_(width), height_(height), min_duration_(min_duration) {}
  void add(const cat_bitmap &bitmap, int duration) override;
  Bytes finish() override;

 protected:
  /// Changes a picture before it is compared with others.
  virtual void prepare(Bytes &) {}
  /// Pictures are RGBA with straight alpha. After the last one, next is null.
  virtual void write(const Bytes &picture, int duration, const Bytes *next) = 0;
  virtual Bytes close() = 0;

  /// The part of the canvas for which differs(pixel in a, pixel in b) is true.
  template <typename Differs>
  Rect find(const Bytes &a, const Bytes &b, Differs differs) const {
    Rect rect = {width_, height_, 0, 0};
    for (int y = 0; y < height_; y++) {
      const size_t row = size_t(y) * width_ * 4;
      for (int x = 0; x < width_; x++) {
        if (!differs(&a[row + x * 4], &b[row + x * 4])) continue;
        rect.left = std::min(rect.left, x);
        rect.right = std::max(rect.right, x + 1);
        rect.top = std::min(rect.top, y);
        rect.bottom = y + 1;
      }
    }
    return rect;
  }

  const int width_;
  const int height_;

 private:
  const int min_duration_;
  Bytes pending_;
  int duration_ = 0;
};

/// The duration browsers use for pictures that have none, or one no screen could show.
constexpr int kDefaultDuration = 100;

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
Bytes encode_gif(const cat_bitmap &bitmap, const cat_options &options);

std::unique_ptr<Writer> write_webp(const cat_animation &animation, const cat_options &options);
std::unique_ptr<Writer> write_jxl(const cat_animation &animation, const cat_options &options);
std::unique_ptr<Writer> write_gif(const cat_animation &animation, const cat_options &options);

bool is_gif(const uint8_t *file, size_t size);
std::unique_ptr<Reader> read_gif(const uint8_t *file, size_t size);

bool is_webp(const uint8_t *file, size_t size);
std::unique_ptr<Reader> read_webp(const uint8_t *file, size_t size);

Info read_heif_info(const uint8_t *file, size_t size);
void decode_heif(const uint8_t *file, size_t size, int shrink, const cat_bitmap &bitmap);

bool is_jxl(const uint8_t *file, size_t size);
Info read_jxl_info(const uint8_t *file, size_t size);
void decode_jxl(const uint8_t *file, size_t size, int shrink, const cat_bitmap &bitmap);
std::unique_ptr<Reader> read_jxl(const uint8_t *file, size_t size);

}  // namespace cat
