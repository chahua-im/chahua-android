package net.paigu.chahua.ui.splash

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLocale
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.SessionManager
import net.paigu.chahua.ui.auth.AuthActivity
import net.paigu.chahua.ui.chat.ChatActivity
import net.paigu.chahua.ui.chat.ForwardedRecordsActivity
import net.paigu.chahua.ui.invite.InviteRedeemActivity
import net.paigu.chahua.ui.main.MainActivity
import net.paigu.chahua.ui.main.SettingsPage
import net.paigu.chahua.ui.share.DeepLinkTarget
import net.paigu.chahua.ui.share.DeepLinks
import net.paigu.chahua.ui.theme.ChahuaTheme
import net.paigu.chahua.ui.theme.GreenDark
import net.paigu.chahua.ui.theme.GreenLight
import net.paigu.chahua.ui.theme.Typography
import net.paigu.chahua.ui.theme.setUpEdgeToEdge
import kotlinx.coroutines.launch

/**
 * 进程级启动状态：开屏动画播放过一次后，只要进程还活着（例如用户按返回键退出、
 * 但应用仍驻留后台），再次启动就直接进目标页，不再重播开屏。
 */
private object StartupState {
    @Volatile
    var splashPlayed: Boolean = false
}

/** 启动页：播放入场动画后，按会话状态与站内深链进入聊天页 / 邀请页 / 主界面 / 登录页。 */
class SplashActivity : ComponentActivity() {

