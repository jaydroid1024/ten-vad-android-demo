#include <jni.h>
#include <string>
#include <android/log.h>
#include "ten_vad.h"

#define LOG_TAG "TenVadJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_example_tenvaddemo_TenVad_nativeCreate(JNIEnv *env, jobject thiz, jint hop_size, jfloat threshold) {
    ten_vad_handle_t handle = nullptr;
    int result = ten_vad_create(&handle, static_cast<size_t>(hop_size), threshold);
    if (result != 0) {
        LOGE("ten_vad_create failed with result: %d", result);
        return 0;
    }
    LOGI("ten_vad_create success, hop_size=%d, threshold=%f", hop_size, threshold);
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT jint JNICALL
Java_com_example_tenvaddemo_TenVad_nativeProcess(JNIEnv *env, jobject thiz, jlong handle,
                                                   jshortArray audio_data, jfloatArray out_probability, jintArray out_flag) {
    if (handle == 0) {
        LOGE("Invalid handle");
        return -1;
    }

    ten_vad_handle_t vad_handle = reinterpret_cast<ten_vad_handle_t>(handle);

    jsize len = env->GetArrayLength(audio_data);
    jshort *audio_ptr = env->GetShortArrayElements(audio_data, nullptr);
    if (audio_ptr == nullptr) {
        LOGE("Failed to get audio data array");
        return -1;
    }

    float probability = 0.0f;
    int flag = 0;

    int result = ten_vad_process(vad_handle, audio_ptr, static_cast<size_t>(len), &probability, &flag);

    env->ReleaseShortArrayElements(audio_data, audio_ptr, JNI_ABORT);

    if (result == 0) {
        env->SetFloatArrayRegion(out_probability, 0, 1, &probability);
        jint flagInt = flag;
        env->SetIntArrayRegion(out_flag, 0, 1, &flagInt);
    } else {
        LOGE("ten_vad_process failed with result: %d", result);
    }

    return result;
}

JNIEXPORT void JNICALL
Java_com_example_tenvaddemo_TenVad_nativeDestroy(JNIEnv *env, jobject thiz, jlong handle) {
    if (handle == 0) {
        return;
    }
    ten_vad_handle_t vad_handle = reinterpret_cast<ten_vad_handle_t>(handle);
    ten_vad_destroy(&vad_handle);
    LOGI("ten_vad_destroy called");
}

JNIEXPORT jstring JNICALL
Java_com_example_tenvaddemo_TenVad_nativeGetVersion(JNIEnv *env, jobject thiz) {
    const char *version = ten_vad_get_version();
    return env->NewStringUTF(version);
}

}
