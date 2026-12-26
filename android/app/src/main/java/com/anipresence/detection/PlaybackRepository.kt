package com.anipresence.detection

import com.anipresence.core.PlaybackEvent
import java.util.concurrent.CopyOnWriteArrayList

/**
 * All currently-active playback snapshots, fed by the
 * notification-listener service. Several players can be active at once
 * (e.g. a paused TV episode plus playing music); every source keeps its
 * own slot keyed by package + source so the UI can list them all.
 *
 * [current] remains the single "best" event (playing first, then the
 * most recently updated) for downstream consumers that can only publish
 * one thing at a time — Discord presence shows that one, the UI list
 * shows [activeEvents]. Listeners are invoked on the publishing thread;
 * UI code must hop to the main thread itself. Snapshot listeners fire
 * only when the set of sessions (or their meaningful fields) changes;
 * position-only ticks are reflected by readers extrapolating from
 * `positionMs`/`updatedAtMs`/`speed` instead of rebroadcasting.
 */
object PlaybackRepository {
    private val listeners = CopyOnWriteArrayList<(PlaybackEvent?) -> Unit>()
    private val snapshotListeners = CopyOnWriteArrayList<(List<PlaybackEvent>) -> Unit>()

    private val lock = Any()
    private val active = LinkedHashMap<String, PlaybackEvent>()

    private fun keyOf(event: PlaybackEvent): String =
        "${event.packageName}|${event.source}"

    @Volatile
    var current: PlaybackEvent? = null
        private set

    private fun stateRank(state: String): Int = when (state) {
        "playing" -> 0
        "buffering" -> 1
        "paused" -> 2
        else -> 3
    }

    /** Every active session, best (playing / most recent) first. */
    fun activeEvents(): List<PlaybackEvent> = synchronized(lock) {
        active.values.sortedWith(
            compareBy<PlaybackEvent> { stateRank(it.state) }
                .thenByDescending { it.updatedAtMs }
        )
    }

    private fun snapshotSignature(events: List<PlaybackEvent>): String =
        events.joinToString(";") { "${it.meaningfulKey()}@${it.state}" }

    fun addListener(l: (PlaybackEvent?) -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: (PlaybackEvent?) -> Unit) {
        listeners.remove(l)
    }

    fun addSnapshotListener(l: (List<PlaybackEvent>) -> Unit) {
        snapshotListeners.add(l)
    }

    fun removeSnapshotListener(l: (List<PlaybackEvent>) -> Unit) {
        snapshotListeners.remove(l)
    }

    fun publish(event: PlaybackEvent) {
        val snapshot: List<PlaybackEvent>
        val best: PlaybackEvent?
        synchronized(lock) {
            active[keyOf(event)] = event
            snapshot = active.values.sortedWith(
                compareBy<PlaybackEvent> { stateRank(it.state) }
                    .thenByDescending { it.updatedAtMs }
            )
            best = snapshot.firstOrNull()
            current = best
        }
        listeners.forEach { it(best) }
        notifySnapshotIfChanged(snapshot)
    }

    /** Drop the slot for one package/source (session ended or removed). */
    fun removeForPackage(packageName: String, source: String? = null) {
        val snapshot: List<PlaybackEvent>
        val best: PlaybackEvent?
        synchronized(lock) {
            val keys = active.keys.filter {
                val parts = it.split("|", limit = 2)
                parts[0] == packageName && (source == null || parts.getOrNull(1) == source)
            }
            if (keys.isEmpty()) return
            keys.forEach { active.remove(it) }
            snapshot = active.values.sortedWith(
                compareBy<PlaybackEvent> { stateRank(it.state) }
                    .thenByDescending { it.updatedAtMs }
            )
            best = snapshot.firstOrNull()
            current = best
        }
        listeners.forEach { it(best) }
        notifySnapshotIfChanged(snapshot)
    }

    fun clearForPackage(packageName: String, source: String? = null) =
        removeForPackage(packageName, source)

    fun clear() {
        val hadAny = synchronized(lock) {
            val had = active.isNotEmpty()
            active.clear()
            current = null
            had
        }
        if (!hadAny) return
        lastSnapshotSignature = ""
        listeners.forEach { it(null) }
        snapshotListeners.forEach { it(emptyList()) }
    }

    @Volatile
    private var lastSnapshotSignature: String = ""

    private fun notifySnapshotIfChanged(snapshot: List<PlaybackEvent>) {
        val sig = snapshotSignature(snapshot)
        if (sig == lastSnapshotSignature) return
        lastSnapshotSignature = sig
        snapshotListeners.forEach { it(snapshot) }
    }

    fun hasRecentEventForPackage(packageName: String, withinMs: Long): Boolean =
        activeEvents().any {
            it.packageName == packageName &&
                System.currentTimeMillis() - it.updatedAtMs <= withinMs
        }
}
