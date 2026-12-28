// HEIC and AVIF. Both are HEIF files, which differ in how the picture in them is compressed.
#include <libheif/heif.h>

#include <algorithm>
#include <memory>
#include <string>

#include "internal.h"

namespace cat {
namespace {

void check(const heif_error &error) {
  if (error.code != heif_error_Ok) throw Error(error.message ? error.message : "HEIF error");
}

template <auto Free>
struct Deleter {
  template <typename T>
  void operator()(T *pointer) const { Free(pointer); }
};

using Context = std::unique_ptr<heif_context, Deleter<heif_context_free>>;
using Encoder = std::unique_ptr<heif_encoder, Deleter<heif_encoder_release>>;
using Image = std::unique_ptr<heif_image, Deleter<heif_image_release>>;
using Handle = std::unique_ptr<heif_image_handle, Deleter<heif_image_handle_release>>;
using Nclx = std::unique_ptr<heif_color_profile_nclx, Deleter<heif_nclx_color_profile_free>>;
using EncodingOptions = std::unique_ptr<heif_encoding_options, Deleter<heif_encoding_options_free>>;
using DecodingOptions = std::unique_ptr<heif_decoding_options, Deleter<heif_decoding_options_free>>;

/// Hardware decoders for HEVC stop at 4096 pixels or a little above. Larger pictures are cut into
/// tiles, like the cameras of phones do.
constexpr int kMaxHeicSize = 4096;
constexpr int kTileSize = 1024;

Nclx srgb_profile(bool lossless) {
  Nclx profile(heif_nclx_color_profile_alloc());
  check(heif_nclx_color_profile_set_color_primaries(profile.get(), heif_color_primaries_ITU_R_BT_709_5));
  check(heif_nclx_color_profile_set_transfer_characteristics(
      profile.get(), heif_transfer_characteristic_IEC_61966_2_1));
  // Turning colours into brightness and hue, which compresses better, would round them.
  check(heif_nclx_color_profile_set_matrix_coefficients(
      profile.get(), lossless ? heif_matrix_coefficients_RGB_GBR : heif_matrix_coefficients_ITU_R_BT_601_6));
  profile->full_range_flag = 1;
  return profile;
}

Image make_image(const cat_bitmap &bitmap, int left, int top, int width, int height, int channels,
                 const heif_color_profile_nclx *profile) {
  heif_image *raw = nullptr;
  check(heif_image_create(width, height, heif_colorspace_RGB,
                          channels == 4 ? heif_chroma_interleaved_RGBA : heif_chroma_interleaved_RGB, &raw));
  Image image(raw);
  check(heif_image_add_plane(raw, heif_channel_interleaved, width, height, 8));
  size_t row_bytes = 0;
  uint8_t *pixels = heif_image_get_plane2(raw, heif_channel_interleaved, &row_bytes);
  if (!pixels) throw std::bad_alloc();
  copy_part(bitmap, left, top, width, height, channels, pixels, row_bytes);
  check(heif_image_set_nclx_color_profile(raw, profile));
  return image;
}

/// The Kvazaar encoder of libheif maps quality linearly to all quantizers from 0 to 51. The best third
/// of them makes huge files without looking any better. This gives files about as large as AVIF's.
int heic_quality(int quality) {
  const int quantizer = 16 + (100 - quality) / 3;
  return 100 - quantizer * 100 / 51;
}

Encoder make_encoder(heif_context *context, const cat_options &options, bool avif) {
  heif_encoder *raw = nullptr;
  check(heif_context_get_encoder_for_format(context, avif ? heif_compression_AV1 : heif_compression_HEVC, &raw));
  Encoder encoder(raw);
  if (!avif) {
    check(heif_encoder_set_lossy_quality(raw, heic_quality(options.quality)));
    return encoder;
  }
  check(heif_encoder_set_parameter_integer(raw, "threads", std::min(thread_count(), 16)));
  check(heif_encoder_set_parameter_boolean(raw, "auto-tiles", true));
  if (options.lossless) {
    check(heif_encoder_set_lossless(raw, true));
    check(heif_encoder_set_parameter_string(raw, "chroma", "444"));
    check(heif_encoder_set_parameter_integer(raw, "speed", 8));
  } else {
    // 100 would switch to the lossless mode, but with rounded colours.
    check(heif_encoder_set_lossy_quality(raw, std::min(options.quality, 99)));
    check(heif_encoder_set_parameter_integer(raw, "speed", 8));
  }
  return encoder;
}

Context open(const uint8_t *file, size_t size) {
  Context context(heif_context_alloc());
  check(heif_context_read_from_memory_without_copy(context.get(), file, size, nullptr));
  return context;
}

Handle primary_image(heif_context *context) {
  heif_image_handle *raw = nullptr;
  check(heif_context_get_primary_image_handle(context, &raw));
  return Handle(raw);
}

Bytes read_exif(const heif_image_handle *handle) {
  heif_item_id id = 0;
  if (heif_image_handle_get_list_of_metadata_block_IDs(handle, "Exif", &id, 1) < 1) return {};
  Bytes data(heif_image_handle_get_metadata_size(handle, id));
  if (data.size() < 4 || heif_image_handle_get_metadata(handle, id, data.data()).code != heif_error_Ok) return {};
  // It starts with the distance from here to the TIFF structure.
  const size_t offset = 4 + (size_t(data[0]) << 24 | data[1] << 16 | data[2] << 8 | data[3]);
  if (offset >= data.size()) return {};
  data.erase(data.begin(), data.begin() + offset);
  return data;
}

bool is_srgb(const heif_image_handle *handle) {
  if (heif_image_handle_get_luma_bits_per_pixel(handle) > 8) return false;
  switch (heif_image_handle_get_color_profile_type(handle)) {
    case heif_color_profile_type_not_present: return true;
    case heif_color_profile_type_nclx: break;
    default: return false;
  }
  heif_color_profile_nclx *raw = nullptr;
  if (heif_image_handle_get_nclx_color_profile(handle, &raw).code != heif_error_Ok) return true;
  const Nclx profile(raw);
  const bool same_colors = raw->color_primaries == heif_color_primaries_ITU_R_BT_709_5 ||
                           raw->color_primaries == heif_color_primaries_unspecified;
  const bool same_curve = raw->transfer_characteristics == heif_transfer_characteristic_IEC_61966_2_1 ||
                          raw->transfer_characteristics == heif_transfer_characteristic_ITU_R_BT_709_5 ||
                          raw->transfer_characteristics == heif_transfer_characteristic_ITU_R_BT_601_6 ||
                          raw->transfer_characteristics == heif_transfer_characteristic_unspecified;
  return same_colors && same_curve;
}

}  // namespace

Bytes encode_heif(const cat_bitmap &bitmap, const cat_options &options, bool avif) {
  const Context context(heif_context_alloc());
  const Encoder encoder = make_encoder(context.get(), options, avif);
  const Nclx profile = srgb_profile(avif && options.lossless);
  const int channels = channels_of(bitmap);

  const EncodingOptions encoding(heif_encoding_options_alloc());
  encoding->output_nclx_profile = profile.get();
  // The default takes the colour of every fourth pixel instead of the average, which frays edges.
  encoding->color_conversion_options.preferred_chroma_downsampling_algorithm = heif_chroma_downsampling_average;
  encoding->color_conversion_options.only_use_preferred_chroma_algorithm = 1;

  heif_image_handle *raw = nullptr;
  Handle handle;
  if (avif || std::max(bitmap.width, bitmap.height) <= kMaxHeicSize) {
    const Image image = make_image(bitmap, 0, 0, bitmap.width, bitmap.height, channels, profile.get());
    check(heif_context_encode_image(context.get(), image.get(), encoder.get(), encoding.get(), &raw));
    handle.reset(raw);
  } else {
    const int columns = (bitmap.width + kTileSize - 1) / kTileSize;
    const int rows = (bitmap.height + kTileSize - 1) / kTileSize;
    check(heif_context_add_grid_image(context.get(), bitmap.width, bitmap.height, columns, rows, encoding.get(), &raw));
    handle.reset(raw);
    for (int y = 0; y < rows; y++) {
      for (int x = 0; x < columns; x++) {
        const Image tile =
            make_image(bitmap, x * kTileSize, y * kTileSize, kTileSize, kTileSize, channels, profile.get());
        check(heif_context_add_image_tile(context.get(), raw, x, y, tile.get(), encoder.get()));
      }
    }
    check(heif_context_set_primary_image(context.get(), raw));
  }

  if (options.exif_size > 0) {
    // Android only finds the TIFF structure behind the header that JPG files have there too.
    Bytes exif = {'E', 'x', 'i', 'f', 0, 0};
    exif.insert(exif.end(), options.exif, options.exif + options.exif_size);
    check(heif_context_add_exif_metadata(context.get(), raw, exif.data(), int(exif.size())));
  }
  if (options.xmp_size > 0) {
    check(heif_context_add_XMP_metadata(context.get(), raw, options.xmp, int(options.xmp_size)));
  }

  Bytes file;
  heif_writer writer = {};
  writer.writer_api_version = 1;
  writer.write = [](heif_context *, const void *data, size_t size, void *to) {
    const auto *bytes = static_cast<const uint8_t *>(data);
    static_cast<Bytes *>(to)->assign(bytes, bytes + size);
    return heif_error{heif_error_Ok, heif_suberror_Unspecified, "Success"};
  };
  check(heif_context_write(context.get(), &writer, &file));
  return file;
}

Info read_heif_info(const uint8_t *file, size_t size) {
  const Context context = open(file, size);
  const Handle handle = primary_image(context.get());
  Info info;
  info.width = heif_image_handle_get_width(handle.get());
  info.height = heif_image_handle_get_height(handle.get());
  info.opaque = !heif_image_handle_has_alpha_channel(handle.get());
  info.srgb = is_srgb(handle.get());
  info.exif = read_exif(handle.get());
  return info;
}

void decode_heif(const uint8_t *file, size_t size, int shrink, const cat_bitmap &bitmap) {
  const Context context = open(file, size);
  const Handle handle = primary_image(context.get());
  const DecodingOptions decoding(heif_decoding_options_alloc());
  decoding->convert_hdr_to_8bit = 1;
  heif_image *raw = nullptr;
  check(heif_decode_image(handle.get(), &raw, heif_colorspace_RGB, heif_chroma_interleaved_RGBA, decoding.get()));
  const Image image(raw);
  size_t row_bytes = 0;
  const uint8_t *data = heif_image_get_plane_readonly2(raw, heif_channel_interleaved, &row_bytes);
  if (!data) throw Error("No pixels in this file");
  const Pixels pixels = {data, row_bytes, heif_image_get_width(raw, heif_channel_interleaved),
                         heif_image_get_height(raw, heif_channel_interleaved)};
  write_shrunk(pixels, shrink, bitmap);
}

}  // namespace cat
