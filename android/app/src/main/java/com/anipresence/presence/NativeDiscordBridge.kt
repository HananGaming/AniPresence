package com.anipresence.presence

/**
 * JNI entry points implemented in C++ (`android/app/src/main/cpp/`).
 * With `discord_partner_sdk.aar` present this drives the official Discord
 * Social SDK; without it a stub library is built that reports unavailable
 * (the app stays fully functional, presence is simply not published).
 *
 * Class name/package must match the C++ symbols:
 * `Java_com_anipresence_presence_NativeDiscordBridge_native*`.
 */
class NativeDiscordBridge private constructor() {
    external fun nativeInit(appId: Long): Boolean

    external fun nativeUpdate(
        name: String,
        details: String,
        state: String,
        type: Int,
        startSeconds: Long,
        endSeconds: Long,
        largeImage: String,
        largeText: String,
        largeUrl: String,
        smallImage: String,
        smallText: String,
        smallUrl: String,
        detailsUrl: String,
        stateUrl: String,
        button1Label: String,
        button1Url: String,
        button2Label: String,
        button2Url: String,
    ): Boolean

    external fun nativeClear(): Boolean

    companion object {
        fun create(): NativeDiscordBridge? = try {
            System.loadLibrary("anipresence_discord")
            NativeDiscordBridge()
        } catch (t: Throwable) {
            null
        }
    }
}

object DiscordNative {
    private val instance: NativeDiscordBridge? by lazy { NativeDiscordBridge.create() }

    val libraryLoaded: Boolean get() = instance != null

    fun init(appId: Long): Boolean = try {
        instance?.nativeInit(appId) == true
    } catch (t: Throwable) {
        false
    }

    fun update(req: PresenceRequest): Boolean = try {
        val b = req.buttons
        instance?.nativeUpdate(
            req.name, req.details, req.state, req.type,
            req.startSeconds, req.endSeconds,
            req.largeImage, req.largeText, req.largeUrl,
            req.smallImage, req.smallText, req.smallUrl,
            req.detailsUrl, req.stateUrl,
            b.getOrElse(0) { "" to "" }.first, b.getOrElse(0) { "" to "" }.second,
            b.getOrElse(1) { "" to "" }.first, b.getOrElse(1) { "" to "" }.second,
        ) == true
    } catch (t: Throwable) {
        false
    }

    fun clear(): Boolean = try {
        instance?.nativeClear() == true
    } catch (t: Throwable) {
        false
    }
}
