package com.metrolist.shared.playback

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore

/** The quality stored as [setting], or automatic when the stored name is unknown. */
fun audioQualityOf(setting: String): AudioQuality = AudioQuality.entries.firstOrNull { it.name == setting } ?: AudioQuality.AUTO

fun playbackAudioQuality(): AudioQuality =
    when (val configured = audioQualityOf(Settings.shared.audioQuality)) {
        AudioQuality.AUTO ->
            if (PlaybackNetworkStateStore.current.isCellular) {
                AudioQuality.LOW
            } else {
                AudioQuality.HIGH
            }

        else -> configured
    }

fun downloadAudioQuality(): AudioQuality = AudioQuality.HIGH
