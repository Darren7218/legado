package io.legado.app.help

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import io.legado.app.R
import splitties.systemservices.audioManager

enum class MediaPlaybackState {
    STOPPED,
    BUFFERING,
    PAUSED,
    PLAYING,
}

class AudioFocusHandle internal constructor(
    val listener: AudioManager.OnAudioFocusChangeListener,
    val request: AudioFocusRequest?,
)

object MediaHelp {

    fun buildAudioFocusRequest(
        audioFocusChangeListener: AudioManager.OnAudioFocusChangeListener,
    ): AudioFocusHandle {
        val request = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
        } else {
            null
        }
        return AudioFocusHandle(audioFocusChangeListener, request)
    }

    /**
     * @return 音频焦点
     */
    fun requestFocus(focusRequest: AudioFocusHandle): Boolean {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest.request != null) {
            audioManager.requestAudioFocus(focusRequest.request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusRequest.listener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            )
        }
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun abandonFocus(focusRequest: AudioFocusHandle) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest.request != null) {
            audioManager.abandonAudioFocusRequest(focusRequest.request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusRequest.listener)
        }
    }

    /**
     * 播放静音音频,用来获取音频焦点
     */
    fun playSilentSound(mContext: Context) {
        kotlin.runCatching {
            // Stupid Android 8 "Oreo" hack to make media buttons work
            val mMediaPlayer = MediaPlayer.create(mContext, R.raw.silent_sound)
            mMediaPlayer.setOnCompletionListener { mMediaPlayer.release() }
            mMediaPlayer.start()
        }
    }
}
