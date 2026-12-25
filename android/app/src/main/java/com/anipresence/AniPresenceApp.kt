package com.anipresence

import android.app.Application

class AniPresenceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Detection is driven by the system-bound notification listener;
        // nothing needs polling or a persistent service at boot.
    }
}
