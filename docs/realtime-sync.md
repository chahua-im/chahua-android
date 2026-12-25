# 实时协议与增量同步（阶段 0）

本文记录 Android 客户端从「ticket WebSocket + 旧事件 + REST 全量重拉」迁移到
「JSON-RPC 会话 + 消息增量同步 + 服务端未读汇总」的实现边界，对应
`chahua/pwa` 协议代差审计的阶段 0。

后端协议真值源：`chahua/backend/docs/message-sync.md`、`backend/src/rpc/`、
`backend/src/handlers/ws/mod.rs`。本仓库实现不修改后端。

## 1. 为什么是 JSON-RPC

旧实现通过 `GET /ws/ticket` 拿票据后，在 `/ws` 上发 `{"type":"auth"}` 进入 ticket 协议；
ticket 协议**也能**开启消息同步，但拿不到 `session.invalidated` / `session.unavailable`
生命周期通知（服务端只在 JSON-RPC 会话里发送）。这两个通知是账号被撤销时的唯一实时信号，
因此实时通道整体切到 JSON-RPC：

```
AuthActivity/MainActivity
   └─ ChatMessagingService (前台服务)
        └─ ChatEngine
             ├─ RpcConnection   —— 单条 /ws JSON-RPC socket：握手、请求/响应关联、通知分发
             ├─ MessageSyncManager      —— messageSync.resume / page / 7 种事件
             ├─ ConversationWatchManager —— conversations.watchUnread / watchStates
             └─ RealtimeEvents.decode   —— 其余 39 种服务端事件的类型化解码
```

REST（`ChatApi`）仍然是**写操作与历史查询**的主通道：发送/编辑/撤回/已读、会话列表、
历史窗口等继续走 REST。消息增量同步的捕获由数据库触发器完成，覆盖所有写入方，
因此「REST 发消息 + RPC 收增量」不会漏消息。

## 2. 连接与握手

```
客户端                                  服务端 /ws
  │  WebSocket upgrade                     │
  │ ── session.open ──────────────────────►│  { protocolVersion:1, token, appVersion, messageSync:1 }
  │ ◄──────────────────── result ──────────│  { authenticated:true, uid, clientId, messageSync:1 }
  │ ── session.setAppState ───────────────►│
  │ ── messageSync.resume (≤128/chunk) ───►│  逐步重放各会话增量
  │ ◄────────────── events.messageSync* ───│  Batch / Ready / Reset / Revoked
  │ ── conversations.watchUnread ─────────►│
  │ ── conversations.watchStates ─────────►│
  │ ── session.ping（前台 5s / 后台 30s）─►│
  │ ◄────────────── events.* / session.* ──│
```

- 票据复用现有 `GET /ws/ticket`（JWT 模式直接复用 JWT）：`api.wsTicket()`。
  开发模式（X-User-Id）同样可用，无需改登录流程。
- 握手超时 30s；未认证/1001 会清空登录态（见 §7）。
- 心跳失败/30s 无响应：断线重连（1s 起指数退避，上限 30s + 抖动）；
  回前台时若距上次心跳超过 30s 直接重建连接（避免后台冻结后的假死 socket）。
- 服务端在 `session.open` 回显 `messageSync: 1` 才启用增量同步；
  未回显时自动降级：继续接收 `events.message` 等旧事件，历史窗口回退 REST。

## 3. 消息增量同步

实现：`data/realtime/MessageSyncManager.kt`，持久化：`SyncCursorStore`（DataStore
`chahua_sync`，按 uid 保存 `chatId -> cursor`，账号切换不复用旧账号游标）。

规则（与后端 `message-sync.md` 一致）：

