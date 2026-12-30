// WebP. Android has its own encoder for single images.
#include <webp/demux.h>
#include <webp/encode.h>
#include <webp/mux.h>

#include <cstring>
#include <memory>

#include "internal.h"

namespace cat {
namespace {

void set_chunk(WebPMux *mux, const char *name, const uint8_t *data, size_t size) {
  if (size == 0) return;
  const WebPData chunk = {data, size};
  if (WebPMuxSetChunk(mux, name, &chunk, 1) != WEBP_MUX_OK) throw Error("Can't add metadata to WebP");
}

WebPConfig config_for(int width, int height, WebPPreset preset, const cat_options &options) {
  if (width > WEBP_MAX_DIMENSION || height > WEBP_MAX_DIMENSION) {
    throw Error("WebP images can't have a side longer than 16383 pixels");
  }
  WebPConfig config;
  if (!WebPConfigPreset(&config, preset, float(options.quality))) throw Error("WebP version mismatch");
  constexpr int kMethods[] = {2, 4, 5, 6};
  config.method = kMethods[options.effort];
  // The highest level, 9, takes very long and saves little.
  constexpr int kLosslessLevels[] = {0, 2, 5, 8};
  if (options.lossless && !WebPConfigLosslessPreset(&config, kLosslessLevels[options.effort])) {
    throw Error("Invalid WebP settings");
  }
  config.thread_level = 1;
  return config;
}

/// A copy of the bitmap for the encoder.
class Picture {
 public:
  Picture(const cat_bitmap &bitmap, bool use_argb) {
    if (!WebPPictureInit(&picture_)) throw Error("WebP version mismatch");
    picture_.use_argb = use_argb;
    picture_.width = bitmap.width;
    picture_.height = bitmap.height;
    const int channels = channels_of(bitmap);
    const size_t row_bytes = size_t(bitmap.width) * channels;
    Bytes pixels(row_bytes * bitmap.height);
    copy_part(bitmap, 0, 0, bitmap.width, bitmap.height, channels, pixels.data(), row_bytes);
    const auto import = channels == 4 ? WebPPictureImportRGBA : WebPPictureImportRGB;
    if (!import(&picture_, pixels.data(), int(row_bytes))) throw std::bad_alloc();
  }
  ~Picture() { WebPPictureFree(&picture_); }
  Picture(const Picture &) = delete;

  WebPPicture *operator->() { return &picture_; }
  WebPPicture *get() { return &picture_; }

 private:
  WebPPicture picture_;
};

class WebpWriter : public Writer {
 public:
  WebpWriter(const cat_animation &animation, const cat_options &options)
      : config_(config_for(animation.width, animation.height, WEBP_PRESET_DEFAULT, options)),
        encoder_(nullptr, WebPAnimEncoderDelete) {
    WebPAnimEncoderOptions settings;
    if (!WebPAnimEncoderOptionsInit(&settings)) throw Error("WebP version mismatch");
    // Pictures with few colours are smaller and sharper without loss.
    settings.allow_mixed = !options.lossless;
    // Complete pictures now and then, like gif2webp. Otherwise the errors of lossy ones add up to ghosts.
    settings.kmin = options.lossless ? 9 : 3;
    settings.kmax = options.lossless ? 17 : 5;
    settings.anim_params.loop_count = std::min(animation.plays, 0xFFFF);
    encoder_.reset(WebPAnimEncoderNew(animation.width, animation.height, &settings));
    if (!encoder_) throw std::bad_alloc();
    set_chunk("EXIF", options.exif, options.exif_size);
    set_chunk("XMP ", options.xmp, options.xmp_size);
  }

  void add(const cat_bitmap &bitmap, int duration) override {
    Picture picture(bitmap, true);
    if (!WebPAnimEncoderAdd(encoder_.get(), picture.get(), time_, &config_)) fail();
    time_ += duration;
  }

  Bytes finish() override {
    WebPData file = {};
    if (!WebPAnimEncoderAdd(encoder_.get(), nullptr, time_, nullptr) ||
        !WebPAnimEncoderAssemble(encoder_.get(), &file)) {
      fail();
    }
    Bytes result(file.bytes, file.bytes + file.size);
    WebPDataClear(&file);
    return result;
  }

 private:
  void set_chunk(const char *name, const uint8_t *data, size_t size) {
    if (size == 0) return;
    const WebPData chunk = {data, size};
    if (WebPAnimEncoderSetChunk(encoder_.get(), name, &chunk, 1) != WEBP_MUX_OK) fail();
  }

  [[noreturn]] void fail() { throw Error("WebP can't encode this animation"); }

  const WebPConfig config_;
  std::unique_ptr<WebPAnimEncoder, decltype(&WebPAnimEncoderDelete)> encoder_;
  int time_ = 0;
};

class WebpReader : public Reader {
 public:
  WebpReader(const uint8_t *file, size_t size) : decoder_(nullptr, WebPAnimDecoderDelete) {
    WebPAnimDecoderOptions options;
    if (!WebPAnimDecoderOptionsInit(&options)) throw Error("WebP version mismatch");
    options.color_mode = MODE_RGBA;
    options.use_threads = 1;
    const WebPData data = {file, size};
    decoder_.reset(WebPAnimDecoderNew(&data, &options));
    WebPAnimInfo read;
    if (!decoder_ || !WebPAnimDecoderGetInfo(decoder_.get(), &read)) throw Error("WebP can't decode this file");
    info = {int(read.canvas_width), int(read.canvas_height), int(read.frame_count), int(read.loop_count)};
  }

  bool next(Pixels &pixels, int &duration) override {
    if (!WebPAnimDecoderHasMoreFrames(decoder_.get())) return false;
    uint8_t *data = nullptr;
    int end = 0;
    if (!WebPAnimDecoderGetNext(decoder_.get(), &data, &end)) throw Error("WebP can't decode this file");
    pixels = {data, size_t(info.width) * 4, info.width, info.height};
    duration = end - time_ > 10 ? end - time_ : kDefaultDuration;
    time_ = end;
    return true;
  }

 private:
  std::unique_ptr<WebPAnimDecoder, decltype(&WebPAnimDecoderDelete)> decoder_;
  int time_ = 0;
};

}  // namespace

bool is_webp(const uint8_t *file, size_t size) {
  return size >= 12 && memcmp(file, "RIFF", 4) == 0 && memcmp(file + 8, "WEBP", 4) == 0;
}

std::unique_ptr<Reader> read_webp(const uint8_t *file, size_t size) {
  return std::make_unique<WebpReader>(file, size);
}

std::unique_ptr<Writer> write_webp(const cat_animation &animation, const cat_options &options) {
  return std::make_unique<WebpWriter>(animation, options);
}

Bytes encode_webp(const cat_bitmap &bitmap, const cat_options &options) {
  const WebPConfig config = config_for(bitmap.width, bitmap.height, WEBP_PRESET_PHOTO, options);
  Picture picture(bitmap, options.lossless);
  Bytes file;
  picture->custom_ptr = &file;
  picture->writer = [](const uint8_t *data, size_t size, const WebPPicture *of) {
    auto *to = static_cast<Bytes *>(of->custom_ptr);
    to->insert(to->end(), data, data + size);
    return 1;
  };
  if (!WebPEncode(&config, picture.get())) throw Error("WebP can't encode this image");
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
