# 阶段 2：阅读体验（在线状态 / 未读分隔线 / 浮动日期 / 骨架屏 / 未读跳转 / 语音播放）

本文记录阶段 2 的实现边界。协议真值源：

- 在线状态：`backend/src/services/presence.rs`、`backend/src/dto/rpc/presence.rs`、
  `backend/src/dto/ws.rs`（`presenceSnapshot` / `presenceUpdate`）；
- 未读 @ / 表态：`backend/src/handlers/chats/mod.rs`（`/mentions`、`/reactions`、`/reactions/read`）；
- 消息深链：Web 端 `chats/chat-link/message-link.guard.ts` 与 `/chats/:id#msg=`。

对照审计：B1–B10 +「阶段 2：阅读体验」的 12–15 组功能。

## 1. 在线状态（B4 / B5 / B6）

实现：`data/realtime/PresenceManager.kt` + `ui/common/Presence.kt`。

- `presence.watch` 是**连接级替换**语义：多个页面各自登记范围（聊天标题、会话列表、
  资料弹窗），管理器取并集后发布（用户 ≤100 / 群 ≤4，与 Web 端一致）；
  每次重新发布换新 `requestId`，旧 `requestId` 的快照丢弃，失败按 1s→30s 退避重试。
- 快照按当前 watch 范围过滤：范围缩小时立刻丢弃范围外状态（服务端不会为已取消的
  scope 补发快照）；断线 / 重置 / 注销时清空，避免显示过期的在线标记。
- 文案与隐私规则对齐 Web 端：`online` → 在线；`away` → 离开；只有 `lastSeenBucket` 时
  显示最近 / 一周内 / 一个月内 / 很久以前；精确可见时按时间差显示刚刚 / N 分钟 /
  N 小时 / 今天 HH:mm / 昨天 HH:mm / 日期。
- 展示位置：
  - 会话标题第二行**固定保留高度**（话题 = 回复数；私聊 = 对端状态；群聊 = 「N 位成员，M 人在线」），
    状态变化不会让标题栏跳动；
  - 会话列表私聊行头像右下角在线绿点（列表按已加载 DM 的对端 uid 订阅）；
  - 用户资料弹窗订阅该用户 presence，关闭弹窗即释放。

## 2. 阅读体验（B1 / B2 / B3 / B8）

- **未读分隔线**：进入会话时按服务端已读游标取「第一条未读」，之后固定不动；
  阅读过程中本地已读状态变化不会让线跟着跑，重新进入会话才重新取。
- **浮动日期**：滚动时在顶部显示当前可见消息的日期，停止滚动 1.2 秒后淡出；
  与置顶横幅、吸顶语音条按优先级下移，避免三块浮层重叠。
- **双向分页**：向上仍走 `loadOlder`（到底自动加载）；向下用消息同步页 / REST 的
  `after` 游标补页，仅当 `newerCursor` 非空时在底部显示「加载更新的消息」。
- **骨架屏**：会话列表与消息列表在「首屏没有任何内容」时用骨架行代替转圈；
  切换分类 / 下拉刷新仍走各自的刷新指示器。
- **下箭头三级优先**：从引用预览跳走后，下箭头先回到引用来源；否则回到未读分隔线；
  最后才回最新。

## 3. 未读 @ / 表态跳转（A14 / A15）

实现：`ChatApi` 新增 `unreadMentions` / `unreadReactions` / `acknowledgeReactions`，
`ChatViewModel` 维护 `mentionJumpIds` / `reactionJumpIds`；`ChatStore` 维护会话/话题行的
`unreadMentions` / `unreadReactions`，`ConversationRow` 渲染 `@` 提及、心形表态与数字未读三个角标。

- 进入会话后拉两类目标；群聊才有 @（DM 由服务端规则自然为空）；
  定向通知（mention / reply / reaction）到达且属于当前会话/话题时自动刷新。
- 跳转语义与 Web 端一致：候选按新→旧排序，取末尾（最早的一条）开始跳，
  跳完即从候选移除；心跳复用了阶段 1 的定位 + 1.4s 高亮。
- **提及**跟已读游标走（无独立 ack）：普通 `POST /chats/{id}/read` / 话题已读推进
  `last_read_message_id` 即清提及；客户端回执里的 `unreadMentions` 直接落库并裁剪
  `<= readThrough` 的本地候选。跳转 `jumpToNextMention()` 也会为目标消息上报已读。
  `watchStates` 的绝对 `unreadMentions == 0` 会收掉本地残留候选。
- **表态**跟独立时间游标走：`POST /chats/{id}/reactions/read`（话题传 `threadId`），
  只确认本次 `GET /reactions` 返回的 `readThrough` 快照边界（不吞掉之后新到的表态）；
  触发时机为离开/回后台、全部表态候选看完、清空 ViewModel；失败按 1s→30s 退避重试。
  成功回执立即 `ChatStore.applyReactionRead` 写回列表行，剩余 >0 时 `after=上次边界` 再拉增量。
- **首页角标**：后端 `/chats`、`/threads`、`watchStates` 已返回 `unreadMentions`、`unreadReactions`；
  模型（`ChatDto` / `ThreadDto` / `MarkReadResponse`）保留字段，DM 行隐藏 `@` 角标（PWA 语义）。