| 概念 | 行为 |
|---|---|
| `messageSync.resume` | 按持久化游标构造 manifest，每 128 条一个 chunk；`last:true` 的最后一块才带 `priorityChatId`（当前打开的会话优先重放） |
| 服务端其余成员 | 未在 manifest 中的账号成员由服务端附加并返回 `Reset(noBaseline)`，客户端安装新游标 |
| `messageSyncBatch` | **先应用 changes，再安装 `to`**；`from` 必须等于本地已安装游标，否则判定协议错位并重建连接 |
| upsert | `appeared && !isDeleted` → 新消息（同步模式下 `bumpUnread=false`，未读以服务端汇总为准）；其余 → 消息更新（编辑/撤回） |
| delete | 从时间线移除（主时间线/话题时间线由 `threadRootId` 决定） |
| `messageSyncReady` | 连续重放完成；游标与本地不一致 → 重建连接 |
| `messageSyncReset` | 安装服务端新游标；`visibilityChanged/invalidCursor/epochChanged` 时打开中的会话重新取一致快照 |
| `messageSyncRevoked` | 丢弃本地会话数据与游标 |
| `messageSync.page` | 打开会话 / 上翻 / 跳转定位时，取「与游标一致」的历史窗口；超时、未 resume、未协商、被撤销时返回 null，调用方回退 REST |

窗口一致性：`messageSyncPageResult.at` 必须等于已安装游标；事件先于调用结果到达
（服务端先 enqueue 事件再返回 `{}`），客户端按 socket FIFO 处理并校验。
`ChatViewModel.loadMessages/loadOlder/jumpToMessage` 优先用同步页，失败才走 REST。

进程内不做消息持久化：重启后首屏仍由 REST 历史提供，随后 resume 只补游标之后的增量；
本地窗口在收到 `Reset(requiresWindowReload)` 时会重新拉取，避免「撤回消息复现」。

## 4. 未读汇总与显式会话状态

实现：`data/realtime/ConversationWatchManager.kt`。

- `conversations.watchUnread`：客户端定义视图（`ConversationViews.forTabs`）：
  `all[-with-threads] / group / threads / friends` × `archived`。响应
  `full=true` 替换整份快照，增量按 `key` 合并；同时携带 `appBadgeCount` / `mainUnread`。
  底部标签角标改用它（`unreadUnmutedMessageCount`：**排除静音会话**、不受客户端只加载
  100 条分页影响），归档入口角标同理；同步不可用时回退本地求和。
- `conversations.watchStates`：列表可见行 + 当前打开会话/话题的并集（多 owner 去重、
  上限 512），返回绝对 `unreadCount / unreadMentions / unreadReactions /
  lastReadMessageId`，直接回写会话列表行与话题行。
- 每次重新发布换新 `requestId`，旧 requestId 事件忽略；`full` 之前的 partial 忽略；
  `*Error` 事件按 1s→30s 退避重试。

## 5. 事件覆盖

`RealtimeEvents.decode(type, params)` 覆盖后端 `dto/ws.rs::server_ws_messages!` 的
全部 39 种事件，未知/畸形 payload 安全降级为 `Unknown`（不抛异常）。分发顺序：

1. `session.invalidated` / `session.unavailable` → 会话生命周期；
2. `messageSync*` → `MessageSyncManager`；
3. `conversationUnread/States(+Error)` → `ConversationWatchManager`；
4. 消息/反应/话题/归档/在线状态等 → `ChatStore` 直接更新；
5. 其余（置顶、已读回执、通知设置、发言权限、好友、贴纸包排序、定向通知等）
   → `RealtimeEvents` 解码后写入 `ChatStore` 的类型化快照并广播 `realtimeEvents`，
   供后续阶段 UI 消费。已读回执事件会触发 REST `GET /chats/{id}/read-receipt` 刷新。

旧实现里显式丢弃的 `presenceUpdate / pinAdded / pinRemoved / stickerPackOrderUpdated /
threadMembershipChanged` 均已进入上述处理路径。

## 6. 消息模型扩展

`MessageDto` / `MessagePreviewDto` 增加（全部可空、旧 JSON 兼容）：

- `metadata.linkPreviews`：链接预览（后续阶段渲染）
- `systemKind` / `systemLinks`：系统消息类型与可点击目标
- `forwardedFrom` / `forwardedBundleId` / `forwardedPreview`：转发来源与合并转发预览
- `messageType == "placeholder"` + `placeholderKind`：`pendingAudio` / `nestedForward` 占位消息
- 会话级 `ReadReceiptResponseDto`（`ChatApi.readReceipt`）：DM 对端已读游标

## 7. 会话失效（线上隐患修复）

- 服务端撤销会话时发送 `session.invalidated {reason}`，随后关闭连接。
- `ChatEngine` 立即停止重连、清空登录态（`SessionManager.clear`）、清空进程内数据、
  清空同步游标，并在 `ChatStore.sessionInvalidated` 上置位。
