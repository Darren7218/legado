package io.legado.app.help.storage

import android.content.Context
import io.legado.app.R
import io.legado.app.constant.PreferKey
import io.legado.app.utils.FileUtils
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import splitties.init.appCtx

/**
 * 备份配置
 */
@Suppress("ConstPropertyName")
object BackupConfig {

    private val ignoreConfigPath: String by lazy {
        FileUtils.getPath(appCtx.filesDir, "restoreIgnore.json")
    }
    val ignoreConfig: HashMap<String, Boolean> by lazy {
        val file = FileUtils.createFileIfNotExist(ignoreConfigPath)
        val json = file.readText()
        GSON.fromJsonObject<HashMap<String, Boolean>>(json).getOrNull() ?: hashMapOf()
    }

    private const val readConfigKey = "readConfig"
    private const val themeConfigKey = "themeConfig"
    private const val coverConfigKey = "coverConfig"
    private const val localBookKey = "localBook"
    private const val cookieIgnoreKey = "ignoreCookies"
    private const val runtimeSourceCacheIgnoreKey = "ignoreSourceVariables"

    internal const val bookshelfContentKey = "backupBookshelf"
    internal const val annotationContentKey = "backupAnnotations"
    internal const val sourceContentKey = "backupSources"
    internal const val ruleContentKey = "backupRules"
    internal const val historyContentKey = "backupHistory"
    internal const val readRecordCoverContentKey = "backupReadRecordCovers"
    internal const val settingContentKey = "backupSettings"
    internal const val persistedCoverContentKey = "backupPersistedCovers"
    internal const val otherCoverContentKey = "backupOtherCovers"
    internal const val backgroundContentKey = "backupBackgrounds"
    internal const val cookieContentKey = "backupCookies"
    internal const val cookieFileName = "cookies.json"
    internal const val runtimeSourceCacheContentKey = "backupSourceVariables"
    internal const val runtimeSourceCacheFileName = "runtimeSourceCache.json"

    val contentKeys = arrayOf(
        bookshelfContentKey,
        annotationContentKey,
        sourceContentKey,
        ruleContentKey,
        historyContentKey,
        readRecordCoverContentKey,
        settingContentKey,
        persistedCoverContentKey,
        otherCoverContentKey,
        backgroundContentKey,
        cookieContentKey,
        runtimeSourceCacheContentKey,
    )

    val contentTitleResIds = intArrayOf(
        R.string.backup_content_bookshelf,
        R.string.backup_content_annotations,
        R.string.backup_content_sources,
        R.string.backup_content_rules,
        R.string.backup_content_history,
        R.string.backup_content_read_record_covers,
        R.string.backup_content_settings,
        R.string.backup_content_persisted_covers,
        R.string.backup_content_other_covers,
        R.string.backup_content_backgrounds,
        R.string.backup_content_cookies,
        R.string.backup_content_source_variables,
    )

    fun contentTitles(context: Context): Array<String> =
        Array(contentTitleResIds.size) { context.getString(contentTitleResIds[it]) }

    //配置忽略key
    val ignoreKeys = arrayOf(
        readConfigKey,
        PreferKey.themeMode,
        themeConfigKey,
        coverConfigKey,
        PreferKey.bookshelfLayout,
        PreferKey.showRss,
        PreferKey.threadCount,
        localBookKey,
        cookieIgnoreKey,
        runtimeSourceCacheIgnoreKey,
    )

    //配置忽略标题
    val ignoreTitleResIds = intArrayOf(
        R.string.read_config,
        R.string.theme_mode,
        R.string.theme_config,
        R.string.cover_config,
        R.string.bookshelf_layout,
        R.string.show_rss,
        R.string.thread_count,
        R.string.local_book,
        R.string.backup_content_cookies,
        R.string.backup_content_source_variables,
    )

    fun ignoreTitles(context: Context): Array<String> =
        Array(ignoreTitleResIds.size) { context.getString(ignoreTitleResIds[it]) }

    //自动忽略keys
    private val ignorePrefKeys = arrayOf(
        PreferKey.defaultCover,
        PreferKey.defaultCoverDark,
        PreferKey.backupPath,
        PreferKey.defaultBookTreeUri,
        PreferKey.webDavDeviceName,
        PreferKey.webDavBookAutoRestore,
        PreferKey.jsSourceApiToken,
        PreferKey.jsSourceApiTokenRequired,
        PreferKey.mcpService,
        PreferKey.webService,
        PreferKey.launcherIcon,
        PreferKey.bitmapCacheSize,
        PreferKey.webServiceWakeLock,
        PreferKey.readAloudWakeLock,
        PreferKey.audioPlayWakeLock
    )

