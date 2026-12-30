// Connects Codecs.kt to codecs.h.
#include <android/bitmap.h>
#include <jni.h>

#include "codecs.h"

namespace {

void fail(JNIEnv *env, const char *message) {
  if (env->ExceptionCheck()) return;
  if (jclass type = env->FindClass("java/io/IOException")) env->ThrowNew(type, message);
}

/// The content of a byte array, which may be null.
class ByteArray {
 public:
  ByteArray(JNIEnv *env, jbyteArray array)
      : env_(env),
        array_(array),
        data_(array ? env->GetByteArrayElements(array, nullptr) : nullptr),
        size_(data_ ? env->GetArrayLength(array) : 0) {}
  ~ByteArray() {
    if (data_) env_->ReleaseByteArrayElements(array_, data_, JNI_ABORT);
  }
  ByteArray(const ByteArray &) = delete;

  const uint8_t *data() const { return reinterpret_cast<const uint8_t *>(data_); }
  size_t size() const { return size_; }

 private:
  JNIEnv *env_;
  jbyteArray array_;
  jbyte *data_;
  size_t size_;
};

class LockedBitmap {
 public:
  LockedBitmap(JNIEnv *env, jobject bitmap) : env_(env), bitmap_(bitmap) {
    AndroidBitmapInfo info;
    void *pixels = nullptr;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
      return;
    }
    const bool opaque = (info.flags & ANDROID_BITMAP_FLAGS_ALPHA_MASK) == ANDROID_BITMAP_FLAGS_ALPHA_OPAQUE;
    content_ = {static_cast<uint8_t *>(pixels), int(info.width), int(info.height), info.stride, CAT_RGBA, opaque};
  }
  ~LockedBitmap() { unlock(); }
  LockedBitmap(const LockedBitmap &) = delete;

  /// Null when the bitmap has another configuration.
  const cat_bitmap *get() const { return content_.pixels ? &content_ : nullptr; }

  /// Needed before throwing: Android aborts when this happens with an exception pending.
  void unlock() {
    if (content_.pixels) AndroidBitmap_unlockPixels(env_, bitmap_);
    content_.pixels = nullptr;
  }

 private:
  JNIEnv *env_;
  jobject bitmap_;
  cat_bitmap content_ = {};
};

jbyteArray to_java(JNIEnv *env, const uint8_t *data, size_t size) {
  jbyteArray array = env->NewByteArray(jsize(size));
  if (array) env->SetByteArrayRegion(array, 0, jsize(size), reinterpret_cast<const jbyte *>(data));
  return array;
}

}  // namespace

extern "C" JNIEXPORT jbyteArray JNICALL Java_com_jotrorox_catconvert_codecs_Codecs_encode(
    JNIEnv *env, jclass, jint format, jobject bitmap, jint quality, jboolean lossless, jint effort,
    jbyteArray exif) {
  LockedBitmap pixels(env, bitmap);
  const ByteArray metadata(env, exif);
  if (!pixels.get()) {
    fail(env, "Can't read the bitmap");
    return nullptr;
  }
  cat_options options = {};
  options.quality = quality;
  options.lossless = lossless;
  options.effort = static_cast<cat_effort>(effort);
  options.exif = metadata.data();
  options.exif_size = metadata.size();
  uint8_t *file = nullptr;
  size_t size = 0;
  const char *error = cat_encode(static_cast<cat_format>(format), pixels.get(), &options, &file, &size);
  pixels.unlock();
  if (error) {
    fail(env, error);
    return nullptr;
  }
  jbyteArray result = to_java(env, file, size);
  cat_free(file);
  return result;
}

extern "C" JNIEXPORT jobject JNICALL Java_com_jotrorox_catconvert_codecs_Codecs_readInfo(
    JNIEnv *env, jclass, jbyteArray file) {
  const ByteArray bytes(env, file);
  cat_info info;
  if (const char *error = cat_read_info(bytes.data(), bytes.size(), &info)) {
    fail(env, error);
    return nullptr;
  }
  jbyteArray exif = info.exif ? to_java(env, info.exif, info.exif_size) : nullptr;
  jobject result = nullptr;
  if (!env->ExceptionCheck()) {
    if (jclass type = env->FindClass("com/jotrorox/catconvert/codecs/Codecs$Info")) {
      if (jmethodID constructor = env->GetMethodID(type, "<init>", "(IIZZ[B)V")) {
        result = env->NewObject(type, constructor, info.width, info.height, jboolean(info.opaque),
                                jboolean(info.srgb), exif);
      }
    }
  }
  cat_free_info(&info);
  return result;
}

