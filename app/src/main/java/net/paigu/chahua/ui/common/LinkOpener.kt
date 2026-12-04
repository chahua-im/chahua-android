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
        val mode = if (isWebUrl(uri)) {
            LinkOpenModeOption.from(settings.linkOpenMode)
        } else {
            LinkOpenModeOption.BROWSER
        }
        val launched = runCatching {
            context.startActivity(
                buildIntent(uri, mode).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }.getOrDefault(false)
        // Custom Tabs 需要浏览器实现 CustomTabsService；没有的话退回普通 ACTION_VIEW。
        if (!launched && mode == LinkOpenModeOption.CUSTOM_TABS) {
            runCatching {
                context.startActivity(
                    buildIntent(uri, LinkOpenModeOption.BROWSER)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure { if (it !is ActivityNotFoundException) throw it }
        }
    }

    /**
     * 只构造 intent，不启动；调用方与测试都用它判断两种模式的差别。
     *
     * Custom Tabs 的 `intent` 里带的是 `android.support.customtabs.*` extras，
     * 普通模式只有 `ACTION_VIEW`。
     */
    fun buildIntent(uri: Uri, mode: LinkOpenModeOption): Intent = when {
        mode == LinkOpenModeOption.CUSTOM_TABS && isWebUrl(uri) ->
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .intent
                .apply { data = uri }

        else -> Intent(Intent.ACTION_VIEW, uri)
    }

    private fun isWebUrl(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        return scheme == "http" || scheme == "https"
    }
}
