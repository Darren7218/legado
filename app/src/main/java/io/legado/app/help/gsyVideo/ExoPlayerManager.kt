package io.legado.app.help.gsyVideo

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Message
import android.view.Surface
import android.view.SurfaceControl
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.PlaceholderSurface
import com.shuyu.gsyvideoplayer.cache.ICacheManager
import com.shuyu.gsyvideoplayer.model.GSYModel
import com.shuyu.gsyvideoplayer.model.VideoOptionModel
import com.shuyu.gsyvideoplayer.player.BasePlayerManager
import tv.danmaku.ijk.media.player.IMediaPlayer


/**
 * 播放器差异管理接口
 */
@UnstableApi
class ExoPlayerManager : BasePlayerManager() {
    companion object {
        private const val SURFACE_CONTROL_NAME = "surfacedemo"
    }
    private var surface: Surface? = null
    private var dummySurface: PlaceholderSurface? = null
    private var surfaceControl: SurfaceControl? = null
    private var videoSurface: Surface? = null
    private var mediaPlayer: Exo2MediaPlayer? = null
    override fun getMediaPlayer(): IMediaPlayer? {
        return mediaPlayer
    }

    override fun initVideoPlayer(
        context: Context,
        msg: Message,
        optionModelList: List<VideoOptionModel>?,
        cacheManager: ICacheManager
    ) {
        mediaPlayer?.let { prev ->
            runCatching { prev.release() }
        }
        videoSurface?.let { prev ->
            runCatching { prev.release() }
        }
        videoSurface = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            surfaceControl?.let { prev ->
                runCatching { prev.release() }
            }
            surfaceControl = null
        }
        val player = Exo2MediaPlayer(context)
        mediaPlayer = player
        player.setAudioStreamType(AudioManager.STREAM_MUSIC)
        if (dummySurface == null) {
            dummySurface = PlaceholderSurface.newInstance(context, false)
        }
        val model = msg.obj as? GSYModel ?: return
        try {
            if (model.url.isNullOrEmpty()) {
                // 处理URL为空的情况
                return
            }
            player.setLooping(model.isLooping)
            player.setPreview(!model.getMapHeadData().isNullOrEmpty())
            if (model.isCache()) {
                //通过管理器处理
                cacheManager.doCacheLogic(
                    context,
                    player,
                    model.getUrl(),
                    model.getMapHeadData(),
                    model.cachePath
                )
            } else {
                //通过自己的内部缓存机制
                player.setCache(model.isCache())
                player.setCacheDir(model.cachePath)
                player.setOverrideExtension(model.getOverrideExtension())
                player.setDataSource(
                    context,
                    model.getUrl().toUri(),
                    model.getMapHeadData()
                )
            }
            //很遗憾，EXO2的setSpeed只能在播放前生效
            if (model.getSpeed() != 1f && model.getSpeed() > 0) {
                player.setSpeed(model.getSpeed(), 1f)
            }
            // 仅在 API 29+ 使用 SurfaceControl
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val sc = SurfaceControl.Builder()
                    .setName(SURFACE_CONTROL_NAME)
                    .setBufferSize(0, 0)
                    .build()
                surfaceControl = sc
                videoSurface = Surface(sc)
                player.setSurface(videoSurface)
            } else {
                player.setSurface(dummySurface)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        initSuccess(model)
    }

    override fun showDisplay(msg: Message) {
        val player = mediaPlayer ?: return
        if (msg.obj == null) {
            player.setSurface(dummySurface)
        } else {
            val holder: Surface? = msg.obj as? Surface
            surface = holder
            player.setSurface(holder)
        }
    }

    override fun setSpeed(speed: Float, soundTouch: Boolean) {
        //很遗憾，EXO2的setSpeed只能在播放前生效
        //Debuger.printfError("很遗憾，目前EXO2的setSpeed只能在播放前设置生效");
        mediaPlayer?.let { player ->
            try {
                player.setSpeed(speed, 1f)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun setNeedMute(needMute: Boolean) {
        val volume = if (needMute) 0f else 1f
        mediaPlayer?.setVolume(volume, volume)
    }

    override fun setVolume(left: Float, right: Float) {
        mediaPlayer?.setVolume(left, right)
    }

    override fun releaseSurface() {
        if (surface != null) {
            //surface.release();
            surface = null
        }
    }

    /**
     * 测试异步释放
     */
    @SuppressLint("NewApi")
    override fun release() {
        mediaPlayer?.let { player ->
            player.setSurface(null)
            player.release()
            mediaPlayer = null
        }
        dummySurface?.let {
            it.release()
            dummySurface = null
        }
        surfaceControl?.let {
            it.release()
            surfaceControl = null
        }
        videoSurface?.let {
            it.release()
            videoSurface = null
        }
    }

    override fun getBufferedPercentage(): Int {
        return -1
    }

    /**
     * 上一集
     */
    fun previous() {
        mediaPlayer?.previous()
    }

    /**
     * 下一集
     */
    fun next() {
        mediaPlayer?.next()
    }

    override fun getNetSpeed(): Long {
        return 0
    }

    override fun setSpeedPlaying(speed: Float, soundTouch: Boolean) {
    }

    override fun start() {
        mediaPlayer?.start()
    }

    override fun stop() {
        mediaPlayer?.stop()
    }

    override fun pause() {
        mediaPlayer?.pause()
    }

    override fun getVideoWidth(): Int = mediaPlayer?.videoWidth ?: 0

    override fun getVideoHeight(): Int = mediaPlayer?.videoHeight ?: 0

    override fun isPlaying(): Boolean = mediaPlayer?.isPlaying() ?: false

    override fun seekTo(time: Long) {
        mediaPlayer?.seekTo(time)
    }

    override fun getCurrentPosition(): Long = mediaPlayer?.getCurrentPosition() ?: 0

    override fun getDuration(): Long = mediaPlayer?.getDuration() ?: 0

    override fun getVideoSarNum(): Int = mediaPlayer?.videoSarNum ?: 1

    override fun getVideoSarDen(): Int = mediaPlayer?.videoSarDen ?: 1

    override fun isSurfaceSupportLockCanvas(): Boolean {
        return false
    }


}
