package com.metrolist.android.playback

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore

internal fun playbackAudioQuality(): AudioQuality {
    val configured =
        try {
            AudioQuality.valueOf(Settings.shared.audioQuality)
        } catch (_: IllegalArgumentException) {
            AudioQuality.AUTO
        }
    return when (configured) {
        AudioQuality.AUTO ->
            if (PlaybackNetworkStateStore.current.isCellular) {
                AudioQuality.LOW
            } else {
                AudioQuality.HIGH
            }

        else -> configured
    }
}

internal fun downloadAudioQuality(): AudioQuality = AudioQuality.HIGH
