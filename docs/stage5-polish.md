# 阶段 5：待发队列 / 媒体 / 草稿 / 账号 / 深链与分享

## 1. 待发队列（持久化、串行、退避重试、上传进度）

实现：`data/outbox/OutboxModels.kt`、`data/outbox/OutboxStore.kt`、
`data/outbox/MessageOutbox.kt`、`data/ApiClient.kt`（`uploadStreamWithProgress`）、
`ui/chat/ChatViewModel.kt`、`ui/chat/components/ChatBubbles.kt`。

与 PWA `MessageOutbox` 对齐的语义：

- **同会话同话题串行**：同一 `chatId|threadId` 同时只有一条在发送，保证上屏顺序；
- **失败退避重试**：1s 起每次翻倍、封顶 30s；只有网络 IO / 408 / 429 / 5xx 自动重试，
  4xx 语义错误（发言受限、内容非法、关系变化）停在那里等用户处理；
- **幂等键不变**：一条记录从入队到成功，`clientGeneratedId` 固定，重试由服务端去重；
- **附件先传后发**：上传成功就记进 `uploadedIds`，重试不再重复上传；
- 断线重连清空退避时间立即重试；会话被服务端撤销时连磁盘队列一起清掉。

比 PWA 更强的两点（Android 侧新增）：

- 队列按「服务器 host + 账号 uid」落盘（`OutboxStore`，临时文件 + rename），
  进程重启后恢复；重新上传是安全的（幂等键不变，附件会重新传）；
- 每条记录带上传进度，气泡上直接画确定进度环，失败显示原因 + 重试 / 撤回。

发送路径统一入队：文字、多图、文件、贴纸都构造 `OutboxEntry` 后交给队列；
「文件 + 文字」按服务端规则拆成两条记录（先文字、后 `file` 消息）。

## 2. 图片压缩与附件

实现：`data/ImageCompressor.kt`、`ui/chat/components/MediaAlbumGrid.kt`、
`ui/chat/ChatActivity.kt`。

- 压缩规则与 PWA `media-processing/compression.ts` 同量级：
  短边 ≤ 1400、总像素 ≤ 800 万、长边 ≤ 16000 三约束取最小缩放；WEBP q60；
  动图（GIF / 动画 WebP）完全不压；压缩收益不足 25% 时保留原图；按 EXIF 方向摆正；
- 选图后立刻压缩（设置里「发送前压缩图片」可关闭），发送时只上传压缩结果；
- 相册方格：2～4 张两列、5 张以上三列，最多 9 格，超出叠「+N」；视频格用首帧当封面；
- 低版本系统（< Android 13）没有系统 Photo Picker，退化到 `ACTION_GET_CONTENT` 多选；
  高版本仍走系统自带选择器。

## 3. 草稿

实现：`data/SettingsManager.kt`（`ChatDraftState`）、`ui/chat/ChatViewModel.kt`、
`ui/chat/ChatActivity.kt`。

- 存储键带上「服务器 host + uid」，同设备切换账号不再串草稿；
- 值改为 JSON：`text` / `replyToId` / `savedAt`；旧版本裸文本仍按正文读取，不迁移；
- 进入会话时若回复目标的消息还在时间线里，自动恢复引用条，否则静默放弃；
- 返回键在有未发送附件或正在编辑时先确认再丢弃，纯文字草稿照常保留（与 PWA 一致）。

## 4. 账号切换

实现：`data/SessionManager.kt`、`ui/main/SettingsViewModel.kt`、
`ui/main/SettingsAccountScreens.kt`、`ui/main/SettingsFragment.kt`。

- `accounts` 按 `host#uid` 索引保存完整登录态（服务器、auth key、MeResponse）；
- `setMe` 时自动登记/更新账号，旧版单账号数据首次登录自然迁移；
- 切换账号只重置同步游标、会话监听、内存 store 并重连，**保留**该账号的消息磁盘缓存；
- 退出当前账号后若本机还有账号，自动切到最近添加的那个并补一次推送注册；
- 设置主页账号卡片点开切换弹窗：头像、昵称、UID、服务器 host，支持添加账号与退出单个账号。

## 5. App Links 与深链

实现：`ui/share/DeepLinks.kt`、`ui/splash/SplashActivity.kt`、`AndroidManifest.xml`。

- 目标域 `chahua.app`（`autoVerify`）：`/m/`、`/chats/chat/`、`/chats/saved`、`/chats/join/`；
- 解析规则：永久链接 16 字节大端 `chatId ‖ messageId`；会话路由同时兼容
  `/chats/chat/{id}[/thread/{root}]` 与旧式 `/chats/{id}`；定位参数接受 `?message=` 与 `#msg=`；
