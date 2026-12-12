package com.anipresence

import android.app.Application

/** Process entry point owning the manual dependency container. */
class AniPresenceApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.syncCoordinator.observePlayback(container.playbackRepository)
    }
}