    //阅读配置
    private val readPrefKeys = arrayOf(
        PreferKey.readStyleSelect,
        PreferKey.comicStyleSelect,
        PreferKey.mangaRightToLeft,
        PreferKey.showBookMemo,
        PreferKey.shareLayout,
        PreferKey.hideStatusBar,
        PreferKey.hideNavigationBar,
        PreferKey.autoReadSpeed,
        PreferKey.autoReadTimedPageTurn,
        PreferKey.autoReadStopAtChapterEnd,
        PreferKey.mangaAutoScrollSpeed,
        PreferKey.readerMenuConfig,
        PreferKey.showReadTitleChapterNameOnly,
        PreferKey.readPaddingLargeControls,
        PreferKey.clickActionTL,
        PreferKey.clickActionTC,
        PreferKey.clickActionTR,
        PreferKey.clickActionML,
        PreferKey.clickActionMC,
        PreferKey.clickActionMR,
        PreferKey.clickActionBL,
        PreferKey.clickActionBC,
        PreferKey.clickActionBR
    )

    private val themePrefKeys = arrayOf(
        PreferKey.cPrimary,
        PreferKey.cAccent,
        PreferKey.cBackground,
        PreferKey.cBBackground,
        PreferKey.bgImage,
        PreferKey.bgImageBlurring,
        PreferKey.tNavBar,
        PreferKey.cNPrimary,
        PreferKey.cNAccent,
        PreferKey.cNBackground,
        PreferKey.cNBBackground,
        PreferKey.bgImageN,
        PreferKey.bgImageNBlurring,
        PreferKey.tNavBarN
    )

    private val coverPrefKeys = arrayOf(
        PreferKey.readRecordCover,
        PreferKey.readRecordCoverDark,
        PreferKey.useDefaultCover,
        PreferKey.loadCoverOnlyWifi,
        PreferKey.coverShowName,
        PreferKey.coverShowAuthor,
        PreferKey.coverShowNameN,
        PreferKey.coverShowAuthorN,
        PreferKey.coverHorizontal,
        PreferKey.coverTitleAdaptive,
        PreferKey.coverKeepPunctuation,
        PreferKey.coverFont,
        PreferKey.coverCustomFontSize,
        PreferKey.coverTitleLargeSize,
        PreferKey.coverTitleSmallSize,
        PreferKey.coverAuthorLargeSize,
        PreferKey.coverAuthorSmallSize
    )

    fun keyIsNotIgnore(key: String): Boolean = keyIsNotIgnore(key, ignoreConfig)

    internal fun keyIsNotIgnore(key: String, config: Map<String, Boolean>): Boolean {
        return when {
            ignorePrefKeys.contains(key) -> false
            config[readConfigKey] == true && readPrefKeys.contains(key) -> false
            config[themeConfigKey] == true && themePrefKeys.contains(key) -> false
            config[coverConfigKey] == true && coverPrefKeys.contains(key) -> false
            PreferKey.themeMode == key && config[PreferKey.themeMode] == true -> false
            PreferKey.bookshelfLayout == key && config[PreferKey.bookshelfLayout] == true -> false
            PreferKey.showRss == key && config[PreferKey.showRss] == true -> false
            PreferKey.threadCount == key && config[PreferKey.threadCount] == true -> false
            else -> true
        }
    }

    val ignoreReadConfig: Boolean
        get() = ignoreConfig[readConfigKey] == true
    private val ignoreThemeMode: Boolean
        get() = ignoreConfig[PreferKey.themeMode] == true
    private val ignoreThemeConfig: Boolean
        get() = ignoreConfig[themeConfigKey] == true
    private val ignoreCoverConfig: Boolean
        get() = ignoreConfig[coverConfigKey] == true
    private val ignoreBookshelfLayout: Boolean
        get() = ignoreConfig[PreferKey.bookshelfLayout] == true
    private val ignoreShowRss: Boolean
        get() = ignoreConfig[PreferKey.showRss] == true
    private val ignoreThreadCount: Boolean
        get() = ignoreConfig[PreferKey.threadCount] == true
    val ignoreLocalBook: Boolean
        get() = ignoreConfig[localBookKey] == true
    val ignoreCookies: Boolean
        get() = ignoreConfig[cookieIgnoreKey] == true

    val ignoreSourceVariables: Boolean
        get() = ignoreConfig[runtimeSourceCacheIgnoreKey] == true

    internal fun contentIsEnabled(key: String): Boolean = contentIsEnabled(key, ignoreConfig)

    internal fun contentIsEnabled(key: String, config: Map<String, Boolean>): Boolean {
        if (key == cookieContentKey) {
            return config[key] == false
        }
        if (key == runtimeSourceCacheContentKey) {
            return config[key] == false
        }
        if (key == readRecordCoverContentKey) {
            return config[key] == false
        }
        return config[key] != true
    }

    fun saveIgnoreConfig() {
        val json = GSON.toJson(ignoreConfig)
        FileUtils.createFileIfNotExist(ignoreConfigPath).writeText(json)
    }

}
