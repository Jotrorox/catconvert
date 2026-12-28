// GIF, which needs no library.
#include <algorithm>
#include <array>
#include <cstring>
#include <numeric>

#include "internal.h"

namespace cat {
namespace {

constexpr int kMaxCodes = 4096;
constexpr int kMaxSubBlock = 255;

// What happens to a picture before the next one is drawn.
constexpr int kKeep = 1;
constexpr int kClear = 2;
constexpr int kRestore = 3;

// ---- Reading ----

struct Frame {
  Rect rect;
  bool interlaced = false;
  const uint8_t *colors = nullptr;
  int color_count = 0;
  /// The number of the clear colour, or -1.
  int clear = -1;
  int disposal = 0;
  int duration = kDefaultDuration;
  /// Where the compressed pixels start.
  size_t data = 0;
};

class GifReader : public Reader {
 public:
  GifReader(const uint8_t *file, size_t size) : file_(file), size_(size) {
    if (size < 13) throw Error("Not a GIF file");
    info.width = word(6);
    info.height = word(8);
    find_frames();
    info.frames = int(frames_.size());
  }

  bool next(Pixels &pixels, int &duration) override {
    if (next_ == frames_.size()) return false;
    if (canvas_.empty()) canvas_.resize(size_t(info.width) * info.height * 4);
    if (next_ > 0) dispose(frames_[next_ - 1]);
    const Frame &frame = frames_[next_++];
    if (frame.disposal == kRestore) saved_ = canvas_;
    draw(frame);
    pixels = {canvas_.data(), size_t(info.width) * 4, info.width, info.height};
    duration = frame.duration;
    return true;
  }

 private:
  int word(size_t at) const { return file_[at] | file_[at + 1] << 8; }

  /// Moves behind a chain of data blocks. False when the file ends before the chain does.
  bool skip_blocks(size_t &at) const {
    while (at < size_) {
      const int length = file_[at++];
      if (length == 0) return true;
      at += length;
    }
    return false;
  }

  /// Lists all complete pictures, so that files cut off at the end can still be read.
  void find_frames() {
    size_t at = 13;
    const uint8_t *shared_colors = nullptr;
    int shared_count = 0;
    if (file_[10] & 0x80) {
      shared_colors = file_ + at;
      shared_count = 2 << (file_[10] & 7);
      at += shared_count * 3;
    }
    Frame frame;
    while (at < size_) {
      const int type = file_[at++];
      if (type == 0x21) {
        if (at >= size_) return;
        const int label = file_[at++];
        const size_t content = at;
        if (!skip_blocks(at)) return;
        if (label == 0xF9 && file_[content] >= 4) {
          const int flags = file_[content + 1];
          const int delay = word(content + 2);
          frame.disposal = flags >> 2 & 7;
          frame.clear = flags & 1 ? file_[content + 4] : -1;
          frame.duration = delay > 1 ? delay * 10 : kDefaultDuration;
        } else if (label == 0xFF && file_[content] == 11 && at - content >= 17 && file_[content + 12] >= 3 &&
                   file_[content + 13] == 1 &&
                   (memcmp(file_ + content + 1, "NETSCAPE2.0", 11) == 0 ||
                    memcmp(file_ + content + 1, "ANIMEXTS1.0", 11) == 0)) {
          // The file has the number of repetitions after the first time.
          const int repetitions = word(content + 14);
          info.plays = repetitions == 0 ? 0 : repetitions + 1;
        }
      } else if (type == 0x2C) {
        if (size_ - at < 10) return;
        const int left = word(at);
        const int top = word(at + 2);
        const int flags = file_[at + 8];
        frame.rect = {left, top, left + word(at + 4), top + word(at + 6)};
        frame.interlaced = flags & 0x40;
        at += 9;
        frame.colors = shared_colors;
        frame.color_count = shared_count;
        if (flags & 0x80) {
          frame.colors = file_ + at;
          frame.color_count = 2 << (flags & 7);
          at += frame.color_count * 3;
        }
        frame.data = at++;
        if (!skip_blocks(at)) return;
        // Some old files leave the size of the whole image empty.
        if (info.width == 0 || info.height == 0) {
          info.width = frame.rect.right;
          info.height = frame.rect.bottom;
        }
        frames_.push_back(frame);
        frame = {};
      } else if (type != 0) {
        return;  // The end marker, or damage.
      }
    }
  }

