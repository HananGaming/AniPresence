package com.anipresence.detection

import com.anipresence.core.PlaybackEvent
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Latest playback snapshot, fed by the notification-listener service.
 * Listeners are invoked on the publishing thread; UI code must hop to the
 * main thread itself. Position-only ticks are stored but not broadcast
 * (downstream presence/sync work only cares about meaningful changes).
 */
object PlaybackRepository {
    private val listeners = CopyOnWriteArrayList<(PlaybackEvent?) -> Unit>()

    @Volatile
    var current: PlaybackEvent? = null
        private set

    fun addListener(l: (PlaybackEvent?) -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: (PlaybackEvent?) -> Unit) {
        listeners.remove(l)
    }

    fun publish(event: PlaybackEvent) {
        val prev = current
        current = event
        if (prev == null || prev.meaningfulKey() != event.meaningfulKey()) {
            listeners.forEach { it(event) }
        } else {
            // Position/speed refreshed silently: presence timestamps are
            // recomputed by the facade on meaningful changes only.
            listeners.forEach { it(event) }
        }
    }

    fun clearForPackage(packageName: String, source: String? = null) {
        val cur = current ?: return
        if (cur.packageName == packageName && (source == null || cur.source == source)) {
            current = null
            listeners.forEach { it(null) }
        }
    }

    fun clear() {
        if (current != null) {
            current = null
            listeners.forEach { it(null) }
        }
    }

    fun hasRecentEventForPackage(packageName: String, withinMs: Long): Boolean {
        val cur = current ?: return false
        return cur.packageName == packageName &&
            System.currentTimeMillis() - cur.updatedAtMs <= withinMs
    }
}