- 会话内二级页面也都能直达：`/chats/chat/{id}/pins`、`/chats/chat/{id}/thread/{root}/pins`
  （进会话并展开置顶）、`/chats/saved`（设置 tab 的收藏页）、
  `/chats/chat/{id}/message/{mid}/forwarded[/{bundleId}]` 与
  `/chats/saved/{savedId}/forwarded[/{bundleId}]`（转发记录，来源分别是会话与收藏）；
- `SplashActivity` 实现 `onNewIntent`：进程已经在聊天页 / 转发记录页时再点链接，
  系统会把 intent 投递给栈里的 Splash，不实现就毫无反应；
- App Links 的过滤器挂在 `activity-alias`（`.ui.splash.DeepLinkEntry`）上：Android 只能按组件
  禁用 intent-filter，拆出别名组件后设置里的「允许浏览器打开茶话链接」开关才能只关链接、
  不影响启动器；关闭后浏览器点链接直接打开网页，不再提示「用应用打开」；
- 应用内点链接的打开方式可选：系统浏览器（原行为）或 Chrome Custom Tabs；没有支持
  Custom Tabs 的浏览器时自动退回普通跳转；
- 解析全部基于 `java.net.URI`（保留 `android.net.Uri` 重载），因此规则有单元测试覆盖；
- 永久链接与邀请链接统一用页面域生成，不再拼 API 基址；
- 站点侧需要部署的 `assetlinks.json` 模板与校验步骤见 `tools/well-known/README.md`。

### 5.1 登录链接（Web → App 传递登录态）

Web 端登录落地页把会话令牌拼在链接里，App 直接接管登录：

- 入口两种：App Links `https://chahua.app/landing?token=<JWT>`（域名验证通过时无弹窗），
  以及兜底 scheme `chahua://landing?token=<JWT>`（未验证、或从别的 App / 聊天窗口点开时用）；
- 令牌必须形如 JWT（`header.payload.signature`），否则按普通链接处理，不做登录；
- **令牌只搬运不信任**：先用它请求一次 `/users/me`（`ApiClient.meWithToken`，不写会话），
  通过后才 `saveJwt` + `setMe` 落盘；失败只弹提示，现有登录态原样保留；
- 登录成功后凭证进入多账号列表（`<host>#<uid>`），可在设置页切回原账号；进程里本来
  登录着别的账号时，收尾与设置页「切换账号」一致（重置同步游标、会话监听、内存 store 并重连）。

## 6. 系统分享

实现：`ui/share/ShareIntents.kt`、`ui/share/ShareReceiverActivity.kt`、
`ui/chat/components/ChatBubbles.kt`。

- 接收：`ACTION_SEND` / `ACTION_SEND_MULTIPLE`（文本、图片、视频、任意文件），
  以及 `ACTION_VIEW` + `content://`（文件管理器 / QQ 文件详情这类「打开方式」入口，
  URI 只放在 `intent.data` 上），选会话后投递；文件 + 文字按服务端规则拆两条；
  未登录/空内容直接提示并关闭；
- 附件元数据按 provider 实际列名读取（`display_name`/`_display_name`、`size`/`_size`），
  大小未知或超过 25MB 的文件先落缓存目录再流式上传，避免把大文件读进内存；
- 发送：消息菜单「分享到其它应用」，正文 + 站内永久链接走 `Intent.createChooser`。

## 7. 设置页修复

- 通知页、语言页、缓存页外层补滚动，低高度屏幕不再截断；
- 子页面内容用 `SaveableStateHolder` 按页面名保存状态，返回上一页恢复原滚动位置；
- 主页入口按「通用 / 聊天 / 其他」三分区组织并补用途摘要，好友验证收敛进隐私页。

## 8. 测试与已知限制

- 构建：`./gradlew :app:testDebugUnitTest`（248 项通过），新增 `OutboxStoreTest`；
- 待发队列只保存本机 Uri，重启后需要原始 Uri 仍可读（被系统回收的临时文件会失败）；
- 贴纸队列记录只存 ID，重启后贴纸气泡退化为占位，服务端确认后立即被真实消息替换；
- 图片压缩产物写在应用缓存目录，清理缓存会一起删掉（不影响已发送消息）；
- App Links 未部署 `assetlinks.json` 时仍会走系统选择器，功能不崩；
- `ACTION_PROCESS_TEXT`（选中文字后分享）未实现。
