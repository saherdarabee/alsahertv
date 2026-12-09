package com.alsaher.tv.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.alsaher.tv.R
import com.alsaher.tv.data.Config
import com.alsaher.tv.data.Playable
import com.alsaher.tv.data.PlayerQueue
import com.alsaher.tv.data.Prefs
import com.alsaher.tv.ui.theme.ThemeManager
import com.alsaher.tv.ui.theme.Ui

/**
 * المشغّل: يدعم HLS (m3u8) و MP4 والبث المباشر.
 * في القنوات: الأسهم فوق/تحت أو أزرار القنوات لتغيير القناة.
 * في الأفلام: يكمل من حيث توقفت، وينتقل للحلقة التالية تلقائياً.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : FragmentActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var overlay: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val hideOverlay = Runnable { overlay.visibility = View.GONE }
    private var triedHls = false
    private var errorRetries = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        playerView = findViewById(R.id.player_view)
        overlay = findViewById(R.id.overlay)
        val p = ThemeManager.current(this)
        overlay.background = Ui.rounded(Ui.withAlpha(p.surface, 220), Ui.dp(this, 12f).toFloat(), p.accent, Ui.dp(this, 2f))
        overlay.setTextColor(p.text)

        if (PlayerQueue.items.isEmpty()) {
            finish()
            return
        }
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        playerView.useController = !PlayerQueue.live
        playerView.keepScreenOn = true
        playerView.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        if (PlayerQueue.items.isNotEmpty() && player == null) initPlayer()
    }

    override fun onStop() {
        savePosition()
        releasePlayer()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun initPlayer() {
        val p = ExoPlayer.Builder(this).build()
        p.addListener(listener)
        playerView.player = p
        player = p
        playCurrent()
    }

    private fun releasePlayer() {
        player?.let {
            it.removeListener(listener)
            it.release()
        }
        player = null
        playerView.player = null
    }

    private fun playCurrent() {
        val item = PlayerQueue.current ?: run {
            finish()
            return
        }
        triedHls = false
        errorRetries = 0
        prepare(item, forceHls = false)
        if (PlayerQueue.live) {
            showOverlay(getString(R.string.channel_hint, item.title, PlayerQueue.index + 1, PlayerQueue.items.size), 4000)
        } else {
            showOverlay(item.title, 3000)
        }
    }

    private fun prepare(item: Playable, forceHls: Boolean) {
        val p = player ?: return
        val userAgent = item.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
            ?: Config.USER_AGENT
        val extraHeaders = item.headers.filterKeys { !it.equals("User-Agent", true) }

        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setDefaultRequestProperties(extraHeaders)

        val builder = MediaItem.Builder().setUri(item.url)
        if (forceHls || item.url.contains(".m3u8", ignoreCase = true)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(builder.build())

        p.setMediaSource(mediaSource)
        if (!PlayerQueue.live) {
            val saved = Prefs.position(this, item.url)
            if (saved > 0) p.seekTo(saved)
        }
        p.playWhenReady = true
        p.prepare()
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) errorRetries = 0
            if (playbackState == Player.STATE_ENDED && !PlayerQueue.live) {
                PlayerQueue.current?.let { Prefs.clearPosition(this@PlayerActivity, it.url) }
                next()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val p = player ?: return
            val item = PlayerQueue.current ?: return

            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                p.seekToDefaultPosition()
                p.prepare()
                return
            }
            val lower = item.url.lowercase()
            val looksProgressive = lower.contains(".mp4") || lower.contains(".mkv") || lower.contains(".m3u8")
            if (!triedHls && !looksProgressive) {
                // روابط بث بدون امتداد واضح غالباً تكون HLS
                triedHls = true
                prepare(item, forceHls = true)
                return
            }
            if (PlayerQueue.live && errorRetries < 1) {
                errorRetries++
                handler.postDelayed({ player?.let { it.prepare(); it.play() } }, 2000)
                return
            }
            showOverlay(getString(R.string.stream_error, item.title), 6000)
        }
    }

    private fun next() {
        val nextIndex = PlayerQueue.index + 1
        if (nextIndex < PlayerQueue.items.size) {
            PlayerQueue.index = nextIndex
            playCurrent()
        } else {
            finish()
        }
    }

    private fun switchChannel(delta: Int) {
        val size = PlayerQueue.items.size
        if (size <= 1) return
        PlayerQueue.index = ((PlayerQueue.index + delta) % size + size) % size
        playCurrent()
    }

    private fun savePosition() {
        if (PlayerQueue.live) return
        val p = player ?: return
        val item = PlayerQueue.current ?: return
        val duration = p.duration
        val position = p.currentPosition
        if (duration == C.TIME_UNSET || duration <= 0) return
        if (position > 30_000 && position < duration - 60_000) {
            Prefs.savePosition(this, item.url, position)
        } else if (position >= duration - 60_000) {
            Prefs.clearPosition(this, item.url)
        }
    }

    private fun showOverlay(text: String, durationMs: Long) {
        overlay.text = text
        overlay.visibility = View.VISIBLE
        handler.removeCallbacks(hideOverlay)
        handler.postDelayed(hideOverlay, durationMs)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (PlayerQueue.live) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                        switchChannel(+1)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                        switchChannel(-1)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_INFO -> {
                        PlayerQueue.current?.let {
                            showOverlay(getString(R.string.channel_hint, it.title, PlayerQueue.index + 1, PlayerQueue.items.size), 4000)
                        }
                        return true
                    }
                }
            } else {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        savePosition()
                        next()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        if (PlayerQueue.index > 0) {
                            PlayerQueue.index = PlayerQueue.index - 1
                            playCurrent()
                        }
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