  Rect visible(const Rect &rect) const {
    return {rect.left, rect.top, std::min(rect.right, info.width), std::min(rect.bottom, info.height)};
  }

  uint8_t *pixel(int x, int y) { return &canvas_[(size_t(y) * info.width + x) * 4]; }

  void dispose(const Frame &frame) {
    if (frame.disposal == kRestore) {
      canvas_ = saved_;
    } else if (frame.disposal == kClear) {
      const Rect rect = visible(frame.rect);
      if (rect.empty()) return;
      for (int y = rect.top; y < rect.bottom; y++) memset(pixel(rect.left, y), 0, size_t(rect.width()) * 4);
    }
  }

  void draw(const Frame &frame) {
    const Rect rect = visible(frame.rect);
    if (rect.empty()) return;
    // Pixels outside of the image are decoded as well, but not stored.
    const int width = frame.rect.width();
    const int height = frame.rect.height();
    // Interlaced pictures have every eighth row first, then the rows between.
    static constexpr int kStarts[] = {0, 4, 2, 1};
    static constexpr int kSteps[] = {8, 8, 4, 2};
    int pass = 0;
    int x = 0;
    int y = 0;
    decompress(frame.data, [&](uint8_t color) {
      const int to_x = frame.rect.left + x;
      const int to_y = frame.rect.top + y;
      if (color != frame.clear && color < frame.color_count && to_x < rect.right && to_y < rect.bottom) {
        uint8_t *to = pixel(to_x, to_y);
        memcpy(to, frame.colors + color * 3, 3);
        to[3] = 255;
      }
      if (++x < width) return true;
      x = 0;
      y += frame.interlaced ? kSteps[pass] : 1;
      while (frame.interlaced && y >= height && pass < 3) y = kStarts[++pass];
      return y < height;
    });
  }

  /// Calls put(colour number) for every pixel until it returns false or the data ends.
  template <typename Put>
  void decompress(size_t at, Put put) {
    const int color_bits = file_[at++];
    if (color_bits < 1 || color_bits > 8) return;
    const int clear = 1 << color_bits;
    const int end = clear + 1;
    std::array<uint16_t, kMaxCodes> prefix;
    std::array<uint8_t, kMaxCodes> last;
    std::array<uint8_t, kMaxCodes> text;
    for (int i = 0; i < clear; i++) last[i] = uint8_t(i);

    int code_bits = color_bits + 1;
    int next = clear + 2;
    int previous = -1;
    uint8_t first = 0;
    uint32_t bits = 0;
    int bit_count = 0;
    int left = 0;  // In the current block.
    for (;;) {
      while (bit_count < code_bits) {
        if (left == 0) left = file_[at++];
        if (left == 0) return;
        bits |= uint32_t(file_[at++]) << bit_count;
        bit_count += 8;
        left--;
      }
      const int code = bits & ((1 << code_bits) - 1);
      bits >>= code_bits;
      bit_count -= code_bits;
      if (code == end) return;
      if (code == clear) {
        code_bits = color_bits + 1;
        next = clear + 2;
        previous = -1;
        continue;
      }
      if (previous < 0 ? code >= clear : code > next) return;  // Damaged.

      // Codes lead to their text from back to front. The newest one isn't known yet.
      int length = 0;
      int from = code;
      if (code == next) {
        text[length++] = first;
        from = previous;
      }
      while (from > end) {
        text[length++] = last[from];
        from = prefix[from];
      }
      first = last[from];
      text[length++] = first;
      if (previous >= 0 && next < kMaxCodes) {
        prefix[next] = uint16_t(previous);
        last[next] = first;
        next++;
        if (next == 1 << code_bits && code_bits < 12) code_bits++;
      }
      previous = code;
      while (length > 0) {
        if (!put(text[--length])) return;
      }
    }
  }

