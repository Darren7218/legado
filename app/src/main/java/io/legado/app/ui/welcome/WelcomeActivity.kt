package io.legado.app.ui.welcome

import android.content.Intent
import android.os.Bundle
import androidx.core.graphics.drawable.toDrawable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import io.legado.app.base.BaseActivity
import io.legado.app.constant.PreferKey
import io.legado.app.constant.Theme
import io.legado.app.data.appDb
import io.legado.app.databinding.ActivityWelcomeBinding
import io.legado.app.help.config.AppConfig
import io.legado.app.help.config.ThemeConfig
import io.legado.app.lib.theme.accentColor
import io.legado.app.lib.theme.backgroundColor
import io.legado.app.ui.book.read.ReadBookActivity
import io.legado.app.ui.main.MainActivity
import io.legado.app.utils.BitmapUtils
import io.legado.app.utils.fullScreen
import io.legado.app.utils.getPrefBoolean
import io.legado.app.utils.getPrefInt
import io.legado.app.utils.getPrefString
import io.legado.app.utils.setStatusBarColorAuto
import io.legado.app.utils.startActivity
import io.legado.app.utils.viewbindingdelegate.viewBinding
import io.legado.app.utils.visible
import io.legado.app.utils.windowSize
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

open class WelcomeActivity : BaseActivity<ActivityWelcomeBinding>() {

    override val binding by viewBinding(ActivityWelcomeBinding::inflate)
    private var startMainJob: Job? = null

    private val broughtToFront: Boolean
        get() = intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT != 0

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
    }

    private fun effectiveWelcomeShowTime(): Int {
        val defaultShowTime = if (getPrefBoolean(PreferKey.customWelcome)) 500 else 0
        return getPrefInt(PreferKey.welcomeShowTime, defaultShowTime)
    }

    override fun shouldShowWindowBackground(): Boolean =
        effectiveWelcomeShowTime() != 0 && !broughtToFront

    override fun shouldCreateContentView(): Boolean {
        if (broughtToFront || effectiveWelcomeShowTime() == 0) {
            if (!broughtToFront) startMainActivity() else finish()
            return false
        }
        return true
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        if (broughtToFront) {
            // 避免从桌面启动程序后，会重新实例化入口类的activity
            finish()
        } else {
            val welcomeShowTime = effectiveWelcomeShowTime()
            if (welcomeShowTime == 0) {
                startMainActivity()
            } else {
                startMainJob = lifecycleScope.launch {
                    delay(welcomeShowTime.toLong())
                    startMainActivity()
                }
            }
        }
        binding.ivBook.setColorFilter(accentColor)
        binding.vwTitleLine.setBackgroundColor(accentColor)
    }

    override fun setupSystemBar() {
        fullScreen()
        setStatusBarColorAuto(backgroundColor, true, fullScreen)
        upNavigationBarColor()
    }

    override fun finish() {
        startMainJob?.cancel()
        startMainJob = null
        super.finish()
    }

    override fun upBackgroundImage() {
        val isDarkTheme = ThemeConfig.getTheme() == Theme.Dark
        val showText = if (isDarkTheme) AppConfig.welcomeShowTextDark else AppConfig.welcomeShowText
        val showIcon = if (isDarkTheme) AppConfig.welcomeShowIconDark else AppConfig.welcomeShowIcon
        binding.tvLegado.visible(showText)
        binding.ivBook.visible(showIcon)
        binding.tvGzh.visible(showText)
        if (getPrefBoolean(PreferKey.customWelcome)) {
            val isDark = ThemeConfig.getTheme() == Theme.Dark
            val prefKey = if (isDark) PreferKey.welcomeImageDark else PreferKey.welcomeImage
            val path = getPrefString(prefKey)
            if (path != null) {
                val size = windowManager.windowSize
                lifecycleScope.launch {
                    val drawable = withContext(IO) {
                        kotlin.runCatching {
                            if (path.endsWith(".9.png")) {
                                BitmapUtils.decodeNinePatchDrawable(path)
                            } else {
                                BitmapUtils.decodeBitmap(path, size.widthPixels, size.heightPixels)
                                    ?.toDrawable(resources)
                            }
                        }.getOrNull()
                    }
                    if (!isFinishing && !isDestroyed && drawable != null) {
                        window.decorView.background = drawable
                    }
                }
                return
            }
        }
        super.upBackgroundImage()
    }

    private fun startMainActivity() {
        if (!getPrefBoolean(PreferKey.defaultToRead)) {
            startActivity<MainActivity>()
            finish()
            return
        }
        startMainJob = lifecycleScope.launch {
            val hasLastRead = withContext(IO) { appDb.bookDao.lastReadBook != null }
            if (isFinishing || isDestroyed) return@launch
            startActivity<MainActivity>()
            if (hasLastRead) {
                startActivity<ReadBookActivity>()
            }
            finish()
        }
    }

}

class Launcher1 : WelcomeActivity()
class Launcher2 : WelcomeActivity()
class Launcher3 : WelcomeActivity()
class Launcher4 : WelcomeActivity()
class Launcher5 : WelcomeActivity()
class Launcher6 : WelcomeActivity()
