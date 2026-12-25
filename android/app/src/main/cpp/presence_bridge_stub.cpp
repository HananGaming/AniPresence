// Stub Discord bridge: used when discord_partner_sdk.aar is not bundled.
// Same JNI symbols as presence_bridge.cpp; every call reports unavailable
// so the Kotlin facade can show an actionable "SDK not bundled" message.
#include <jni.h>
#include <android/log.h>

static const char *TAG = "anipresence_discord";

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_anipresence_presence_NativeDiscordBridge_nativeInit(
        JNIEnv *env, jobject thiz, jlong appId) {
    (void)env; (void)thiz; (void)appId;
    __android_log_print(ANDROID_LOG_WARN, TAG,
                        "built without Discord Social SDK; presence unavailable");
    return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_anipresence_presence_NativeDiscordBridge_nativeUpdate(
        JNIEnv *env, jobject thiz,
        jstring name, jstring details, jstring state, jint type,
        jlong startSeconds, jlong endSeconds,
        jstring largeImage, jstring largeText, jstring largeUrl,
        jstring smallImage, jstring smallText, jstring smallUrl,
        jstring detailsUrl, jstring stateUrl,
        jstring button1Label, jstring button1Url,
        jstring button2Label, jstring button2Url) {
    (void)env; (void)thiz; (void)details; (void)state; (void)type;
    (void)startSeconds; (void)endSeconds; (void)largeImage; (void)largeText;
    (void)largeUrl; (void)smallImage; (void)smallText; (void)smallUrl;
    (void)detailsUrl; (void)stateUrl; (void)button1Label; (void)button1Url;
    (void)button2Label; (void)button2Url;
    (void)name;
    return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_anipresence_presence_NativeDiscordBridge_nativeClear(
        JNIEnv *env, jobject thiz) {
    (void)env; (void)thiz;
    return JNI_FALSE;
}

}  // extern "C"