  const uint8_t *file_;
  const size_t size_;
  std::vector<Frame> frames_;
  size_t next_ = 0;
  Bytes canvas_;
  Bytes saved_;
};

// ---- Choosing colours ----

struct Color {
  uint8_t red, green, blue;
};

/// Up to 256 colours for the pixels of a picture.
class Palette {
 public:
  /// Pixels are RGB.
  Palette(const std::vector<Color> &pixels, int limit) {
    if (collect(pixels, limit)) return;
    is_exact_ = false;
    choose(pixels, limit);
    nearest_.assign(1 << 18, -1);
  }

  /// Whether every pixel has its own colour in here.
  bool is_exact() const { return is_exact_; }
  const std::vector<Color> &colors() const { return colors_; }

  int find(Color color) {
    if (is_exact_) return slots_[slot(color)].number;
    int16_t &known = nearest_[(color.red >> 2) << 12 | (color.green >> 2) << 6 | color.blue >> 2];
    if (known < 0) {
      int best = INT32_MAX;
      for (size_t i = 0; i < colors_.size(); i++) {
        const int red = color.red - colors_[i].red;
        const int green = color.green - colors_[i].green;
        const int blue = color.blue - colors_[i].blue;
        // Eyes notice differences in green the most.
        const int distance = 3 * red * red + 6 * green * green + blue * blue;
        if (distance < best) {
          best = distance;
          known = int16_t(i);
        }
      }
    }
    return known;
  }

 private:
  struct Slot {
    int key = -1;
    int number = 0;
  };

  /// Where the colour is in the table, or where it belongs. The table is never full.
  size_t slot(Color color) const {
    const int key = color.red << 16 | color.green << 8 | color.blue;
    size_t at = uint32_t(key) * 2654435769u >> 22;
    while (slots_[at].key >= 0 && slots_[at].key != key) at = (at + 1) % slots_.size();
    return at;
  }

  /// Takes the colours as they are. False when there are too many.
  bool collect(const std::vector<Color> &pixels, int limit) {
    for (const Color color : pixels) {
      Slot &found = slots_[slot(color)];
      if (found.key >= 0) continue;
      if (int(colors_.size()) == limit) return false;
      found = {color.red << 16 | color.green << 8 | color.blue, int(colors_.size())};
      colors_.push_back(color);
    }
    return true;
  }

  /// Similar pixels: how many, and the sums of their values.
  struct Group {
    double count = 0;
    std::array<double, 3> sum = {};
    double mean(int channel) const { return sum[channel] / count; }
  };

  struct Box {
    size_t start, end;
    int channel = 0;
    double mean = 0;
    /// How much the colours differ along the channel.
    double spread = 0;
  };

