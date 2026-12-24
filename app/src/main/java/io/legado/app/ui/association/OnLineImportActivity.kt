package io.legado.app.ui.association

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.viewModels
import androidx.core.net.toUri
import androidx.fragment.app.DialogFragment
import io.legado.app.R
import io.legado.app.base.VMBaseActivity
import io.legado.app.databinding.ActivityTranslucenceBinding
import io.legado.app.lib.dialogs.alert
import io.legado.app.ui.autoTask.ImportAutoTaskDialog
import io.legado.app.utils.showDialogFragment
import io.legado.app.utils.viewbindingdelegate.viewBinding
import java.net.InetAddress
import java.net.URI

/**
 * 网络一键导入
 * 格式: legado://import/{path}?src={url}
 */
class OnLineImportActivity :
    VMBaseActivity<ActivityTranslucenceBinding, OnLineImportViewModel>() {

    override val binding by viewBinding(ActivityTranslucenceBinding::inflate)
    override val viewModel by viewModels<OnLineImportViewModel>()

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        viewModel.successLive.observe(this) {
            if (supportFragmentManager.fragments.any { fragment -> fragment is DialogFragment }) {
                return@observe
            }
            when (it.first) {
                "bookSource" -> showDialogFragment(
                    ImportBookSourceDialog(it.second, true)
                )
                "rssSource" -> showDialogFragment(
                    ImportRssSourceDialog(it.second, true)
                )
                "replaceRule" -> showDialogFragment(
                    ImportReplaceRuleDialog(it.second, true)
                )
                "highlightRule" -> showImportHighlightRuleDialog(it.second, true)
                "httpTts" -> showDialogFragment(
                    ImportHttpTtsDialog(it.second, true)
                )
                "theme" -> showDialogFragment(
                    ImportThemeDialog(it.second, true)
                )
                "txtRule" -> showDialogFragment(
                    ImportTxtTocRuleDialog(it.second, true)
                )
                "dictRule" -> showDialogFragment(
                    ImportDictRuleDialog(it.second, true)
                )
                "autoTask" -> showDialogFragment(
                    ImportAutoTaskDialog(it.second, true)
                )
                "bookshelf" -> {
                    startActivity(Intent(this, FileAssociationActivity::class.java)
                        .setAction(Intent.ACTION_VIEW).setData(it.second.toUri()))
                    finish()
                }
                "readConfig" -> finallyDialog(getString(R.string.success), it.second)
            }
        }
        viewModel.readConfigLive.observe(this) {
            if (it != null) {
                confirmReadConfigImport()
            }
        }
        viewModel.errorLive.observe(this) {
            finallyDialog(getString(R.string.error), it)
        }
        if (viewModel.intentHandled) return
        viewModel.intentHandled = true
        intent.data?.let {
            if (!it.isHierarchical) {
                finish()
                return
            }
            val url = runCatching { it.getQueryParameter("src") }.getOrNull()
            if (url.isNullOrEmpty()) {
                finish()
                return
            }
            when (it.path) {
                "/bookSource" -> showDialogFragment(
                    ImportBookSourceDialog(url, true)
                )

                "/rssSource" -> showDialogFragment(
                    ImportRssSourceDialog(url, true)
                )

                "/replaceRule" -> showDialogFragment(
                    ImportReplaceRuleDialog(url, true)
                )
                "/textTocRule" -> showDialogFragment(
                    ImportTxtTocRuleDialog(url, true)
                )
                "/httpTTS" -> showDialogFragment(
                    ImportHttpTtsDialog(url, true)
                )
                "/dictRule" -> showDialogFragment(
                    ImportDictRuleDialog(url, true)
                )
                "/theme" -> showDialogFragment(
                    ImportThemeDialog(url, true)
                )
                "/autoTask" -> showDialogFragment(
                    ImportAutoTaskDialog(url, true)
                )
                "/auto" -> viewModel.determineType(url)
                "/readConfig" -> viewModel.getReadConfig(url)
                "/addToBookshelf" -> showDialogFragment(
                    AddToBookshelfDialog(url, true)
                )
                "/importonline" -> when (it.host) {
                    "booksource" -> showDialogFragment(
                        ImportBookSourceDialog(url, true)
                    )
                    "rsssource" -> showDialogFragment(
                        ImportRssSourceDialog(url, true)
                    )
                    "replace" -> showDialogFragment(
                        ImportReplaceRuleDialog(url, true)
                    )
                    else -> {
                        viewModel.determineType(url)
                    }
                }
                else -> viewModel.determineType(url)
            }
        } ?: finish()
    }

    private fun confirmReadConfigImport() {
        alert(
            titleResource = R.string.import_str,
            messageResource = R.string.confirm_read_config_import
        ) {
            yesButton {
                viewModel.importReadConfig()
            }
            noButton {
                viewModel.cancelReadConfigImport()
                finish()
            }
            onCancelled {
                viewModel.cancelReadConfigImport()
                finish()
            }
        }
    }

    private fun finallyDialog(title: String, msg: String) {
        alert(title, msg) {
            okButton()
            onDismiss {
                finish()
            }
        }
    }

}

internal fun isSafeOnlineImportUrl(rawUrl: String): Boolean {
    val cleanUrl = rawUrl.trim().substringBeforeLast("#requestWithoutUA")
    val uri = runCatching { URI(cleanUrl) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") return false
    val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase()
        ?.takeIf { it.isNotEmpty() } ?: return false
    if (host == "localhost" || host.endsWith(".localhost") || host == "0.0.0.0") {
        return false
    }
    if (host.startsWith("127.") || host.startsWith("169.254.") ||
        host == "::1" || host.startsWith("fe80:")
    ) {
        return false
    }
    val isIpLiteral = host.all { it.isDigit() || it == '.' } || host.contains(':')
    if (isIpLiteral) {
        val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        if (addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) {
            return false
        }
    }
    return true
}
