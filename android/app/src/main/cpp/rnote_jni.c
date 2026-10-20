#include <jni.h>
#include <stddef.h>

// The Rust core exports a C ABI. Keep JNI on the platform side so the static
// library stays identical in shape to the iPad adapter.
extern char *rnote_compose_json(const char *input);
extern char *rnote_build_path(const char *input, int mode);
extern char *rnote_build_shape_json(const char *input);
extern char *rnote_transform_json(const char *input);
extern unsigned char *rnote_svg_png(const unsigned char *input, size_t len,
                                    unsigned int max_dimension, size_t *out_len);
extern void rnote_bytes_free(unsigned char *data, size_t len);
extern int rnote_svg_size(const unsigned char *input, size_t len, double *out_width,
                          double *out_height);
extern char *rnote_svg_paths(const unsigned char *input, size_t len);
extern char *rnote_text_layout(const unsigned char *input, size_t len);
extern char *rnote_core_version(void);
extern void rnote_string_free(char *value);

static jstring take_result(JNIEnv *env, char *output) {
  if (output == NULL) {
    return NULL;
  }
  jstring result = (*env)->NewStringUTF(env, output);
  rnote_string_free(output);
  return result;
}

static jstring call_json(JNIEnv *env, jstring input,
                         char *(*function)(const char *)) {
  if (input == NULL) {
    return NULL;
  }
  const char *text = (*env)->GetStringUTFChars(env, input, NULL);
  if (text == NULL) {
    return NULL;
  }
  char *output = function(text);
  (*env)->ReleaseStringUTFChars(env, input, text);
  return take_result(env, output);
}

JNIEXPORT jstring JNICALL
Java_org_rnote_android_core_NativeCore_nativeCompose(JNIEnv *env, jclass type,
                                                     jstring input) {
  (void)type;
  return call_json(env, input, rnote_compose_json);
}

JNIEXPORT jstring JNICALL
Java_org_rnote_android_core_NativeCore_nativeBuildPath(JNIEnv *env, jclass type,
                                                       jstring input, jint mode) {
  (void)type;
  if (input == NULL) {
    return NULL;
  }
  const char *text = (*env)->GetStringUTFChars(env, input, NULL);
  if (text == NULL) {
    return NULL;
  }
  char *output = rnote_build_path(text, (int)mode);
  (*env)->ReleaseStringUTFChars(env, input, text);
  return take_result(env, output);
}

JNIEXPORT jstring JNICALL
Java_org_rnote_android_core_NativeCore_nativeBuildShape(JNIEnv *env, jclass type,
                                                        jstring input) {
  (void)type;
  return call_json(env, input, rnote_build_shape_json);
}

JNIEXPORT jstring JNICALL
Java_org_rnote_android_core_NativeCore_nativeTransform(JNIEnv *env, jclass type,
                                                       jstring input) {
  (void)type;
  return call_json(env, input, rnote_transform_json);
}

JNIEXPORT jbyteArray JNICALL
Java_org_rnote_android_core_NativeCore_nativeSvgPng(JNIEnv *env, jclass type,
                                                    jbyteArray input,
                                                    jint max_dimension) {
  (void)type;
  if (input == NULL) {
    return NULL;
  }
  jsize length = (*env)->GetArrayLength(env, input);
  jbyte *bytes = (*env)->GetByteArrayElements(env, input, NULL);
  if (bytes == NULL) {
    return NULL;
  }
  size_t out_length = 0;
  unsigned char *png = rnote_svg_png((const unsigned char *)bytes, (size_t)length,
                                     (unsigned int)max_dimension, &out_length);
  (*env)->ReleaseByteArrayElements(env, input, bytes, JNI_ABORT);
  if (png == NULL) {
    return NULL;
  }
  jbyteArray result = (*env)->NewByteArray(env, (jsize)out_length);
  if (result != NULL) {
    (*env)->SetByteArrayRegion(env, result, 0, (jsize)out_length,
                               (const jbyte *)png);
  }
  rnote_bytes_free(png, out_length);
  return result;
}

JNIEXPORT jstring JNICALL
Java_org_rnote_android_core_NativeCore_nativeTextLayout(JNIEnv *env, jclass type,
                                                        jbyteArray input) {
  (void)type;
  if (input == NULL) {
    return NULL;
  }
  jsize length = (*env)->GetArrayLength(env, input);
  jbyte *bytes = (*env)->GetByteArrayElements(env, input, NULL);
  if (bytes == NULL) {
    return NULL;
  }
  char *output = rnote_text_layout((const unsigned char *)bytes, (size_t)length);
  (*env)->ReleaseByteArrayElements(env, input, bytes, JNI_ABORT);
  if (output == NULL) {
    return NULL;
  }
  jstring result = (*env)->NewStringUTF(env, output);
  rnote_string_free(output);
  return result;
}

JNIEXPORT jstring JNICALL
Java_org_rnote_android_core_NativeCore_nativeSvgPaths(JNIEnv *env, jclass type,
                                                      jbyteArray input) {
  (void)type;
  if (input == NULL) {
    return NULL;
  }
  jsize length = (*env)->GetArrayLength(env, input);
  jbyte *bytes = (*env)->GetByteArrayElements(env, input, NULL);
  if (bytes == NULL) {
    return NULL;
  }
  char *output = rnote_svg_paths((const unsigned char *)bytes, (size_t)length);
  (*env)->ReleaseByteArrayElements(env, input, bytes, JNI_ABORT);
  if (output == NULL) {
    return NULL;
  }
  jstring result = (*env)->NewStringUTF(env, output);
  rnote_string_free(output);
  return result;
}

JNIEXPORT jfloatArray JNICALL
Java_org_rnote_android_core_NativeCore_nativeSvgSize(JNIEnv *env, jclass type,
                                                     jbyteArray input) {
  (void)type;
  if (input == NULL) {
    return NULL;
  }
  jsize length = (*env)->GetArrayLength(env, input);
  jbyte *bytes = (*env)->GetByteArrayElements(env, input, NULL);
  if (bytes == NULL) {
    return NULL;
  }
  double width = 0;
  double height = 0;
  int ok = rnote_svg_size((const unsigned char *)bytes, (size_t)length, &width,
                          &height);
  (*env)->ReleaseByteArrayElements(env, input, bytes, JNI_ABORT);
  if (!ok) {
    return NULL;
  }
  jfloatArray result = (*env)->NewFloatArray(env, 2);
  if (result != NULL) {
    jfloat values[2] = {(jfloat)width, (jfloat)height};
    (*env)->SetFloatArrayRegion(env, result, 0, 2, values);
  }
  return result;
}

JNIEXPORT jstring JNICALL
Java_org_rnote_android_core_NativeCore_nativeCoreVersion(JNIEnv *env,
                                                         jclass type) {
  (void)type;
  char *output = rnote_core_version();
  if (output == NULL) {
    return NULL;
  }
  jstring result = (*env)->NewStringUTF(env, output);
  rnote_string_free(output);
  return result;
}
