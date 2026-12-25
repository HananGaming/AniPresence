// Real Discord bridge: official Discord Social SDK (C++ standalone).
// Built only when android/app/libs/discord_partner_sdk.aar is present
// (Gradle sets DISCORD_SDK_REAL=ON and enables Prefab). Settings:
//   - exactly one translation unit (this one) defines
//     DISCORDPP_IMPLEMENTATION before including discordpp.h
//   - no Connect()/OAuth: unauthenticated RPC (Social SDK >= 1.10) to the
//     installed, signed-in Discord Android app, per Discord's
//     "Rich Presence Without Authentication" guide.
//   - a dedicated thread pumps discordpp::RunCallbacks() (we have no
//     game loop); all Client calls are serialised with g_mutex.
#define DISCORDPP_IMPLEMENTATION
#if __has_include(<discord_partner_sdk/discordpp.h>)
#include <discord_partner_sdk/discordpp.h>
#else
#include "discordpp.h"
#endif

#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <chrono>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <thread>

static const char *TAG = "anipresence_discord";

static std::mutex g_mutex;
static std::shared_ptr<discordpp::Client> g_client;
static std::thread g_thread;
static std::atomic<bool> g_running{false};

static std::string jstringToString(JNIEnv *env, jstring value) {
    if (value == nullptr) return "";
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return "";
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_anipresence_presence_NativeDiscordBridge_nativeInit(
        JNIEnv *env, jobject thiz, jlong appId) {
    (void)env; (void)thiz;
    if (appId <= 0) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "refusing init with appId=%lld", (long long)appId);
        return JNI_FALSE;
    }
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_client != nullptr) return JNI_TRUE;

    g_client = std::make_shared<discordpp::Client>();
    g_client->SetApplicationId(static_cast<uint64_t>(appId));
    g_running.store(true);
    g_thread = std::thread([]() {
        while (g_running.load()) {
            discordpp::RunCallbacks();
            std::this_thread::sleep_for(std::chrono::milliseconds(10));
        }
    });
    g_thread.detach();
    __android_log_print(ANDROID_LOG_INFO, TAG, "Discord Social SDK initialised (unauthenticated RPC)");
    return JNI_TRUE;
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
    (void)thiz;
    std::string sName = jstringToString(env, name);
    std::string sDetails = jstringToString(env, details);
    std::string sState = jstringToString(env, state);
    std::string sLargeImage = jstringToString(env, largeImage);
    std::string sLargeText = jstringToString(env, largeText);
    std::string sLargeUrl = jstringToString(env, largeUrl);
    std::string sSmallImage = jstringToString(env, smallImage);
    std::string sSmallText = jstringToString(env, smallText);
    std::string sSmallUrl = jstringToString(env, smallUrl);
    std::string sDetailsUrl = jstringToString(env, detailsUrl);
    std::string sStateUrl = jstringToString(env, stateUrl);
    std::string sB1Label = jstringToString(env, button1Label);
    std::string sB1Url = jstringToString(env, button1Url);
    std::string sB2Label = jstringToString(env, button2Label);
    std::string sB2Url = jstringToString(env, button2Url);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_client == nullptr) return JNI_FALSE;

    discordpp::Activity activity;
    switch (type) {
        case 1: activity.SetType(discordpp::ActivityTypes::Listening); break;
        case 2: activity.SetType(discordpp::ActivityTypes::Watching); break;
        case 0:
        default: activity.SetType(discordpp::ActivityTypes::Playing); break;
    }
    if (!sName.empty()) activity.SetName(sName);
    if (!sDetails.empty()) activity.SetDetails(sDetails);
    if (!sState.empty()) activity.SetState(sState);
    if (!sDetailsUrl.empty()) activity.SetDetailsUrl(sDetailsUrl);
    if (!sStateUrl.empty()) activity.SetStateUrl(sStateUrl);

    if (startSeconds > 0 || endSeconds > 0) {
        discordpp::ActivityTimestamps timestamps;
        if (startSeconds > 0) timestamps.SetStart(static_cast<int64_t>(startSeconds));
        if (endSeconds > 0) timestamps.SetEnd(static_cast<int64_t>(endSeconds));
        activity.SetTimestamps(timestamps);
    }

    if (!sLargeImage.empty() || !sSmallImage.empty()) {
        discordpp::ActivityAssets assets;
        if (!sLargeImage.empty()) assets.SetLargeImage(sLargeImage);
        if (!sLargeText.empty()) assets.SetLargeText(sLargeText);
        if (!sLargeUrl.empty()) assets.SetLargeUrl(sLargeUrl);
        if (!sSmallImage.empty()) assets.SetSmallImage(sSmallImage);
        if (!sSmallText.empty()) assets.SetSmallText(sSmallText);
        if (!sSmallUrl.empty()) assets.SetSmallUrl(sSmallUrl);
        activity.SetAssets(assets);
    }

    auto addButton = [&activity](const std::string &label, const std::string &url) {
        if (label.empty() || url.empty()) return;
        discordpp::ActivityButton button;
        button.SetLabel(label);
        button.SetUrl(url);
        activity.AddButton(button);
    };
    addButton(sB1Label, sB1Url);
    addButton(sB2Label, sB2Url);

    g_client->UpdateRichPresence(activity, [](discordpp::ClientResult result) {
        if (!result.Successful()) {
            __android_log_print(ANDROID_LOG_WARN, TAG, "UpdateRichPresence failed");
        }
    });
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_anipresence_presence_NativeDiscordBridge_nativeClear(
        JNIEnv *env, jobject thiz) {
    (void)env; (void)thiz;
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_client == nullptr) return JNI_FALSE;
    g_client->ClearRichPresence();
    return JNI_TRUE;
}

}  // extern "C"