    /**
     * 待处理的站内链接（App Links / 永久链接）。
     *
     * 登录态要异步读取，所以先把 intent 里的 uri 存下来，等 [navigateToNext] 拿到会话状态
     * 再决定去向。未登录时**不**排队这份链接：本页会直接切到登录页并 finish，排队也跨不过
     * Activity 生命周期；用户登录后重新点一次链接即可（成本最低且不会崩）。
     */
    private var pendingLink: String? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, AppGraph.settings.snapshot().language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingLink = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data?.toString()
        // 进程仍存活（例如按返回键退出后又从桌面点进来）时跳过开屏，直接进目标页，
        // 少一层画面切换，启动更连贯。
        if (StartupState.splashPlayed) {
            lifecycleScope.launch { navigateToNext() }
            return
        }
        setUpEdgeToEdge()
        setContent {
            ChahuaTheme {
                SplashScreen(onFinished = ::navigateToNext)
            }
        }
    }

    /**
     * 冷启动之后又来一条链接：系统会把 intent 投递给仍在栈里的 SplashActivity
     * （`am start` 会提示 "intent has been delivered to currently running top-most instance"），
     * 不实现这个方法时点击链接会毫无反应——App 已经在聊天页 / 转发记录页时尤其明显。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val link = intent.takeIf { it.action == Intent.ACTION_VIEW }?.data?.toString() ?: return
        pendingLink = link
        lifecycleScope.launch { navigateToNext() }
    }

    private suspend fun navigateToNext() {
        StartupState.splashPlayed = true
        // 链接只消费一次：登录链接成功后会改写登录态，旋转 / 重建时不能重复执行。
        val link = pendingLink
        pendingLink = null
        val deepLink = DeepLinks.parseAppLink(link)

        // 登录链接优先级最高：没登录时它能直接把人送进主界面。
        if (deepLink is DeepLinkTarget.Login && signInWithLoginLink(deepLink.token)) {
            startWithoutTransition(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
                ),
            )
            finish()
            return
        }

        val hasSession = AppGraph.session.current().hasSession
        if (hasSession) {
            when (deepLink) {
                is DeepLinkTarget.Chat -> {
                    openChat(deepLink)
                    return
                }

                is DeepLinkTarget.Invite -> {
                    openInvite(deepLink.code)
                    return
                }

                is DeepLinkTarget.Pins -> {
                    openPins(deepLink)
                    return
                }

                is DeepLinkTarget.Forwarded -> {
                    openForwarded(deepLink)
                    return
                }

                is DeepLinkTarget.SavedForwarded -> {
                    openSavedForwarded(deepLink)
                    return
                }

                is DeepLinkTarget.SavedMessages -> {
                    openSavedMessages()
                    return
                }

                else -> Unit
            }
        }
        val target = if (hasSession) MainActivity::class.java else AuthActivity::class.java
        startWithoutTransition(
            Intent(this, target).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
            ),
        )
        finish()
    }

    /**
     * 用登录链接里的令牌登录。
     *
     * 先拿令牌请求一次 `/users/me` 做服务端校验，**通过之后**才写入会话：
     * 过期 / 伪造 / 已吊销的链接既不会把现有账号踢下线，也不会留下半登录状态。
     *
     * 登录成功后 [SessionManager.setMe] 会把这份凭证登记进多账号列表，
     * 用户之后还能在设置里切回原来的账号。
     */
    private suspend fun signInWithLoginLink(token: String): Boolean = try {
        val previous = AppGraph.session.current()
        val me = AppGraph.apiClient.meWithToken(token)
        AppGraph.session.saveJwt(token)
        AppGraph.session.setMe(me)
        // 进程里本来就登录着另一个账号：旧账号的同步游标 / 会话监听 / 内存 store 与长连接
        // 都要作废，收尾和设置页「切换账号」保持一致。冷启动时没有旧登录态，跳过。
        if (previous.hasSession && previous.me?.uid != me.uid) {
            AppGraph.messageSync.reset(clearPersisted = true)
            AppGraph.conversationWatches.reset()
            AppGraph.store.clear()
            AppGraph.engine.reconnectNow()
            runCatching { AppGraph.startMessaging(this) }
        }
        Toast.makeText(
            this,
            getString(R.string.login_link_success, me.username),
            Toast.LENGTH_SHORT,
        ).show()
        true
    } catch (e: Exception) {
        AppLog.w(
            "Splash",
            "login link rejected: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
        )
        Toast.makeText(this, R.string.login_link_failed, Toast.LENGTH_LONG).show()
        false
    }

    /** 打开深链指向的会话：带话题路径时进话题，带消息定位时进入后高亮该消息。 */
    private suspend fun openChat(target: DeepLinkTarget.Chat) {
        val chatId = target.chatId
        val messageId = target.messageId
        // 会话标题此时未知，沿用旧行为用 chatId 兜底，进入聊天页后由页面自己补全。
        val title = chatId
        // 链接没写话题根、但消息本身在话题里时，反查一次拿到话题根，直接落到话题页。
        val threadId = target.threadRootId
            ?: messageId?.let { id ->
                runCatching { AppGraph.api.message(chatId, id) }.getOrNull()?.replyRootId
            }
        val intent = if (threadId != null) {
            ChatActivity.createThreadIntent(
                context = this,
                chatId = chatId,
                title = title,
                threadRootId = threadId,
                replyCount = 0L,
                messageId = messageId,
            )
        } else {
            ChatActivity.createIntent(
                context = this,
                chatId = chatId,
                title = title,
                messageId = messageId,
            )
        }
        startWithoutTransition(
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    /** 打开会话 / 话题，并立刻展开置顶消息列表（`/chats/chat/{id}[/thread/{root}]/pins`）。 */
    private fun openPins(target: DeepLinkTarget.Pins) {
        val chatId = target.chatId
        val threadRootId = target.threadRootId
        // 标题此时未知，用 chatId 兜底，进页面后再由页面补全（与会话深链一致）。
        val intent = if (threadRootId != null) {
            ChatActivity.createThreadIntent(
                context = this,
                chatId = chatId,
                title = chatId,
                threadRootId = threadRootId,
                replyCount = 0L,
                openPins = true,
            )
        } else {
            ChatActivity.createIntent(
                context = this,
                chatId = chatId,
                title = chatId,
                openPins = true,
            )
        }
        startWithoutTransition(
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    /** 打开某条会话消息展开后的转发记录。 */
    private fun openForwarded(target: DeepLinkTarget.Forwarded) {
        startWithoutTransition(
            ForwardedRecordsActivity.createIntent(
                context = this,
                chatId = target.chatId,
                messageId = target.messageId,
                bundleId = target.bundleId,
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    /** 打开某条收藏消息展开后的转发记录（来源不是会话）。 */
    private fun openSavedForwarded(target: DeepLinkTarget.SavedForwarded) {
        startWithoutTransition(
            ForwardedRecordsActivity.createSavedIntent(
                context = this,
                savedMessageId = target.savedMessageId,
                bundleId = target.bundleId,
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    /** 打开主界面里的收藏消息页：设置 tab + 指定初始页。 */
    private fun openSavedMessages() {
        startWithoutTransition(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SETTINGS_PAGE, SettingsPage.SAVED_MESSAGES.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    /** 打开邀请兑换页并预填邀请码（兑换动作仍要用户确认）。 */
    private fun openInvite(code: String) {
        startWithoutTransition(
            InviteRedeemActivity.createIntent(this, code)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    /** 启动目标页并关掉系统默认的页面切换动效：直接切过去，不要滑入/缩放。 */
    private fun startWithoutTransition(intent: Intent) {
        startActivity(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}

@Composable
private fun SplashScreen(onFinished: suspend () -> Unit) {
    val iconScale = remember { Animatable(0.4f) }
    val iconAlpha = remember { Animatable(0.35f) }
    val haloScale = remember { Animatable(0.5f) }
    val haloAlpha = remember { Animatable(0.35f) }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch {
                iconAlpha.animateTo(1f, tween(durationMillis = 260))
            }
            launch {
                iconScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                )
            }
            launch {
                haloAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 850, easing = LinearOutSlowInEasing),
                )
            }
            launch {
                haloScale.animateTo(
                    targetValue = 1.7f,
                    animationSpec = tween(durationMillis = 850, easing = LinearOutSlowInEasing),
                )
            }
        }
        onFinished()
    }

    SplashScreenContent(
        iconScale = iconScale.value,
        iconAlpha = iconAlpha.value,
        haloScale = haloScale.value,
        haloAlpha = haloAlpha.value,
    )
}

@Composable
private fun SplashScreenContent(
    iconScale: Float = 1f,
    iconAlpha: Float = 1f,
    haloScale: Float = 1f,
    haloAlpha: Float = 0f,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }
                    .background(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = CircleShape,
                    ),
            )
            Icon(
                painter = painterResource(R.mipmap.ic_launcher_monochrome),
                contentDescription = null,
                modifier = Modifier
                    .size(96.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                        alpha = iconAlpha
                    },
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**@Preview(
    name = "Splash 浅色",
    group = "Splash",
    showBackground = true,
    widthDp = 360,
    heightDp = 720,
)
@Composable
private fun SplashScreenPreviewLight() {
    SplashPreviewTheme(darkTheme = false) {
        SplashScreenContent()
    }
}

@Preview(
    name = "Splash 深色",
    group = "Splash",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    widthDp = 360,
    heightDp = 720,
)
@Composable
private fun SplashScreenPreviewDark() {
    SplashPreviewTheme(darkTheme = true) {
        SplashScreenContent()
    }
}

@Preview(
    name = "Splash 动画（交互预览）",
    group = "Splash",
    showBackground = true,
    widthDp = 360,
    heightDp = 720,
)
@Composable
private fun SplashScreenPreviewAnimated() {
    SplashPreviewTheme(darkTheme = false) {
        SplashScreen(onFinished = {})
    }
}

@Composable
private fun SplashPreviewTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) GreenDark else GreenLight,
        typography = Typography,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            content()
        }
    }
}*/