- `MainActivity` 订阅该标记，以 `CLEAR_TASK` 回到 `AuthActivity`；若 App 在后台，
  下次启动 Splash 也会因无会话进入登录页。
- `session.unavailable`（认证查询不可用 / 消息同步后端不可用）不注销会话，按可恢复断线重连。

## 8. 兼容性与失败回退

| 场景 | 行为 |
|---|---|
| 服务端完全不支持 JSON-RPC（早于本协议的旧后端） | 握手失败并持续重试，连接页展示错误；本版本要求后端支持 `/ws` JSON-RPC（官方后端与 PWA 同版本已支持） |
| 服务端支持 RPC 但未协商 messageSync | 旧事件继续可用，历史走 REST；`MessageSyncManager.isSupported=false` |
| 消息同步接口报 `InvalidParams("not enabled")` | 同上，不反复重连 |
| 同步帧乱序 / 游标错位 / page 快照不一致 | 触发 `reconnectNow()`，从最后已应用游标重新 resume |
| 断线 | 游标保留；重连后只补增量；页面请求失败自动回退 REST |
| 切换服务器 / 退出登录 | 清空内存与持久化游标，避免跨账号/跨后端复用 |

## 9. 测试与验证

- JVM 单测（`app/src/test/java/net/paigu/chahua/data/`）：
  - `RpcProtocolTest`：JSON-RPC 信封/错误/通知/非法帧
  - `RpcConnectionTest`：MockWebServer 上的握手、调用配对、通知、协议错误、关闭
  - `MessageSyncManagerTest`：resume 分片（含 resume 期间通知可消费）、batch 应用顺序、游标错位、reset/revoked、page 关联与语义
  - `ConversationWatchManagerTest`：requestId/full-partial、重试、多 owner 并集
  - `RealtimeEventsTest` / `MessageModelsTest`：39 种事件与消息新字段解码
  - `ChatStoreRealtimeTest`：事件落库、未读合并、会话状态回写、同步 replay 不重复计数
- 构建：`./gradlew :app:testDebugUnitTest`（CI 见 `.github/workflows/android.yml`）。
- 后端推送契约复核：`POST /push/subscribe` 仍为 `{provider:"fcm", deviceToken}`，
  与后端 `dto/push.rs::SubscribeBody` 对齐（2026-11-26 的 push schema 重构未破坏该请求体）。
- 端到端冒烟（2026-12-02，真实后端 + MuMu 模拟器 Android 12 + 本地 PostgreSQL 种子库）：
  1. 后端 metrics 确认客户端走 RPC：`messageSync.resume` / `messageSync.page` /
     `conversations.watchUnread` / `conversations.watchStates` 的 `transport="rpc"` 计数命中；
  2. UID 2 经 REST 发 DM 消息，UID 1 列表页实时更新预览与服务端未读角标（非本地 sumOf）；
  3. 断开模拟器网络期间发消息，恢复网络后客户端重连并 `resume` 补回离线增量，无丢失/重复；
  4. DB bump token generation + 重启后端模拟会话撤销：客户端收到 1001/401 后清空登录态、
     持久化会话与同步游标，并自动回到登录页。
  说明：冒烟在独立 debug 包上完成，结束后模拟器已恢复原 release 应用与数据。

## 10. 已知限制（留给后续阶段）

- 在线状态只在数据层落库，UI（标题状态行 / 群在线人数 / 列表绿点 / 资料页）已在阶段 2 接入，
  见 `docs/stage2-reading.md`。
- 会话行已接入 `@` 提及、心形表态与数字未读三个角标（阶段 2 增补）；
  `unreadMentions` / `unreadReactions` 随 `/chats`、`/threads` 与 `watchStates` 回写
  `ChatDto` / `ThreadDto`，`ChatViewModel` 同步更新并在已读后收敛本地候选。
- 置顶事件、通知设置、发言权限、好友事件只落类型化快照，UI 在阶段 3-4 接入。
- 渠道列表（`GET /chats/difference`）尚未接入；会话元数据仍用 REST 列表刷新
  （连接建立、回前台、成员关系变化时合并刷新）。
- 转发、多选、批量撤回、链接预览渲染、已读回执双勾、系统消息本地化、剧透与
  代码块卡片已在阶段 1 落地（见 `docs/stage1-messages.md`）。