  /// Splits the colours where they differ the most, until there are enough boxes, and takes their averages.
  void choose(const std::vector<Color> &pixels, int limit) {
    std::vector<Group> groups(1 << 15);
    for (const Color color : pixels) {
      Group &group = groups[(color.red >> 3) << 10 | (color.green >> 3) << 5 | color.blue >> 3];
      group.count++;
      group.sum[0] += color.red;
      group.sum[1] += color.green;
      group.sum[2] += color.blue;
    }
    std::erase_if(groups, [](const Group &group) { return group.count == 0; });

    const auto measure = [&](size_t start, size_t end) {
      Box box = {start, end};
      constexpr double kWeights[] = {3, 6, 1};
      for (int channel = 0; channel < 3; channel++) {
        double count = 0, sum = 0, squares = 0;
        for (size_t i = start; i < end; i++) {
          count += groups[i].count;
          sum += groups[i].sum[channel];
          squares += groups[i].sum[channel] * groups[i].mean(channel);
        }
        const double spread = (squares - sum * sum / count) * kWeights[channel];
        if (spread > box.spread) {
          box.channel = channel;
          box.mean = sum / count;
          box.spread = spread;
        }
      }
      return box;
    };

    std::vector<Box> boxes = {measure(0, groups.size())};
    while (int(boxes.size()) < limit) {
      const auto widest = std::max_element(
          boxes.begin(), boxes.end(), [](const Box &a, const Box &b) { return a.spread < b.spread; });
      const Box box = *widest;
      const auto start = groups.begin() + box.start;
      const auto end = groups.begin() + box.end;
      const auto middle = std::partition(
          start, end, [&](const Group &group) { return group.mean(box.channel) < box.mean; });
      if (middle == start || middle == end) break;  // Nothing left to split.
      const size_t split = middle - groups.begin();
      *widest = measure(box.start, split);
      boxes.push_back(measure(split, box.end));
    }

    colors_.clear();
    for (const Box &box : boxes) {
      Group all;
      for (size_t i = box.start; i < box.end; i++) {
        all.count += groups[i].count;
        for (int channel = 0; channel < 3; channel++) all.sum[channel] += groups[i].sum[channel];
      }
      const auto value = [&](int channel) { return uint8_t(all.mean(channel) + 0.5); };
      colors_.push_back({value(0), value(1), value(2)});
    }
  }

  bool is_exact_ = true;
  std::vector<Color> colors_;
  std::array<Slot, 1024> slots_;
  std::vector<int16_t> nearest_;
};

// ---- Writing ----

/// Compresses colour numbers with less than color_bits bits.
class Compressor {
 public:
  Compressor(Bytes &file, int color_bits) : file_(file), color_bits_(color_bits) {}

  void run(const Bytes &numbers) {
    file_.push_back(uint8_t(color_bits_));
    const int clear = 1 << color_bits_;
    reset();
    put(clear);
    int text = numbers[0];
    for (size_t i = 1; i < numbers.size(); i++) {
      const int key = text << 8 | numbers[i];
      size_t at = uint32_t(key) * 2654435769u >> 19;
      while (keys_[at] >= 0 && keys_[at] != key) at = (at + 1) % keys_.size();
      if (keys_[at] == key) {
        text = codes_[at];
        continue;
      }
      put(text);
      if (next_ == kMaxCodes) {
        put(clear);
        reset();
      } else {
        keys_[at] = key;
        codes_[at] = uint16_t(next_);
        grow();
      }
      text = numbers[i];
    }
    put(text);
    // Readers add an entry here, too, which can make the last code longer.
    if (next_ < kMaxCodes) grow();
    put(clear + 1);
    if (bit_count_ > 0) put_byte(uint8_t(bits_));
    end_block();
    file_.push_back(0);
  }

 private:
  void reset() {
    keys_.fill(-1);
    next_ = (1 << color_bits_) + 2;
    code_bits_ = color_bits_ + 1;
  }

  void grow() {
    if (next_ == 1 << code_bits_ && code_bits_ < 12) code_bits_++;
    next_++;
  }

  void put(int code) {
    bits_ |= uint32_t(code) << bit_count_;
    bit_count_ += code_bits_;
    while (bit_count_ >= 8) {
      put_byte(uint8_t(bits_));
      bits_ >>= 8;
      bit_count_ -= 8;
    }
  }

  void put_byte(uint8_t byte) {
    block_[block_size_++] = byte;
    if (block_size_ == kMaxSubBlock) end_block();
  }

  void end_block() {
    if (block_size_ == 0) return;
    file_.push_back(uint8_t(block_size_));
    file_.insert(file_.end(), block_.begin(), block_.begin() + block_size_);
    block_size_ = 0;
  }

