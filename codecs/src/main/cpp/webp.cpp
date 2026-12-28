// WebP. Android has its own encoder.
#include <webp/encode.h>
#include <webp/mux.h>

#include <memory>

#include "internal.h"

namespace cat {
namespace {

void set_chunk(WebPMux *mux, const char *name, const uint8_t *data, size_t size) {
  if (size == 0) return;
  const WebPData chunk = {data, size};
  if (WebPMuxSetChunk(mux, name, &chunk, 1) != WEBP_MUX_OK) throw Error("Can't add metadata to WebP");
}

}  // namespace

Bytes encode_webp(const cat_bitmap &bitmap, const cat_options &options) {
  if (bitmap.width > WEBP_MAX_DIMENSION || bitmap.height > WEBP_MAX_DIMENSION) {
    throw Error("WebP images can't have a side longer than 16383 pixels");
  }
  WebPConfig config;
  if (!WebPConfigPreset(&config, WEBP_PRESET_PHOTO, float(options.quality))) throw Error("WebP version mismatch");
  // Higher levels take many seconds and save little.
  if (options.lossless && !WebPConfigLosslessPreset(&config, 2)) throw Error("Invalid WebP settings");
  config.thread_level = 1;

  WebPPicture picture;
  if (!WebPPictureInit(&picture)) throw Error("WebP version mismatch");
  const std::unique_ptr<WebPPicture, decltype(&WebPPictureFree)> free_picture(&picture, WebPPictureFree);
  picture.use_argb = options.lossless;
  picture.width = bitmap.width;
  picture.height = bitmap.height;
  {
    const int channels = channels_of(bitmap);
    const size_t row_bytes = size_t(bitmap.width) * channels;
    Bytes pixels(row_bytes * bitmap.height);
    copy_part(bitmap, 0, 0, bitmap.width, bitmap.height, channels, pixels.data(), row_bytes);
    const auto import = channels == 4 ? WebPPictureImportRGBA : WebPPictureImportRGB;
    if (!import(&picture, pixels.data(), int(row_bytes))) throw std::bad_alloc();
  }

  Bytes file;
  picture.custom_ptr = &file;
  picture.writer = [](const uint8_t *data, size_t size, const WebPPicture *of) {
    auto *to = static_cast<Bytes *>(of->custom_ptr);
    to->insert(to->end(), data, data + size);
    return 1;
  };
  if (!WebPEncode(&config, &picture)) throw Error("WebP can't encode this image");
  if (options.exif_size == 0 && options.xmp_size == 0) return file;

  const WebPData image = {file.data(), file.size()};
  const std::unique_ptr<WebPMux, decltype(&WebPMuxDelete)> mux(WebPMuxCreate(&image, 0), WebPMuxDelete);
  if (!mux) throw std::bad_alloc();
  set_chunk(mux.get(), "EXIF", options.exif, options.exif_size);
  set_chunk(mux.get(), "XMP ", options.xmp, options.xmp_size);
  WebPData assembled = {};
  if (WebPMuxAssemble(mux.get(), &assembled) != WEBP_MUX_OK) throw Error("Can't add metadata to WebP");
  Bytes result(assembled.bytes, assembled.bytes + assembled.size);
  WebPDataClear(&assembled);
  return result;
}

}  // namespace cat
