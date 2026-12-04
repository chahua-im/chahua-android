package net.paigu.chahua.ui.splash

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import net.paigu.chahua.ui.auth.AuthActivity
import net.paigu.chahua.ui.chat.ChatActivity
import net.paigu.chahua.ui.invite.InviteRedeemActivity
import net.paigu.chahua.ui.main.MainActivity
import net.paigu.chahua.ui.share.DeepLinkTarget
import net.paigu.chahua.ui.share.DeepLinks
import net.paigu.chahua.ui.theme.ChahuaTheme
import net.paigu.chahua.ui.theme.GreenDark
import net.paigu.chahua.ui.theme.GreenLight
import net.paigu.chahua.ui.theme.Typography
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
        enableEdgeToEdge()
        setContent {
            ChahuaTheme {
                SplashScreen(onFinished = ::navigateToNext)
            }
        }
    }

    private suspend fun navigateToNext() {
        StartupState.splashPlayed = true
        val hasSession = AppGraph.session.current().hasSession
        if (hasSession) {
            when (val target = DeepLinks.parseAppLink(pendingLink)) {
                is DeepLinkTarget.Chat -> {
                    openChat(target)
                    return
                }

                is DeepLinkTarget.Invite -> {
                    openInvite(target.code)
                    return
                }

                null -> Unit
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