extern "C" JNIEXPORT void JNICALL Java_com_jotrorox_catconvert_codecs_Codecs_decode(
    JNIEnv *env, jclass, jbyteArray file, jint shrink, jobject bitmap) {
  const ByteArray bytes(env, file);
  LockedBitmap pixels(env, bitmap);
  if (!pixels.get()) return fail(env, "Can't write to the bitmap");
  const char *error = cat_decode(bytes.data(), bytes.size(), shrink, pixels.get());
  pixels.unlock();
  if (error) fail(env, error);
}

// ---- Animations. The Kotlin classes keep the reader or writer as a number. ----

extern "C" JNIEXPORT jlong JNICALL Java_com_jotrorox_catconvert_codecs_AnimationDecoder_open(
    JNIEnv *env, jobject, jbyteArray file, jintArray info) {
  const ByteArray bytes(env, file);
  cat_reader *reader = nullptr;
  cat_animation animation;
  if (const char *error = cat_open_reader(bytes.data(), bytes.size(), &reader, &animation)) {
    fail(env, error);
    return 0;
  }
  const jint values[] = {animation.width, animation.height, animation.frames, animation.plays};
  env->SetIntArrayRegion(info, 0, 4, values);
  return reinterpret_cast<jlong>(reader);
}

extern "C" JNIEXPORT jint JNICALL Java_com_jotrorox_catconvert_codecs_AnimationDecoder_read(
    JNIEnv *env, jobject, jlong reader, jint shrink, jobject bitmap) {
  LockedBitmap pixels(env, bitmap);
  if (!pixels.get()) {
    fail(env, "Can't write to the bitmap");
    return 0;
  }
  int duration = 0;
  const char *error = cat_read_frame(reinterpret_cast<cat_reader *>(reader), shrink, pixels.get(), &duration);
  pixels.unlock();
  if (error) fail(env, error);
  return duration;
}

extern "C" JNIEXPORT void JNICALL Java_com_jotrorox_catconvert_codecs_AnimationDecoder_close(
    JNIEnv *, jobject, jlong reader) {
  cat_close_reader(reinterpret_cast<cat_reader *>(reader));
}

extern "C" JNIEXPORT jlong JNICALL Java_com_jotrorox_catconvert_codecs_AnimationEncoder_open(
    JNIEnv *env, jobject, jint format, jint width, jint height, jint plays, jint quality, jboolean lossless,
    jint effort, jbyteArray exif) {
  const ByteArray metadata(env, exif);
  cat_options options = {};
  options.quality = quality;
  options.lossless = lossless;
  options.effort = static_cast<cat_effort>(effort);
  options.exif = metadata.data();
  options.exif_size = metadata.size();
  const cat_animation animation = {width, height, 0, plays};
  cat_writer *writer = nullptr;
  if (const char *error = cat_open_writer(static_cast<cat_format>(format), &animation, &options, &writer)) {
    fail(env, error);
  }
  return reinterpret_cast<jlong>(writer);
}

extern "C" JNIEXPORT void JNICALL Java_com_jotrorox_catconvert_codecs_AnimationEncoder_write(
    JNIEnv *env, jobject, jlong writer, jobject bitmap, jint duration) {
  LockedBitmap pixels(env, bitmap);
  if (!pixels.get()) return fail(env, "Can't read the bitmap");
  const char *error = cat_write_frame(reinterpret_cast<cat_writer *>(writer), pixels.get(), duration);
  pixels.unlock();
  if (error) fail(env, error);
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_com_jotrorox_catconvert_codecs_AnimationEncoder_finish(
    JNIEnv *env, jobject, jlong writer) {
  uint8_t *file = nullptr;
  size_t size = 0;
  if (const char *error = cat_finish_writer(reinterpret_cast<cat_writer *>(writer), &file, &size)) {
    fail(env, error);
    return nullptr;
  }
  jbyteArray result = to_java(env, file, size);
  cat_free(file);
  return result;
}

extern "C" JNIEXPORT void JNICALL Java_com_jotrorox_catconvert_codecs_AnimationEncoder_close(
    JNIEnv *, jobject, jlong writer) {
  cat_close_writer(reinterpret_cast<cat_writer *>(writer));
}
