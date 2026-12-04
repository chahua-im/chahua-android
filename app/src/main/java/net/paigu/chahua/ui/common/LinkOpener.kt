package net.paigu.chahua.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppSettings
import net.paigu.chahua.data.LinkOpenModeOption

/**
 * 统一的「打开外部链接」入口。
 *
 * - [LinkOpenModeOption.BROWSER]：保持原来的 `ACTION_VIEW`（系统默认浏览器 / 系统选择器）；
 * - [LinkOpenModeOption.CUSTOM_TABS]：优先 Chrome Custom Tabs，设备上没有任何支持它的
 *   浏览器时退回普通跳转，不会因为设置项把链接点坏。
 *
 * `mailto:` / `tel:` 这类非 http(s) 链接一律交给系统，不进 Custom Tabs。
 */
object LinkOpener {

    fun open(context: Context, url: String, settings: AppSettings = AppGraph.settings.snapshot()) {
        val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            startView(context, uri)
            return
        }
        when (LinkOpenModeOption.from(settings.linkOpenMode)) {
            LinkOpenModeOption.CUSTOM_TABS -> openCustomTab(context, uri)
            LinkOpenModeOption.BROWSER -> startView(context, uri)
        }
    }

    private fun openCustomTab(context: Context, uri: Uri) {
        val launched = runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(context, uri)
            true
        }.getOrDefault(false)
        if (!launched) startView(context, uri)
    }

    private fun startView(context: Context, uri: Uri) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            if (it !is ActivityNotFoundException) throw it
        }
    }
}