  Bytes &file_;
  const int color_bits_;
  std::array<int32_t, 8192> keys_;
  std::array<uint16_t, 8192> codes_;
  int next_ = 0;
  int code_bits_ = 0;
  uint32_t bits_ = 0;
  int bit_count_ = 0;
  std::array<uint8_t, kMaxSubBlock> block_;
  int block_size_ = 0;
};

class GifWriter : public ChangeWriter {
 public:
  GifWriter(const cat_animation &animation, const cat_options &options)
      // Browsers slow down animations with shorter pictures.
      : ChangeWriter(animation.width, animation.height, 20),
        max_colors_(std::clamp(256 * options.quality / 100, 8, 256)),
        shown_(size_t(animation.width) * animation.height * 4) {
    if (width_ > 0xFFFF || height_ > 0xFFFF) throw Error("GIF images can't have a side longer than 65535 pixels");
    put("GIF89a");
    put_word(width_);
    put_word(height_);
    // Every picture has its own colours, so there are no shared ones.
    file_.insert(file_.end(), {0x70, 0, 0});
    if (animation.plays == 1) return;
    file_.insert(file_.end(), {0x21, 0xFF, 11});
    put("NETSCAPE2.0");
    file_.insert(file_.end(), {3, 1});
    put_word(animation.plays == 0 ? 0 : std::min(animation.plays - 1, 0xFFFF));
    file_.push_back(0);
  }

 protected:
  /// Pixels are either clear or not.
  void prepare(Bytes &picture) override {
    for (size_t i = 0; i < picture.size(); i += 4) {
      if (picture[i + 3] >= 128) {
        picture[i + 3] = 255;
      } else {
        memset(&picture[i], 0, 4);
      }
    }
  }

  void write(const Bytes &picture, int duration, const Bytes *next) override {
    Rect rect = find(shown_, picture, [](const uint8_t *a, const uint8_t *b) { return memcmp(a, b, 4) != 0; });
    // Drawing can't clear pixels, only removing this picture can. It has to cover them for that.
    bool is_removed = false;
    if (next) {
      const Rect cleared = find(picture, *next, [](const uint8_t *a, const uint8_t *b) { return a[3] > b[3]; });
      if (!cleared.empty()) {
        is_removed = true;
        rect = {std::min(rect.left, cleared.left), std::min(rect.top, cleared.top),
                std::max(rect.right, cleared.right), std::max(rect.bottom, cleared.bottom)};
      }
    }
    if (rect.empty()) rect = {0, 0, 1, 1};

    // Rounding the end instead of the duration keeps errors from adding up.
    time_ += duration;
    const int64_t delay = std::clamp<int64_t>((time_ + 5) / 10 - written_time_, 2, 0xFFFF);
    written_time_ += delay;
    write_picture(picture, rect, int(delay), is_removed ? kClear : kKeep);

    shown_ = picture;
    if (!is_removed) return;
    for (int y = rect.top; y < rect.bottom; y++) {
      memset(&shown_[(size_t(y) * width_ + rect.left) * 4], 0, size_t(rect.width()) * 4);
    }
  }

  Bytes close() override {
    file_.push_back(0x3B);
    return std::move(file_);
  }

 private:
  void put(const char *text) { file_.insert(file_.end(), text, text + strlen(text)); }

  void put_word(int value) {
    file_.push_back(uint8_t(value));
    file_.push_back(uint8_t(value >> 8));
  }

