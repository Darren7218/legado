package io.legado.app.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.bumptech.glide.Glide
import com.shuyu.gsyvideoplayer.listener.GSYSampleCallBack
import io.legado.app.R
import io.legado.app.base.BaseService
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.IntentAction
import io.legado.app.constant.NotificationId
import io.legado.app.help.AudioFocusHandle
import io.legado.app.help.MediaHelp
import io.legado.app.help.MediaPlaybackState
import io.legado.app.help.RemoteControlPlayer
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.glide.ImageLoader
import io.legado.app.help.gsyVideo.FloatingPlayer
import io.legado.app.model.VideoPlay
import io.legado.app.ui.video.VideoPlayerActivity
import io.legado.app.utils.activityPendingIntent
import io.legado.app.utils.notifySafely
import io.legado.app.utils.printOnDebug
import io.legado.app.utils.servicePendingIntent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import splitties.systemservices.notificationManager
import kotlin.math.abs

/**
 * 视频悬浮窗服务
 */
class VideoPlayService : BaseService(), AudioManager.OnAudioFocusChangeListener {
    companion object {
        private val videoSessionIdSeq = java.util.concurrent.atomic.AtomicLong(0L)
        @JvmStatic
        var pause = true
            private set
        private const val APP_ACTION_STOP = "Stop"
    }
    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private val mFocusRequestDelegate = lazy {
        MediaHelp.buildAudioFocusRequest(this)
    }
    private val mFocusRequest: AudioFocusHandle by mFocusRequestDelegate
    private var needResumeOnAudioFocusGain = false
    @OptIn(UnstableApi::class)
    private val remotePlayerDelegate = lazy {
        RemoteControlPlayer(
            mediaId = "videoPlay",
            onPlay = { resume() },
            onPause = { pause() },
            onStop = { stop() },
            onSkipToNext = { VideoPlay.upDurIndex(1, playerView) },
            onSkipToPrevious = { VideoPlay.upDurIndex(-1, playerView) },
            onSeekTo = { pos -> playerView.seekTo(pos) },
        )
    }
    private val remotePlayer by remotePlayerDelegate
    @OptIn(UnstableApi::class)
    private val mediaSessionDelegate = lazy {
        RemoteControlPlayer.buildMediaSession(
            context = this,
            id = "videoPlayService:${videoSessionIdSeq.incrementAndGet()}",
            player = remotePlayer,
            customActions = mapOf(
                APP_ACTION_STOP to ::stop,
            ),
        )
    }
    private val mediaSession: MediaSession by mediaSessionDelegate
    private val floatingView by lazy {
        LayoutInflater.from(this).inflate(R.layout.floating_video_player, FrameLayout(this), false)
    }
    private var playerInitialized = false
    private val playerView by lazy {
        playerInitialized = true
        floatingView.findViewById<FloatingPlayer>(R.id.floatingPlayerView)
    }
    private var isNew = true
    private var handingOffToActivity = false
    private var mediaNotificationReady = false
    private var upNotificationJob: Coroutine<*>? = null
    private var animator: SpringAnimation? = null
    private var edgeObjectAnimator: ValueAnimator? = null
    private var cover: Bitmap =
        BitmapFactory.decodeResource(appCtx.resources, R.drawable.icon_read_book)
    private var upPlayProgressJob: Job? = null
    private var broadcastReceiver: BroadcastReceiver? = null
    private val activityLifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (activity is VideoPlayerActivity &&
                !activity.intent.getBooleanExtra("forwardedToFloatingWindow", false)
            ) {
                // 确保 Activity 创建完成后才停止服务,留够时间复制播放器
                stop()
            }
        }

        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    private fun updateViewPosition() {
        try {
            windowManager.updateViewLayout(floatingView, params)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun cancelAnimator() {
        animator?.cancel()
        edgeObjectAnimator?.cancel()
    }

    private val layoutParamsXProperty =
        object : FloatPropertyCompat<WindowManager.LayoutParams>("x") {
            override fun getValue(layoutParams: WindowManager.LayoutParams): Float {
                return layoutParams.x.toFloat()
            }

            override fun setValue(layoutParams: WindowManager.LayoutParams, value: Float) {
                layoutParams.x = value.toInt()
                updateViewPosition()
            }
        }

    private fun startEdgeAnimation() {
        val displayMetrics = resources.displayMetrics
        val screenWidth = displayMetrics.widthPixels
        val screenHeight = displayMetrics.heightPixels
        val viewWidth = floatingView.width
        val viewHeight = floatingView.height
        val currentX = params.x
        val endX = if (viewWidth == screenWidth) {
            0
        } else if (currentX + viewWidth / 2 > screenWidth / 2) {
            screenWidth - viewWidth - 30
        } else {
            30
        }
        val currentY = params.y
        var endY = currentY
        if (currentY < 30) {
            endY = 30
        } else if (currentY > screenHeight - viewHeight - 60) {
            endY = screenHeight - viewHeight - 60
        }
        if (endY != currentY) {
            edgeObjectAnimator?.cancel()
            edgeObjectAnimator = ValueAnimator.ofInt(currentY, endY).apply {
                duration = 200
                interpolator = DecelerateInterpolator()
                addUpdateListener { animation ->
                    params.y = animation.animatedValue as Int
                    updateViewPosition()
                }
                start()
            }
        }
        animator?.cancel()
        animator = SpringAnimation(params, layoutParamsXProperty, endX.toFloat()).apply {
            spring.stiffness = SpringForce.STIFFNESS_LOW  // 低刚度更Q弹
            spring.dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY  // 中等阻尼
            start()
        }
    }

    override fun onCreate() {
        super.onCreate()
        initMediaSession()
        initBroadcastReceiver()
        application.registerActivityLifecycleCallbacks(activityLifecycleCallbacks)
    }

    private fun loadCoverAsync() {
        val book = VideoPlay.book
        val coverPath = book?.getDisplayCover() ?: VideoPlay.getDisplayCover()
        val sourceOrigin = if (book != null) {
            book.getCoverSourceOrigin()
        } else {
            VideoPlay.source?.getKey()
        }
        execute {
            val target = ImageLoader
                .loadBitmap(
                    this@VideoPlayService,
                    coverPath,
                    sourceOrigin,
                )
                .override(512, 512)
                .submit()
            try {
                val loaded = target.get()
                if (loaded.width > 16 && loaded.height > 16) {
                    val config = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                        loaded.config == Bitmap.Config.HARDWARE
                    ) {
                        Bitmap.Config.ARGB_8888
                    } else {
                        loaded.config ?: Bitmap.Config.ARGB_8888
                    }
                    loaded.copy(config, false)
                } else {
                    null
                }
            } finally {
                Glide.with(this@VideoPlayService).clear(target)
            }
        }.onSuccess { copied ->
            if (lifecycle.currentState == Lifecycle.State.DESTROYED || copied == null) return@onSuccess
            cover = copied
            upMediaMetadata()
            upVideoPlayNotification()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startResult = super.onStartCommand(intent, flags, startId)
        if (startResult == START_NOT_STICKY) return startResult
        if (!Settings.canDrawOverlays(this)) {
            io.legado.app.constant.AppLog.put("缺少悬浮窗权限，无法从服务启动视频悬浮窗")
            if (intent?.getBooleanExtra("isNew", true) == false) {
                VideoPlay.release()
            }
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (intent == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        intent.action?.let { action ->
            if (!playerInitialized || floatingView.parent == null) {
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            when (action) {
                IntentAction.pause -> pause()
                IntentAction.resume -> resume()
                IntentAction.prev -> VideoPlay.upDurIndex(-1, playerView)
                IntentAction.next -> VideoPlay.upDurIndex(1, playerView)
                IntentAction.stop -> stop()
            }
            return startResult
        }
        isNew = intent.getBooleanExtra("isNew", true)
        handingOffToActivity = false
        upNotificationJob?.cancel()
        if (isNew) {
            mediaNotificationReady = false
            VideoPlay.stopLoading()
            VideoPlay.releaseAllVideos()
            tryStartForegroundNotification()
            val videoUrl = intent.getStringExtra("videoUrl")
            VideoPlay.videoUrl = videoUrl
            VideoPlay.singleUrl = videoUrl != null
            VideoPlay.videoTitle = intent.getStringExtra("videoTitle")
            val sourceKey = intent.getStringExtra("sourceKey")
            val sourceType = intent.getIntExtra("sourceType", 0)
            val bookUrl = intent.getStringExtra("bookUrl")
            val record = intent.getStringExtra("record")
            VideoPlay.inBookshelf = intent.getBooleanExtra("inBookshelf", true)
            setupPlayerView()
            if (floatingView.parent == null) {
                createFloatingWindow()
            }
            execute {
                VideoPlay.initSource(sourceKey, sourceType, bookUrl, record)
            }.onSuccess { initialized ->
                if (!initialized) {
                    stopSelfResult(startId)
                } else {
                    loadCoverAsync()
                    VideoPlay.startPlay(playerView)
                    VideoPlay.saveRead()
                }
            }.onError {
                AppLog.put("初始化视频源出错\n${it.localizedMessage}", it)
                stopSelfResult(startId)
            }
        } else {
            setupPlayerView()
            if (floatingView.parent == null) {
                createFloatingWindow()
            }
            loadCoverAsync()
            VideoPlay.clonePlayState(playerView)
            playerView.setSurfaceToPlay()
            playerView.startAfterPrepared()
            if (!requestFocus()) {
                pause(fromCB = false, abandonFocus = false)
            } else {
                upPlayProgress()
            }
            mediaNotificationReady = true
            upVideoPlayNotification()
        }
        return startResult
    }

    private fun initMediaSession() {
        mediaSession
    }

    private fun upVideoPlayNotification() {
        if (!mediaNotificationReady) return
        upNotificationJob?.cancel()
        upNotificationJob = execute {
            try {
                val notification = createNotification()
                withContext(Main) {
                    if (mediaNotificationReady) {
                        notificationManager.notifySafely(
                            this@VideoPlayService,
                            NotificationId.VideoPlayService,
                            notification.build()
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("创建视频播放通知出错,${e.localizedMessage}", e, true)
            }
        }
    }

    override fun startForegroundNotification() {
        val notification = NotificationCompat.Builder(this, AppConst.channelIdReadAloud)
            .setSmallIcon(R.drawable.ic_volume_up)
            .setSubText(getString(R.string.video))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(getString(R.string.video))
            .setContentIntent(activityPendingIntent<VideoPlayerActivity>("activity"))
            .build()
        startForeground(NotificationId.VideoPlayService, notification)
    }

    /**
     * 断开耳机监听
     */
    private fun initBroadcastReceiver() {
        broadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (AudioManager.ACTION_AUDIO_BECOMING_NOISY == intent.action) {
                    pause()
                }
            }
        }
        val intentFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(
            this,
            broadcastReceiver,
            intentFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onAudioFocusChange(focusChange: Int) {
        if (AppConfig.ignoreAudioFocus) {
            AppLog.put("忽略音频焦点处理(视频)")
            return
        }
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (needResumeOnAudioFocusGain) {
                    AppLog.put("音频焦点获得,继续播放视频")
                    resume()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                AppLog.put("音频焦点丢失,暂停播放视频")
                needResumeOnAudioFocusGain = false
                pause()
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                AppLog.put("音频焦点暂时丢失,暂停播放视频")
                if (!pause) {
                    needResumeOnAudioFocusGain = true
                    pause(abandonFocus = false)
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                AppLog.put("音频焦点短暂丢失,不做处理")
            }
        }
    }

    private fun requestFocus(): Boolean {
        if (AppConfig.ignoreAudioFocus) {
            return true
        }
        return MediaHelp.requestFocus(mFocusRequest)
    }

    private fun abandonFocus() {
        MediaHelp.abandonFocus(mFocusRequest)
    }

    /**
     * 暂停播放
     */
    private fun pause(fromCB: Boolean = false, abandonFocus: Boolean = true) {
        try {
            pause = true
            if (abandonFocus) {
                needResumeOnAudioFocusGain = false
                abandonFocus()
            }
            upPlayProgressJob?.cancel()
            if (!fromCB) {
                playerView.onVideoPause()
            }
            upMediaSessionPlaybackState(MediaPlaybackState.PAUSED)
            upVideoPlayNotification()
        } catch (e: Exception) {
            e.printOnDebug()
        }
    }

    /**
     * 恢复播放
     */
    @SuppressLint("WakelockTimeout")
    private fun resume(fromCB: Boolean = false) {
        try {
            needResumeOnAudioFocusGain = false
            if (!requestFocus()) {
                pause(fromCB = false, abandonFocus = false)
                return
            }
            pause = false
            if (!fromCB) {
                playerView.onVideoResume()
            }
            upPlayProgress()
            upVideoPlayNotification()
        } catch (e: Exception) {
            e.printOnDebug()
            stop()
        }
    }

    /**
     * 每隔0.5秒发送播放进度
     */
    private fun upPlayProgress() {
        upPlayProgressJob?.cancel()
        upPlayProgressJob = lifecycleScope.launch {
            while (isActive) {
                upMediaSessionPlaybackState(MediaPlaybackState.PLAYING)
                pause = false
                delay(500)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun upMediaSessionPlaybackState(state: MediaPlaybackState) {
        val position = if (playerInitialized) playerView.getCurrentPositionWhenPlaying() else 0L
        val duration = if (playerInitialized) playerView.getDuration() else 0L
        remotePlayer.updatePlaybackState(
            state = state,
            positionMs = position,
            durationMs = duration,
        )
    }

    private fun createNotification(): NotificationCompat.Builder {
        val videoTitle = VideoPlay.videoTitle ?: getString(R.string.video)
        val nTitle = getString(R.string.audio_play_t) + ": $videoTitle"
        val nSubtitle = getString(R.string.audio_play_s)
        val builder = NotificationCompat.Builder(this@VideoPlayService, AppConst.channelIdReadAloud)
            .setSmallIcon(R.drawable.ic_volume_up)
            .setSubText(getString(R.string.video))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(nTitle)
            .setContentText(nSubtitle)
            .setContentIntent(
                activityPendingIntent<VideoPlayerActivity>("activity")
            )
        builder.setLargeIcon(cover)
        builder.addAction(
            R.drawable.ic_skip_previous,
            getString(R.string.previous),
            servicePendingIntent<VideoPlayService>(IntentAction.prev)
        )
        if (pause) {
            builder.addAction(
                R.drawable.ic_play_24dp,
                getString(R.string.resume),
                servicePendingIntent<VideoPlayService>(IntentAction.resume)
            )
        } else {
            builder.addAction(
                R.drawable.ic_pause_24dp,
                getString(R.string.pause),
                servicePendingIntent<VideoPlayService>(IntentAction.pause)
            )
        }
        builder.addAction(
            R.drawable.ic_skip_next,
            getString(R.string.next),
            servicePendingIntent<VideoPlayService>(IntentAction.next)
        )
        builder.addAction(
            R.drawable.ic_stop_black_24dp,
            getString(R.string.stop),
            servicePendingIntent<VideoPlayService>(IntentAction.stop)
        )
        applyMediaStyle(builder)
        builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        return builder
    }

    @OptIn(UnstableApi::class)
    private fun applyMediaStyle(builder: NotificationCompat.Builder) {
        builder.setStyle(
            MediaStyleNotificationHelper.MediaStyle(mediaSession)
                .setShowActionsInCompactView(0, 1, 2)
        )
    }

    @OptIn(UnstableApi::class)
    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun createFloatingWindow() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val screenWidth = resources.displayMetrics.widthPixels
        val videoWidth = playerView.currentVideoWidth
        val videoHeight = playerView.currentVideoHeight
        val windowWidth = if (videoHeight > videoWidth * 1.2) {
            screenWidth / 2 //竖屏时为屏幕的1/2
        } else {
            screenWidth * 3 / 4 //默认为屏幕3/4宽
        }
        val windowHeight = if (videoWidth > 0 && videoHeight > 0) (windowWidth * videoHeight / videoWidth) else (windowWidth * 9 / 16) // 默认16:9比例
        // 设置窗口参数
        params = WindowManager.LayoutParams(
            windowWidth,
            windowHeight,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            x = 30
            y = screenWidth / 10
        }
        floatingView.setOnTouchListener(FloatingTouchListener())
        windowManager.addView(floatingView, params)

    }

    inner class FloatingTouchListener : OnTouchListener {
        private var initialTouchX = 0f
        private var initialTouchY = 0f
        private var initialX = 0
        private var initialY = 0
        private var isClick = true

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isClick = true
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    cancelAnimator()
                }

                MotionEvent.ACTION_MOVE -> {
                    val deltaX = event.rawX - initialTouchX
                    val deltaY = event.rawY - initialTouchY
                    if (abs(deltaX) > 20 || abs(deltaY) > 20) {
                        isClick = false
                        params.x = (initialX + (event.rawX - initialTouchX)).toInt()
                        params.y = (initialY + (event.rawY - initialTouchY)).toInt()
                        updateViewPosition()
                        cancelAnimator()
                    }
                }

                MotionEvent.ACTION_UP -> {
                    if (isClick) {
                        playerView.showControlUi()
                    } else {
                        startEdgeAnimation()
                    }
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (!isClick) {
                        startEdgeAnimation()
                    }
                }
            }
            return false
        }
    }


    private fun setupPlayerView() {
        playerView.fullscreenB.setOnClickListener {
            toggleFullScreen()
        }
        playerView.backButton.setOnClickListener { stop() }
        if (playerView.isInPlayingState) {
            upMediaMetadata()
            upPlayProgress()
        }
        playerView.setVideoAllCallBack(object : GSYSampleCallBack() {
            override fun onPrepared(url: String?, vararg objects: Any?) {
                mediaNotificationReady = true
                if (!requestFocus()) {
                    pause(fromCB = false, abandonFocus = false)
                } else {
                    upPlayProgress()
                }
                upMediaMetadata()
                upVideoPlayNotification()
                //根据实际视频比例再次调整悬浮窗高度,来适配竖屏视频。如果是全屏切换过来的时候不会触发
                val videoWidth = playerView.currentVideoWidth
                val videoHeight = playerView.currentVideoHeight
                val screenWidth = resources.displayMetrics.widthPixels
                if (videoWidth > 0 && videoHeight > 0) {
                    val parentWidth = if (videoHeight > videoWidth * 1.2) {
                        VideoPlay.isPortraitVideo = true
                        screenWidth / 2 //竖屏时为屏幕的1/2
                    } else {
                        VideoPlay.isPortraitVideo = false
                        params.width
                    }
                    val aspectRatio = videoHeight.toFloat() / videoWidth.toFloat()
                    val height = (parentWidth * aspectRatio).toInt()
                    params.width = parentWidth
                    params.height = height
                    if (::windowManager.isInitialized && floatingView.parent != null) {
                        windowManager.updateViewLayout(floatingView, params)
                    }
                }
            }
            override fun onAutoComplete(url: String?, vararg objects: Any?) {
                if (!VideoPlay.upDurIndex(1, playerView)) {
                    stop()
                }
            }
            override fun onClickStartIcon(url: String?, vararg objects: Any?) {
                resume(true)
            }
            override fun onClickResume(url: String?, vararg objects: Any?) {
                resume(true)
            }
            override fun onClickStop(url: String?, vararg objects: Any?) {
                pause(true)
            }
        })
    }

    private fun stop() {
        stopSelf()
        pause = true
    }

    private fun toggleFullScreen() {
        VideoPlay.savePlayState(playerView)
        val fullscreenIntent = Intent(this, VideoPlayerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("isNew", false)
        }
        startActivity(fullscreenIntent)
        handingOffToActivity = true
        playerView.needDestroy = false
    }


    @OptIn(UnstableApi::class)
    private fun upMediaMetadata() {
        val duration = if (playerInitialized) playerView.getDuration() else 0L
        remotePlayer.updateMetadata(
            title = VideoPlay.videoTitle ?: "null",
            artist = VideoPlay.book?.name ?: "视频播放",
            album = VideoPlay.book?.author ?: "null",
            artwork = cover,
            durationMs = duration,
        )
    }

    override fun onDestroy() {
        VideoPlayService.pause = true
        VideoPlay.saveRead()
        runCatching { cancelAnimator() }
        runCatching { upNotificationJob?.cancel() }
        runCatching { upPlayProgressJob?.cancel() }
        runCatching {
            if (::windowManager.isInitialized && floatingView.parent != null) {
                windowManager.removeView(floatingView)
            }
        }
        runCatching {
            if (mFocusRequestDelegate.isInitialized()) {
                abandonFocus()
            }
        }
        runCatching {
            if (mediaSessionDelegate.isInitialized()) {
                upMediaSessionPlaybackState(MediaPlaybackState.STOPPED)
                mediaSession.release()
            }
        }
        runCatching {
            if (remotePlayerDelegate.isInitialized()) {
                remotePlayer.release()
            }
        }
        runCatching { broadcastReceiver?.let { unregisterReceiver(it) } }
        runCatching { application.unregisterActivityLifecycleCallbacks(activityLifecycleCallbacks) }
        runCatching {
            if (playerInitialized && !handingOffToActivity) {
                playerView.release()
            }
            if (!handingOffToActivity) {
                VideoPlay.stopLoading()
                VideoPlay.releaseAllVideos()
            }
        }
        runCatching { notificationManager.cancel(NotificationId.VideoPlayService) }
        super.onDestroy()
    }

}
