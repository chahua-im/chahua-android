package net.paigu.chahua.ui.common

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.paigu.chahua.data.LinkOpenModeOption
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 链接打开方式的 intent 构造测试：两种模式都不启动浏览器，只比较产出的 intent。
 *
 * Custom Tabs 的判据是 `android.support.customtabs.*` extras——普通 `ACTION_VIEW` 没有。
 */
@RunWith(AndroidJUnit4::class)
class LinkOpenerTest {

    private val httpsUri: Uri = Uri.parse("https://example.com/path")

    @Test
    fun customTabsModeBuildsACustomTabIntent() {
        val intent = LinkOpener.buildIntent(httpsUri, LinkOpenModeOption.CUSTOM_TABS)
        assertTrue(
            "expected custom tab extras, got ${intent.extras?.keySet()}",
            intent.extras?.keySet()?.any { it.startsWith("android.support.customtabs") } == true,
        )
        assertTrue(intent.data.toString().startsWith("https://example.com"))
    }

    @Test
    fun browserModeBuildsAPlainViewIntent() {
        val intent = LinkOpener.buildIntent(httpsUri, LinkOpenModeOption.BROWSER)
        assertFalse(
            "plain browser mode must not carry custom tab extras, got ${intent.extras?.keySet()}",
            intent.extras?.keySet()?.any { it.startsWith("android.support.customtabs") } == true,
        )
    }

    @Test
    fun nonWebUrlsNeverUseCustomTabs() {
        val mail = Uri.parse("mailto:someone@example.com")
        val intent = LinkOpener.buildIntent(mail, LinkOpenModeOption.CUSTOM_TABS)
        assertFalse(
            "mailto must fall back to ACTION_VIEW, got ${intent.extras?.keySet()}",
            intent.extras?.keySet()?.any { it.startsWith("android.support.customtabs") } == true,
        )
    }

    @Test
    fun targetPackageIsWired() {
        // 只是为了确保测试跑在目标应用进程里（target context 可用）。
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(context.packageName.isNotBlank())
    }
}