  void write_picture(const Bytes &picture, const Rect &rect, int delay, int disposal) {
    // Pixels that are clear or stay as they are don't need a colour.
    const size_t count = size_t(rect.width()) * rect.height();
    std::vector<bool> is_drawn(count);
    std::vector<Color> pixels;
    size_t at = 0;
    for (int y = rect.top; y < rect.bottom; y++) {
      for (int x = rect.left; x < rect.right; x++, at++) {
        const size_t from = (size_t(y) * width_ + x) * 4;
        if (picture[from + 3] == 0 || memcmp(&picture[from], &shown_[from], 4) == 0) continue;
        is_drawn[at] = true;
        pixels.push_back({picture[from], picture[from + 1], picture[from + 2]});
      }
    }
    const bool has_clear = pixels.size() < count;
    Palette palette(pixels, max_colors_ - has_clear);
    const int clear = int(palette.colors().size());
    int color_bits = 1;
    while (1 << color_bits < clear + has_clear) color_bits++;

    file_.insert(file_.end(), {0x21, 0xF9, 4, uint8_t(disposal << 2 | has_clear)});
    put_word(delay);
    file_.insert(file_.end(), {uint8_t(has_clear ? clear : 0), 0});
    file_.push_back(0x2C);
    put_word(rect.left);
    put_word(rect.top);
    put_word(rect.width());
    put_word(rect.height());
    file_.push_back(uint8_t(0x80 | (color_bits - 1)));
    for (const Color color : palette.colors()) file_.insert(file_.end(), {color.red, color.green, color.blue});
    file_.resize(file_.size() + ((size_t(1) << color_bits) - clear) * 3);

    const Bytes numbers = number(pixels, is_drawn, rect.width(), palette, uint8_t(clear));
    Compressor(file_, std::max(2, color_bits)).run(numbers);
  }

  /// Turns pixels into the numbers of their colours. Missing colours are mixed from dots (Floyd-Steinberg).
  static Bytes number(const std::vector<Color> &pixels, const std::vector<bool> &is_drawn, int width,
                      Palette &palette, uint8_t clear) {
    Bytes result(is_drawn.size(), clear);
    // What the pixels of this row and the next one have to make up for, in sixteenths, with a margin.
    std::vector<std::array<int, 3>> errors(width + 2), next_errors(width + 2);
    size_t from = 0;
    for (size_t at = 0; at < result.size(); at++) {
      const int x = int(at % width);
      if (x == 0 && at > 0) {
        errors.swap(next_errors);
        std::fill(next_errors.begin(), next_errors.end(), std::array<int, 3>{});
      }
      if (!is_drawn[at]) continue;
      Color color = pixels[from++];
      if (palette.is_exact()) {
        result[at] = uint8_t(palette.find(color));
        continue;
      }
      uint8_t *const channels[] = {&color.red, &color.green, &color.blue};
      for (int i = 0; i < 3; i++) *channels[i] = uint8_t(std::clamp(*channels[i] + errors[x + 1][i] / 16, 0, 255));
      const int number = palette.find(color);
      result[at] = uint8_t(number);
      const Color used = palette.colors()[number];
      const int difference[] = {color.red - used.red, color.green - used.green, color.blue - used.blue};
      for (int i = 0; i < 3; i++) {
        errors[x + 2][i] += difference[i] * 7;
        next_errors[x][i] += difference[i] * 3;
        next_errors[x + 1][i] += difference[i] * 5;
        next_errors[x + 2][i] += difference[i];
      }
    }
    return result;
  }

  const int max_colors_;
  Bytes file_;
  /// What is on the screen before the next picture is drawn.
  Bytes shown_;
  int64_t time_ = 0;
  /// In hundredths of a second, like in the file.
  int64_t written_time_ = 0;
};

}  // namespace

bool is_gif(const uint8_t *file, size_t size) {
  return size >= 6 && (memcmp(file, "GIF87a", 6) == 0 || memcmp(file, "GIF89a", 6) == 0);
}

std::unique_ptr<Reader> read_gif(const uint8_t *file, size_t size) {
  return std::make_unique<GifReader>(file, size);
}

std::unique_ptr<Writer> write_gif(const cat_animation &animation, const cat_options &options) {
  return std::make_unique<GifWriter>(animation, options);
}

Bytes encode_gif(const cat_bitmap &bitmap, const cat_options &options) {
  GifWriter writer({bitmap.width, bitmap.height, 1, 1}, options);
  writer.add(bitmap, 100);
  return writer.finish();
}

}  // namespace cat
