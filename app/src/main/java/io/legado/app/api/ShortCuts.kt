package io.legado.app.api

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.legado.app.BuildConfig
import io.legado.app.R
import io.legado.app.receiver.SharedReceiverActivity
import io.legado.app.ui.book.read.ReadBookActivity
import io.legado.app.ui.main.MainActivity
import io.legado.app.utils.defaultSharedPreferences
import java.util.Locale

object ShortCuts {

    private inline fun <reified T> buildIntent(context: Context): Intent {
        val intent = Intent(context, T::class.java)
        intent.action = Intent.ACTION_VIEW
        return intent
    }

    private fun buildBookShelfShortCutInfo(context: Context): ShortcutInfoCompat {
        val bookShelfIntent = buildIntent<MainActivity>(context)
        return ShortcutInfoCompat.Builder(context, "bookshelf")
            .setShortLabel(context.getString(R.string.bookshelf))
            .setLongLabel(context.getString(R.string.bookshelf))
            .setIcon(IconCompat.createWithResource(context, R.drawable.icon_read_book))
            .setIntent(bookShelfIntent)
            .build()
    }

    private fun buildReadBookShortCutInfo(context: Context): ShortcutInfoCompat {
        val bookShelfIntent = buildIntent<MainActivity>(context)
        val readBookIntent = buildIntent<ReadBookActivity>(context)
        return ShortcutInfoCompat.Builder(context, "lastRead")
            .setShortLabel(context.getString(R.string.last_read))
            .setLongLabel(context.getString(R.string.last_read))
            .setIcon(IconCompat.createWithResource(context, R.drawable.icon_read_book))
            .setIntents(arrayOf(bookShelfIntent, readBookIntent))
            .build()
    }

    private fun buildReadAloudShortCutInfo(context: Context): ShortcutInfoCompat {
        val readAloudIntent = buildIntent<SharedReceiverActivity>(context)
        readAloudIntent.putExtra("action", "readAloud")
        return ShortcutInfoCompat.Builder(context, "readAloud")
            .setShortLabel(context.getString(R.string.read_aloud))
            .setLongLabel(context.getString(R.string.read_aloud))
            .setIcon(IconCompat.createWithResource(context, R.drawable.icon_read_book))
            .setIntent(readAloudIntent)
            .build()
    }

    private const val PREF_SHORTCUT_STAMP = "dynamicShortcutStamp"

    fun syncIfNeeded(context: Context) {
        val stamp = "${BuildConfig.VERSION_CODE}:${Locale.getDefault().toLanguageTag()}"
        val prefs = context.defaultSharedPreferences
        if (prefs.getString(PREF_SHORTCUT_STAMP, null) == stamp) {
            return
        }
        buildShortCuts(context)
        prefs.edit { putString(PREF_SHORTCUT_STAMP, stamp) }
    }

    fun buildShortCuts(context: Context) {
        ShortcutManagerCompat.setDynamicShortcuts(
            context, listOf(
                buildReadBookShortCutInfo(context),
                buildReadAloudShortCutInfo(context),
                buildBookShelfShortCutInfo(context)
            )
        )
    }

    fun reportShortcutUsed(context: Context, shortcutId: String) {
        ShortcutManagerCompat.reportShortcutUsed(context, shortcutId)
    }

}