#include <jni.h>
#include <stddef.h>

// The Rust core exports a C ABI. Keep JNI on the platform side so the static
// library stays identical in shape to the iPad adapter.
extern char *rnote_compose_json(const char *input);
extern char *rnote_build_path(const char *input, int mode);
extern char *rnote_build_shape_json(const char *input);
extern char *rnote_transform_json(const char *input);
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