- UI：右下角浮层按「未读表态（心形）→ 未读 @（@）→ 回到最新」堆叠，带计数徽标。

## 4. 消息深链（B9）

实现：`ui/chat/MessageLinks.kt`（可单测的纯解析器）+ `SplashActivity`。

- 支持 App 自己的 `/m/{base64url(chatId|messageId)}` 永久链接；
- 支持 Web 端的 `/chats/{id}?message=`、`/chats/{id}#msg=` 以及
  `/chats/{id}/thread/{root}` 话题路径；
- 打开后复用阶段 1 的定位 + 高亮；畸形链接（截断 base64、非数字 ID）安全忽略。

## 5. 语音播放（B10）

实现：`ui/chat/components/VoicePlayback.kt`（控制器）、`VoiceWaveforms.kt`（峰值）、
`VoiceComponents.kt`（气泡 + 吸顶条）。

- **单条播放**：进程级单例 ExoPlayer，同一时刻只有一条语音；点另一条会抢占上一条，
  气泡与吸顶条读同一份状态（url / playing / position / duration / speed）。
- **真实波形**：按鉴权头把音频下载到 `cacheDir/voice-peaks`，MediaExtractor +
  MediaCodec 解 PCM，按 1024 采样窗口求 RMS，再重采样成 40 根并归一化到 0.12–1.0；
  已播部分主色、未播降透明度，点击波形按比例定位。
  解码不可用（编码不支持 / 文件损坏）时回落到由 URL 派生的稳定占位波形。
- **吸顶播放条**：滚动出屏幕后仍可在顶部播放 / 暂停 / 关闭，带进度条；
  与浮动日期错开显示。
- **倍速**：1.0 / 1.5 / 2.0 循环切换，写入设置 `voice_playback_speed` 跨会话记忆；
  设置读取失败时回落到 1.0。

## 6. 测试

- `data/realtime/PresenceManagerTest`：并集发布、取消订阅后重新发布、旧 requestId 丢弃、
  范围外快照过滤、取消全部订阅后的本地清理、失败退避重试。
- `ui/chat/MessageLinksTest`：永久链接 / query / fragment / 话题路径 / 畸形输入。
- `ui/chat/components/VoiceWaveformsTest`：重采样根数、归一化上限、静音下限、桶内取峰。
- `data/VoiceSpeedTest`：倍速持久化值归一化。
- `data/models/MessageModelsTest`：列表行/话题/已读回执的 `unreadMentions`、`unreadReactions`
  解码与旧 JSON 默认值。
- `data/ChatStoreTest` / `data/ChatStoreRealtimeTest`：watchStates 回写、已读回执与表态 ack 回写。
- 构建：`./gradlew :app:testDebugUnitTest`。

## 7. 已知限制（留给后续阶段）

- 在线状态只在 RPC 连接期间可用；断线时清空（不展示过期状态），重连后自动重取。
- 表态 ack 只确认已拿到快照边界内的表态；停留在会话内新到的表态会继续计入角标（与 Web 端一致）。
- 波形解码对超长语音会截断到 20 秒解码预算；超出部分用已有窗口重采样，
  不追求逐毫秒对齐（仅用于视觉定位）。
- 会话列表的群聊行不显示「在线人数」，只在会话标题行展示（列表性能考虑）。

## 8. 会话列表缓存与请求节流（增补）

实现：`data/local/ChatListCacheStore.kt`、`data/local/ChatListSyncClock.kt`、
`ui/main/ChatListViewModel.kt`、`core/AppGraph.kt`。

- **磁盘缓存**：群聊 + 话题存 `filesDir/chat-list-cache/<host>_<uid>/chats.json`，
  已归档存同目录的 `archived.json`；按「服务器 + 账号」隔离，写入走「临时文件 + rename」，
  损坏或版本不符直接删文件，不阻断页面。
- **落盘时机**：`AppGraph` 订阅 `store.chats / store.threads`，800ms 防抖写一次，
  实时新消息、未读、改名、归档都会进缓存；归档列表在拉取成功后立刻写。
- **冷启动**：`ChatListViewModel` 初始化时先用磁盘快照铺底（每个账号每进程一次），
  列表立刻可读、骨架屏不再出现，同时后台回源一次覆盖。
- **请求节流**：`ChatListSyncClock` 记录「最近一次成功同步」，窗口 `5 分钟`。
  窗口内切标签、从会话返回主页、切到好友标签都不再请求列表接口；超出窗口、
  切换账号、登出、换服务器会失效。「全部」标签只补真正过期的数据集。
- **仍然会请求的入口**：下拉刷新 / 错误条「重试」（`force = true`）、新建会话后强制刷新、
  换账号或换服务器后的首次加载。列表本身的实时更新不依赖这些请求。
- 清缓存（设置 → 通用 → 清除缓存）、退出登录、切换账号/服务器、会话失效都会清掉对应目录
  并把新鲜度归零。

测试：`data/local/ChatListCacheStoreTest`（读写 / 账号隔离 / 损坏文件丢弃 / 归档空快照）、
`data/local/ChatListSyncClockTest`（窗口、切号失效、reset）。
