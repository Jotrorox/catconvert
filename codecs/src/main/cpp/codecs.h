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
  CAT_WEBP = 0, /* iOS only */
  CAT_AVIF = 1,
  CAT_HEIC = 2, /* Android only */
  CAT_JXL = 3,
} cat_format;

typedef enum {
  CAT_RGBA = 0,
  CAT_BGRA = 1,
} cat_order;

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
  /* 0 to 100. */
  int quality;
  /* Not possible in HEIC. */
  bool lossless;
  /* What to put in the file, or null: a TIFF structure, and an XML document. */
  const uint8_t *exif;
  size_t exif_size;
  const uint8_t *xmp;
  size_t xmp_size;
} cat_options;

typedef struct {
  int width;
  int height;
  bool opaque;
  /* False when the colours of a HEIC or AVIF file would need a conversion, which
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

/* Reads HEIC, AVIF and JPEG XL files. The caller passes *info to cat_free_info(). */
const char *cat_read_info(const uint8_t *file, size_t file_size, cat_info *info);

/* Fills the bitmap with the image, shrunk to 1/shrink of its size rounded up. */
const char *cat_decode(const uint8_t *file, size_t file_size, int shrink, const cat_bitmap *bitmap);

void cat_free_info(cat_info *info);

void cat_free(void *memory);

#pragma GCC visibility pop

#ifdef __cplusplus
}
#endif

#endif
