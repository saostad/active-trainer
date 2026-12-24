package com.activetrainer.audio

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings

/**
 * Tracks the active Android audio objects separately from the lifetime of a TV connection. Android can send one [kind] of
 * player to the TV and another to the phone, so a miss stays reported until a player of the same kind reaches the TV.
 */
internal class HdmiRoutes<P : Any, D : Any>(
    private val request: (P, D?) -> Boolean,
    private val reportMismatch: (Boolean) -> Unit,
    private val kind: (P) -> Any = { it },
) {
    private val players = mutableMapOf<P, () -> Boolean>()
    private val missed = mutableSetOf<Any>()
    private var target: D? = null

    fun update(enabled: Boolean, hdmi: D?) {
        val next = hdmi.takeIf { enabled }
        if (target == next) return
        target = next
        change { missed.clear() }
        players.keys.forEach { if (!request(it, next)) miss(it) }
    }

    fun attach(player: P, playing: () -> Boolean = { true }) {
        if (players.put(player, playing) == null && target != null && !request(player, target)) miss(player)
    }

    /** Keeps what was missed: a chime lasts seconds, and the next one would miss the TV as well. */
    fun detach(player: P) {
        players.remove(player)
    }

    fun observed(player: P, device: D?) {
        val playing = players[player] ?: return
        if (device == null || target == null || !playing()) return
        if (device == target) change { missed.remove(kind(player)) } else miss(player)
    }

    fun contains(player: P) = player in players

    private fun miss(player: P) = change { missed.add(kind(player)) }

    private fun change(edit: () -> Unit) {
        val wasClear = missed.isEmpty()
        edit()
        if (wasClear != missed.isEmpty()) reportMismatch(missed.isNotEmpty())
    }
}

/** App-scoped playback preferences. Never change system volume or routing for other apps. */
internal class GameAudioOutput(
    private val manager: AudioManager,
    val notices: NoticeCenter,
) : AudioDeviceCallback(), AudioRouting.OnRoutingChangedListener {
    private val main = Handler(Looper.getMainLooper())
    private var preferHdmi = AppSettings().preferHdmiAudio
    private val routes = HdmiRoutes<AudioRouting, AudioDeviceInfo>(::request, ::reportMismatch, kind = { it.javaClass })

    init {
        manager.registerAudioDeviceCallback(this, main)
        refresh()
    }

    fun configure(enabled: Boolean) {
        if (enabled == preferHdmi) return
        preferHdmi = enabled
        refresh()
    }

    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()

    private fun refresh() {
        val hdmi = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_HDMI_ARC ||
                it.type == AudioDeviceInfo.TYPE_HDMI_EARC
        }
        routes.update(preferHdmi, hdmi)
    }

    fun attach(player: AudioRouting, staticFrames: Int? = null) {
        routes.attach(player) {
            when (player) {
                // Android can report the idle speaker after a one-shot has finished, even
                // while the cached track's play state still says PLAYING.
                is AudioTrack -> player.playState == AudioTrack.PLAYSTATE_PLAYING &&
                    (staticFrames == null || player.playbackHeadPosition < staticFrames)
                is MediaPlayer -> player.isPlaying
                else -> false
            }
        }
        player.addOnRoutingChangedListener(this, main)
    }

    override fun onRoutingChanged(router: AudioRouting) {
        if (routes.contains(router)) routes.observed(router, router.routedDevice)
    }

    private fun request(player: AudioRouting, device: AudioDeviceInfo?): Boolean = try {
        player.setPreferredDevice(device)
    } catch (e: RuntimeException) {
        notices.error("audio-route-error", tr("Couldn’t switch audio. Reconnect HDMI and try again.",
            "تغییر خروجی صدا ممکن نشد. کابل HDMI را دوباره وصل کنید."), "audio", "Set preferred output failed", e)
        false
    }

    private fun reportMismatch(failed: Boolean) {
        if (failed) {
            notices.fallback(
                "audio-route", tr("Using Android’s audio output. Select the TV in the phone’s volume panel.",
                    "صدا از خروجی اندروید پخش می‌شود. تلویزیون را در پنل صدای گوشی انتخاب کنید."),
                "audio", "Use preferred game output", "Android did not route playback as requested", "Android audio output",
            )
        } else {
            notices.clear("audio-route")
            notices.clear("audio-route-error")
        }
    }

    fun release(player: AudioRouting) {
        if (routes.contains(player)) {
            routes.detach(player)
            player.removeOnRoutingChangedListener(this)
        }
        when (player) {
            is AudioTrack -> player.release()
            is MediaPlayer -> player.release()
        }
    }

    fun close() = manager.unregisterAudioDeviceCallback(this)
}
