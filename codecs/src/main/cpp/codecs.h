/*
 * Encoders and decoders for the image formats the phones can't handle themselves.
 * Pixels have 8 bits per channel, are sRGB, and are always upright.
 */
#ifndef CATCONVERT_CODECS_H
#define CATCONVERT_CODECS_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Everything else is built with hidden symbols. */
#pragma GCC visibility push(default)

/* Keep in sync with the constants in Codecs.kt. */
typedef enum {
  CAT_WEBP = 0,
  CAT_AVIF = 1,
  CAT_JXL = 2,
  CAT_GIF = 3,
} cat_format;

typedef enum {
  CAT_RGBA = 0,
  CAT_BGRA = 1,
} cat_order;

/* How long to look for a smaller file or, in JPEG XL, a more exact picture. Keep in sync with Effort in Model.kt. */
typedef enum {
  CAT_FAST = 0,
  CAT_NORMAL = 1,
  CAT_THOROUGH = 2,
  CAT_MAXIMUM = 3,
} cat_effort;

/* An image with four bytes per pixel and premultiplied alpha. */
typedef struct {
  uint8_t *pixels;
  int width;
  int height;
  size_t row_bytes;
  cat_order order;
  /* The fourth byte is undefined then. */
  bool opaque;
} cat_bitmap;

typedef struct {
  /* 0 to 100. In a GIF it sets the number of colours. */
  int quality;
  /* Not possible in GIF. */
  bool lossless;
  /* Makes no difference in GIF. */
  cat_effort effort;
  /* What to put in the file, or null: a TIFF structure, and an XML document. GIF has room for neither. */
  const uint8_t *exif;
  size_t exif_size;
  const uint8_t *xmp;
  size_t xmp_size;
} cat_options;

typedef struct {
  int width;
  int height;
  bool opaque;
  /* False when the colours of an AVIF file would need a conversion, which
   * cat_decode() doesn't do. JPEG XL files are always converted. */
  bool srgb;
  /* A TIFF structure, or null. */
  uint8_t *exif;
  size_t exif_size;
} cat_info;

/* These return null, or a message saying what went wrong. */

/* The caller frees *file with cat_free(). */
const char *cat_encode(cat_format format, const cat_bitmap *bitmap, const cat_options *options,
                       uint8_t **file, size_t *file_size);

/* Reads AVIF and JPEG XL files. The caller passes *info to cat_free_info(). */
const char *cat_read_info(const uint8_t *file, size_t file_size, cat_info *info);

/* Fills the bitmap with the image, shrunk to 1/shrink of its size rounded up. */
const char *cat_decode(const uint8_t *file, size_t file_size, int shrink, const cat_bitmap *bitmap);

void cat_free_info(cat_info *info);

void cat_free(void *memory);

/* Animations are read and written picture by picture, as all of them together may not fit into memory. */

typedef struct {
  int width;
  int height;
  /* 1 when the file is not an animation. Ignored when writing. */
  int frames;
  /* How often the animation is shown. 0 means endlessly. */
  int plays;
} cat_animation;

typedef struct cat_reader cat_reader;

/* Opens a GIF, WebP or JPEG XL file, which it copies. The caller passes *reader to cat_close_reader(). */
const char *cat_open_reader(const uint8_t *file, size_t file_size, cat_reader **reader, cat_animation *animation);

/* Fills the bitmap with the next picture, shrunk like in cat_decode(), and sets for how many milliseconds
 * it is shown. After the last picture, *duration is 0 and the bitmap stays as it was. */
const char *cat_read_frame(cat_reader *reader, int shrink, const cat_bitmap *bitmap, int *duration);

void cat_close_reader(cat_reader *reader);

typedef struct cat_writer cat_writer;

/* Starts a GIF, WebP or JPEG XL file. The caller passes *writer to cat_close_writer(). */
const char *cat_open_writer(cat_format format, const cat_animation *animation, const cat_options *options,
                            cat_writer **writer);

/* Adds a picture as large as the animation. */
const char *cat_write_frame(cat_writer *writer, const cat_bitmap *bitmap, int duration);

/* Ends the file. The caller frees *file with cat_free(). */
const char *cat_finish_writer(cat_writer *writer, uint8_t **file, size_t *file_size);

void cat_close_writer(cat_writer *writer);

#pragma GCC visibility pop

#ifdef __cplusplus
}
#endif

#endif
