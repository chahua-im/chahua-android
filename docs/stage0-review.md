# 阶段 0（协议底座）独立验收审计报告

- 审计对象：`Chahua-Android` 分支 `feat/stage0-sync-foundation`
- 基线：`1636a4f`（v1.5.1）
- 审计时 HEAD：`dfc872b`（`test(realtime): cover RPC transport, message sync, unread watches`），工作区干净（`git status --porcelain` 为空）
- 审计者角色：独立验收审计（只读生产代码，只写本文件）
- 真值源：后端 `D:\Customer_File\chahua\backend`（`docs/message-sync.md`、`src/rpc/*`、`src/services/message_sync/*`、`src/services/unread/*`、`src/handlers/ws/rpc_tests.rs`、`src/dto/*`）；PWA `D:\Customer_File\chahua\pwa\src\app`（rpc-transport / connection / message-sync / conversation-unread / conversation-states / conversation-views）

---

## 0. 结论（TL;DR）

**判定：条件通过（Accept with Major fixes）。阶段 0 的协议骨架、wire 形状、增量同步主路径与测试底座基本达标，但存在 2 个 P1（Major）生命周期/并发缺陷，必须在进入阶段 1 之前修复；另有 12 项 Minor 与若干测试缺口。**

- 无 Blocker（不阻断编译、安装与协议基本互通）。
- **Major-1（会话失效链路）**：`session.invalidated` 到达后，连接 teardown 会 `cancel()` 正在执行失效清理的同一个通知消费者协程；清理回调是 suspend 且被 `runCatching` 包裹，`CancellationException` 被吞掉后，`session.clear()/messageSync.reset()/conversationWatches.reset()/store.clear()` 可能只执行一部分。UI 仍能回登录页（`store.setSessionInvalidated` 是同步写且不会被跳过），但"清空登录态 + 清空进程内数据 + 清空游标"的承诺在常见时序下**不成立**，存在旧账号数据残留/重登后短暂串号与"下次启动才能彻底清干净"的风险。
- **Major-2（resume 与通知消费者）**：`MessageSyncManager.resume()` 在**整个 manifest 分片循环**期间持有 `Mutex` 并等待控制调用响应，而唯一的通知消费者处理任何同步通知都要拿同一把锁。因此 resume 期间所有通知只能堆积在 1024 容量的 channel 里；单次 resume 产生 >~1022 个通知帧（约 512 个有积压会话，或 1024 个成员账号的首次 noBaseline）时必然溢出，引擎按设计主动断连重连 → 再次 resume → 再次溢出，**同步永远建立不起来**（等价于该类账号的 Blocker）。
- 全量单测实测：`:app:testDebugUnitTest` **164 tests / 0 failures / 0 errors**（15 个测试类），`:app:assembleDebug` **BUILD SUCCESSFUL**（约 5 分 07 秒，产出 5 个 debug APK）。见 §5。
- 建议：修复 Major-1、Major-2 后即可进入阶段 1；Minor 可分批在阶段 1 前半段处理（清单见 §3）。

---

## 1. 验收清单逐项结论

| # | 验收项 | 结论 | 关键证据 |
|---|---|---|---|
| 1 | RPC 通道：session.open/认证/1001/心跳/重连/id 关联/FIFO/协议错误/wire 一致 | ⚠️ 通过（1 个 Minor 缺陷 + 1 个测试缺口） | `RpcConnection.kt:82-139,232-268`；`RpcProtocol.kt:81-141`；`ChatEngine.kt:208-240,446-467`；后端 `dto/rpc/session.rs:7-66`、`rpc/protocol.rs:112-155`、`rpc_tests.rs:572-899` |
| 2 | messageSync：manifest/128 分片/batch 顺序/from 校验/appeared/delete/Ready-Reset-Revoked/page/游标持久化/账号隔离 | ⚠️ 通过（1 个 Major 并发缺陷 + 3 个 Minor） | `MessageSyncManager.kt:130-175,203-309,320-452`；`RpcModels.kt:44-125,129-242`；后端 `driver.rs:85-316`、`docs/message-sync.md:55-115`、`rpc_tests.rs:686-887`；PWA `message-sync.ts:77-269` |
| 3 | conversation watch：视图合法性、full/partial 合并、appBadge/mainUnread、多 owner、requestId、退避、角标静音语义 | ⚠️ 通过（2 个 Minor 语义差异/并发缺陷） | `ConversationWatchManager.kt:26-329`；`ChatStore.kt:386-444`；`ChatListScreens.kt:151-191,949-982`；后端 `unread/watch.rs:59-101,159-235`、`unread/conversations.rs:19-48`、`unread/states.rs:29,65-72`；PWA `conversation-unread.ts:59-83`、`conversation-states.ts:17-25,51-62`、`conversation-views.ts:29-34` |
| 4 | 事件覆盖：39 种事件 + 2 种 session 通知的解码/路由/落库或明确忽略 | ✅ 通过（5 类事件仅广播/忽略，属已声明范围） | `RpcModels.kt:297-337`；`RealtimeEvents.kt:172-323`；`ChatEngine.kt:337-409`；`AppGraph.kt:121-141`；`ChatStore.kt:475-526`；后端 `dto/ws.rs:88-136`、`rpc/events.rs:30-59` |
| 5 | 模型：MessageDto/MessagePreviewDto 新字段、placeholder/systemKind、ReadReceipt 契约 | ✅ 通过 | `Models.kt:163-233,235-350,792-799`；后端 `dto/messages.rs:78-166,205-231,493-517`、`link_previews.rs:73-95`、`read_receipts.rs:9-18`、`models.rs:190-250`；`ChatApi.kt:192-203` |
| 6 | 集成与回归：聊天页同步页+REST 回退、角标数据源、登出/换服清理、Service/前后台、老行为、死锁/竞态/泄漏 | ⚠️ 通过（2 个 Major 均在此项，见 §3；另有 2 个 Minor） | `ChatViewModel.kt:449-520,617-633,1213-1216`；`ChatListViewModel.kt:26-31,63-108,297-300`；`AppGraph.kt:95-151`；`SettingsViewModel.kt:92-100,316-327,416-428`；`AuthActivity.kt:76-84`；`MainActivity.kt:148-158`；`AppForegroundObserver.kt:9-26` |
| 7 | 隐藏风险：FCM 请求体、tab badge 静音语义、session.invalidated 线上隐患 | ⚠️/✅ FCM ✅；badge 语义有差异；invalidated 仅部分修复 | `ChatApi.kt:523-551`、`Models.kt:901-921`；后端 `dto/push.rs:38-47`；`ChatListScreens.kt:159-191`；PWA `chat-list-store.ts:155-170`；`ChatEngine.kt:418-430`、`AppGraph.kt:105-115` |
| 8 | 构建与测试：全量单测 + assembleDebug，覆盖协议不变量、缺失高风险用例 | ✅ 通过（测试缺口见 §5.3） | 见 §5 实测记录 |

---

## 2. 逐项审计证据与对照

### 2.1 RPC 通道

**通过项**

- `session.open` 参数：`RpcConnection.kt:93-99` 发送 `{protocolVersion:1, token, appVersion, messageSync:1}`，与后端 `dto/rpc/session.rs:7-15`（camelCase，`messageSync` 默认缺省）一致；`appVersion` 来自 `R.string.x_app_version`（`AppGraph.kt:103`）。
- 认证结果校验：`RpcConnection.kt:244-267` 校验 `protocolVersion==1`、`authenticated`、并回显 `messageSync==1`（`RpcModels.kt:24-28`），与后端 `SessionOpenResult.authenticated(...)`（`rpc/session.rs:1437-1443`、`dto/rpc/session.rs:49-66`）一致；匿名会话与 1001 分别抛 `RpcUnauthorizedException` / `RpcConnectionException`（`RpcConnection.kt:235-266`）。
- 错误码 1001：`RpcProtocol.kt:65` 常量与后端 `rpc/error.rs:33` 对齐；握手 1001 → `ChatEngine.kt:280-282` → `handleInvalidated`；普通调用 1001 由服务端随后关闭连接/发 `session.invalidated` 兜底（后端 `rpc/session.rs:2147-2179`）。
- 心跳与 appState：`ChatEngine.kt:446-467` 每 30s（或 `showLatency` 开时 5s）发 `session.ping {state}`；`AppForegroundObserver.kt:9-26` 在 onStart/onStop 调 `setAppState("active"/"inactive")`，与后端 `SessionPingParams/SessionSetAppStateParams`（`dto/rpc/session.rs:17-25`）和 `handle_session Ping/SetAppState`（`rpc/session.rs:1659-1686`）一致。后端 stale 超时 300s（`services/ws_registry/mod.rs:17`），30s 心跳安全。
- 重连退避：`ChatEngine.kt:208-240,478-481`，指数退避 1s 起、30s 上限 + 抖动；握手成功即清零，与 PWA `rpc-transport.ts:697-716` 语义一致。
- 请求/响应 id 关联：`RpcConnection.kt:55,142-163,214-226`（字符串 id + `ConcurrentHashMap` 挂起表）；乱序回包有测试 `RpcConnectionTest.kt:255-281`。
- 通知 FIFO：单一消费者协程顺序处理 `ChatEngine.kt:264-274`，与 PWA 单线程 `notifications$` 等价。
- 协议错误关闭：`RpcProtocol.kt:97-141` 严格校验信封；`RpcConnection.kt:270-276` 主动关闭（1002）+ `onProtocolError`；测试 `RpcConnectionTest.kt:341-377`。
- 与后端 `rpc_tests.rs` wire 级对照：服务端事件为 `{"method":"events.<type>","params":<flat payload>}`（`rpc/events.rs:30-42`），Android 由 `ChatEngine.kt:350-354` 去 `events.` 前缀后分发；`messageSync.resume/page` 的控制调用在服务端**先 enqueue 事件、再回 `{}`**（`rpc/session.rs:1498-1549`、`rpc_tests.rs:686-719,784-803,806-823`），Android `MessageSyncManager.kt:274-309,320-365` 的"边等响应边按 socket FIFO 收事件"模型与之吻合；batch 的 `from/to/appeared`、空 changes、page 的 `at==已安装游标`、reset/revoked 顺序均在 `rpc_tests.rs:730-844` 有断言，Android 侧字段解码见 `RpcModels.kt:57-125`。
- 补充：RPC 握手 token 来源已核对。JWT 模式直接复用 V2 token，UUID/旧模式走 `GET /ws/ticket` 的 legacy 会话（`ChatApi.kt:84-90`；后端 `services/api/ws/mod.rs:7-17`）；后端 `authentication::verify_session` 同时接受 legacy/V2（`services/auth_token.rs:120-160`），因此两种模式都能完成 RPC 握手。这是接入点的关键前提，已核对无问题。

**问题**

- **Minor r1：`RpcConnection` 的 `session.invalidated`"先关闭再上交"是死代码。** `RpcConnection.kt:204-212` 依赖 `isInvalidatedReason()`，但 `RpcConnection.kt:312-313` 只匹配 `JsonPrimitive` 字符串；后端 wire 是对象 `{"reason":"revoked"}`（`rpc/events.rs:189-197`、`dto/rpc/notifications.rs:36-40`），判断恒为 false。结果：注释承诺的"保证后续调用失败"不成立，且 `RpcConnectionTest.kt:306-337` 用测试钩子手工 `close()` 绕过了该逻辑，测试是自证式的。影响有限（引擎自己会关连接），但属于"注释/测试与实现不符"的隐患，且与 Major-1 同源。

### 2.2 messageSync

**通过项**

- manifest 语义：`MessageSyncManager.kt:52`（`CHUNK_SIZE=128`）、`:320-365`；空 manifest 也发一次 `last:true`（`:328-332`）；`priorityChatId` 只随最后一片发送（`:335-341`）。与后端 `docs/message-sync.md:68-73`、`driver.rs:94-146`、PWA `message-sync.ts:207-222` 一致。
- batch：`from` 必须等于已安装游标，否则判协议错位并请求重连（`MessageSyncManager.kt:367-373`）；**先应用 changes 再安装 `to`**（`:374-379`），与 `docs/message-sync.md:79-84`、`driver.rs:301-315`、PWA `message-sync.ts:224-256` 一致。
- upsert appeared 语义：`appeared && !isDeleted → store.onNewMessage(bumpUnread=false)`，否则 `store.onMessageUpdated`（`:383-398`），与 PWA 一致；撤回走 `onMessageUpdated` 后由 `isDeleted` 覆盖状态。
- delete 的 `threadRootId`：主时间线 null、话题内为根 ID，分别删除对应 timeline key（`:393-396`、`ChatStore.kt:286-293`），与后端 `dto/message_sync.rs:76-84` 一致。
- Ready/Reset/Revoked 状态机：`MessageSyncManager.kt:217-233`（Ready 要求游标一致）、`:400-419`（Reset 安装新游标并广播、Revoked 清数据并广播），与 PWA `message-sync.ts:167-198` 一致。
- page：`requestId` 关联、`chatId` 校验、`at==已安装游标` 校验、15s 超时（`MessageSyncManager.kt:274-309,421-442,52-56`）；本次提交还修掉了"只校验游标不校验会话"的旧缺陷（`dfc872b` 中 `receivePage` 增加 `chatMatched`），与 PWA `message-sync.ts:258-269` 对齐。
- 游标持久化时机与账号隔离：应用后 250ms 防抖落库（`:444-452`）、断线时兜底保存（`:160-174`）、按 uid 隔离并可选清除（`:126-196`、`SyncCursorStore.kt:31-63`）；测试 `MessageSyncManagerTest` 覆盖分片、from 错位、reset/revoked、page 关联、账号切换。

**问题**

- **Major-2：resume 持锁跨整个分片循环 + 唯一通知消费者共用该锁 + 1024 有界队列。** 见 §3。
- **Minor r2：`at==null && page!=null` 未被拒绝。** `MessageSyncManager.kt:429-431` 的 `cursorMatched = result.at == null || ...` 会放行"at 为 null 但 page 非空"的结果；PWA 明确拒绝（`message-sync.ts:261-267`）。后端保证二者同空同非空（`rpc_tests.rs:852-856`），因此现实不可达，但协议不变量未完整校验。
- **Minor r3：delete 未做会话列表/元数据对账。** PWA 对 delete 会合成 `messagesBulkDeleted`（`removeFromTimeline/threadRepliesOnly/threadRootIds`，`message-sync.ts:242-254`）供列表消费；Android 只删时间线（`MessageSyncManager.kt:393-396`），聊天列表最后一条预览、话题 replyCount、话题根删除等情况要等下一次 REST 刷新才纠正。
- **Minor r4：`page()` 先取 `caller` 再 `awaitResume()`。** `MessageSyncManager.kt:282-286` 若等待期间发生重连，仍用旧连接发请求 → 失败 → 回退 REST（只损失一次同步页，不丢数据）。
- **Minor r5（并发/崩溃面）：`cursors` 的锁协议不一致。** 写入在 `mutex` 内（`:376`），但 `schedulePersist`/`cursorFor` 用 `synchronized(cursors)`（`:115,444-452`）而**不持** `mutex`；`LinkedHashMap.toMap()` 与并发写存在极小概率 `ConcurrentModificationException`，且该异常发生在 `scope.launch` 中无 try/catch → Android 默认异常处理会杀进程。建议统一用同一把锁。

### 2.3 conversation watch

**通过项**

- 视图构造合法：`ConversationViews.forTabs` 生成 8 个视图（4 key × archived 两态，`ConversationWatchManager.kt:296-328`），key 唯一且长度合法、每视图 categories ≤4（"全部+话题"恰好 4）、include/exclude 为空，满足后端 `unread/conversations.rs:19-48`（≤32 视图、key 1..128 唯一、categories ≤4、refs ≤2048、id 为正）与 `deny_unknown_fields` 的 selector 形状（`dto/conversations.rs:24-44`）。
- full/partial 合并：`ConversationWatchManager.kt:142-152`（full 前 partial 忽略，requestId 过滤）+ `ChatStore.kt:386-397`（full 替换、partial 按 key 合并；`appBadgeCount/mainUnread` 缺省时保留，与后端注释 `dto/conversations.rs:84-99` 一致）。逐条对照 PWA `conversation-unread.ts:59-83` 一致。
- 多 owner 并集/取消：`ConversationWatchManager.kt:108-137` 按 key 去重、排序、`take(512)`，与后端 `unread/states.rs:29,65-72` 及 PWA `conversation-states.ts:17-25` 一致；有测试 `ConversationWatchManagerTest.watchStateScopesMergesOwnersDeduplicatesSortsAndShrinks`。
- requestId 过滤：unread `:144`、states `:162`；每次发布换新 id（`:191-233`），与 PWA 一致。
- 错误退避重试：`ConversationWatchManager.kt:235-257` 1s→30s，`*Error` 事件触发（`:154-186`），与后端 `unread/watch.rs:209-225`、PWA `connection.ts:200-219` 一致。
- 角标静音语义：标签/归档角标改用服务端汇总 `unreadUnmutedMessageCount`（`ChatListScreens.kt:159-191`），确实排除静音会话，且不受"只加载 100 条"分页影响；无服务端快照时回退本地求和（`:162-191`）。

**问题**

- **Minor r6（语义差异）：角标单位与 PWA 不同。** PWA 的 tab 角标用 `unreadUnmutedConversationCount`（会话数）+ `unreadUnmutedAttentionCount`（提及点，`chat-list-store.ts:155-170`）；Android 用 `unreadUnmutedMessageCount`（消息数）且没有提及/表态角标（`ChatListScreens.kt:159-191`）。这是"消息数 vs 会话数"的产品语义分叉，不是协议错误，但需产品确认；文档 §4 已诚实写明使用 message count。
- **Minor r7：`appBadgeCount` / `mainUnread` 未落地到 UI。** 解码与存储已实现（`RpcModels.kt:196-215`、`ChatStore.kt:74-95,386-397`），但全仓只有定义/暴露，无消费者（`ChatListViewModel.kt:27-28` 暴露了 `appBadgeCount`，`ChatListScreens` 未使用；`mainUnread` 连暴露都没有）。PWA 用它们做应用图标角标与 Main 返回角标（`conversation-unread.ts:90`、后端 `dto/conversations.rs:64-99` 语义）。阶段 0 可接受，但要在阶段 1 明确接线，否则服务端每次发布都白算。
- **Minor r8：`ConversationWatchManager` 无锁，跨线程可变状态多。** `unreadRequestId/unreadFullReceived/selectedStateKeys/backoff/Job` 等（`ConversationWatchManager.kt:41-61`）会被主线程（`ChatListViewModel.refreshRealtimeWatches`→`setUnreadViews`、`AppForegroundObserver.onStart`）与引擎 IO 线程（`onAuthenticated`）并发读写；`++unreadRequestId`、`selectedStateKeys = ...` 非原子，理论上有丢发布/重复 requestId 的窗口。相比之下 `MessageSyncManager` 用 Mutex 串行化。建议阶段 1 补锁或改为单线程 actor。

### 2.4 事件覆盖

- 后端事件清单真值：`dto/ws.rs:88-136`，共 **39** 种；Android `WsEventType` 常量 `RpcModels.kt:297-337` 与 `RealtimeEvents.decode` 分支 `RealtimeEvents.kt:172-323` **逐一覆盖 39 种**，未知/畸形 payload 降级 `Unknown` 不抛异常。
- 路由分工（`ChatEngine.kt:337-355`）：
  1. `session.invalidated/unavailable` → 生命周期（`:339-349`）；
  2. `messageSync*` 7 种 → `MessageSyncManager.onNotification`（`MessageSyncManager.kt:203-267`）；
  3. `conversationUnread/States(+Error)` 4 种 → `ConversationWatchManager.onNotification`（`ConversationWatchManager.kt:140-187`）；
  4. 11 种消息/反应/话题/归档/在线状态 → `ChatEngine.handleLegacyEvent`（`:362-409`）；
  5. 其余 17 种 → `AppGraph.extraEventDispatcher`（`AppGraph.kt:121-141`）→ `RealtimeEvents.decode` → `ChatStore.onRealtimeEvent`（`ChatStore.kt:475-526`）。
- 落库/忽略矩阵：设置类（chatSettings/notificationSettings/chatNotificationSetting/发言权限/贴纸排序）落快照；好友三类发 `friendRequestSignal`；`readReceiptChanged` 触发 REST 回执刷新（`AppGraph.kt:128-137`）并处理隐私清除（`ChatStore.kt:502-506`）；`threadMembershipChanged` 移除退订/归档话题（`ChatStore.kt:508-514`）；`chatMembershipChanged/threadMembershipChanged` 触发列表元数据刷新（`ChatEngine.kt:399-401`）；`presenceUpdate/presenceSnapshot` 落快照（`:391-397`）。
- 明确忽略：`pinAdded/threadPinAdded/pinRemoved/threadPinRemoved`（4 种）只广播到 `realtimeEvents`；`notificationExceptionsCleared` 解码后**既不落快照也不处理**；`notification` 事件进 `_notificationEvents` 但无消费者。均属阶段 0/后续阶段范围，但实现者文档 §5/§10 "只落类型化快照"的表述与代码不符（见 §3 Nit n2）。
- `session.unavailable`：`ChatEngine.kt:344-349` 仅记日志；服务端发出通知后即关闭连接（`rpc/session.rs:2161-2178`），客户端重连循环重新握手，**可恢复**，与文档 §7 一致。

### 2.5 模型

- `MessageDto` 新增字段与后端 `MessageResponse`（`dto/messages.rs:123-166`）逐一对应：`systemKind/systemLinks/forwardedFrom/metadata/forwardedBundleId/forwardedPreview` 全部可空默认（`Models.kt:183-196`），类型镜像 `SystemMessageLinks`（`dto/messages.rs:107-119`）、`ForwardedFromInfo`（`:78-89`）、`ForwardedMessagesPreviewResponse`（`:205-231`）、`MessageMetadataResponse/LinkPreview`（`dto/link_previews.rs:73-95`）。
- `MessagePreviewDto` 对应后端 `MessagePreview`（`dto/messages.rs:493-517`）：`metadata/systemKind/systemLinks/forwardedFromName` 对齐，且 `toPreview()` 正确映射 `forwardedFrom.sender.name → forwardedFromName`（`Models.kt:217-233`）。
- placeholder/systemKind：后端 `message_type=placeholder` + `message` 存 `pendingAudio|nestedForward`（`models.rs:190-250`）；Android 用 `MessageDto.placeholderKind` 只在 `messageType=="placeholder"` 时返回（`Models.kt:204-215`），与后端"普通文本同内容不误判"一致；`systemKind` 后端为 snake_case（`models.rs:209-250`），Android 以原始 String 透传，无序列化风险。
- `ReadReceiptResponseDto`（`Models.kt:344-349`）与后端 `ReadReceiptResponse`（`dto/read_receipts.rs:9-18`）字段一致；`ChatApi.readReceipt`（`ChatApi.kt:192-203`）路径 `chats/{chatId}/read-receipt?threadId=` 与后端路由一致。
- `BulkDeletedDto.complete/threadRootIds` 与后端 `BulkDeletedPayload`（`dto/ws.rs:74-84`）一致；`ChatArchiveStateDto` 已含 `mutedUntil`（`Models.kt:785-789`），但引擎丢弃（见 Minor r10）。
- FCM 契约（顺带核对 item 7）：`PushSubscribeBody/UnsubscribeBody {provider:"fcm", deviceToken}`（`Models.kt:901-913`、`ChatApi.kt:523-541`）与后端 `SubscribeBody`（`dto/push.rs:38-47`，camelCase、`ApiPushProvider::Fcm` 序列化 `"fcm"`）、`UnsubscribeBody`（`:55-63`）、`SubscriptionStatusResponse`（`:10-16`）一致；路由 `/push/subscribe|unsubscribe|subscription-status` 存在（`handlers/mod.rs:33`）。

### 2.6 集成与回归

**通过项**

- 聊天页：`loadMessages/loadOlder/jumpToMessage` 优先 `messageSync.page`，失败/未协商/超时回退 REST（`ChatViewModel.kt:449-520,617-633`；`syncPage` 见 `:501-518`）；`Reset(requiresWindowReload)` 时重取一致快照（`:128-141`）。
- 角标数据源切换：`ChatListScreens.kt:151-191` 优先服务端汇总、否则本地求和；归档入口角标来自服务端 `-archived` 视图（`:185-191,458-465`）。
- 退出登录 / 换服清理：`SettingsViewModel.kt:92-100`（切换服务器）、`:316-327`（删除服务器）、`:416-428`（退出登录）均调用 `messageSync.reset(clearPersisted=true)` + `conversationWatches.reset()` + `store.clear()`；`onSessionInvalidated` 同（`AppGraph.kt:105-115`）。
- Service/前后台：`ChatMessagingService.kt:36-53,64-67` 启停引擎；`AppForegroundObserver.kt:9-26` 上报 appState、回前台 stale 检查、刷新列表与未读视图。
- 老行为：REST 发送（`ChatEngine.kt:176-206`）、markRead（聊天页可见时自动已读，`ChatViewModel.kt:142-157`）、本地通知（`ChatMessagingService.kt:42-52`）均保留；同步模式下 `bumpUnread=false` 避免客户端重复计数（`ChatStore.kt:203-231`，`ChatEngine.kt:362-366`）。
- 生命周期串行化：`connectionLifecycle` 保证旧连接清理先于新握手（`ChatEngine.kt:81-85,232`）；`finally` 用 `NonCancellable` 做 sync 断开（`:314-333`）。这是正确的方向，但忽略了通知消费者本身的取消时序（Major-1）。
- 无经典死锁：`MessageSyncManager` 的锁内等待的是"控制调用响应"，响应在 OkHttp 回调线程直接完成、不依赖通知消费者（`RpcConnection.kt:142-163,214-226`），已核对不会自锁；但会造成消费者饥饿（Major-2）。

**问题**

- Major-1、Major-2 见 §3。
- **Minor r9：`Revoked` 没有 UI 收敛。** 打开中的会话被撤销（`MessageSyncEvent.Revoked`）在 `ChatViewModel.kt:137` 是 `Unit`；仅 `store.removeChat` 清数据（`MessageSyncManager.kt:410-419`），用户停留在空聊天页，发送才报错。PWA 侧有 revocations 消费（`message-sync.ts:187-198` 广播 `revoked$` 给页面）。
- **Minor r10：`chatArchiveStateChanged.mutedUntil` 被丢弃。** 事件载荷携带绝对 `mutedUntil`（后端 `dto/ws.rs` ChatArchiveStateChangedPayload），`ChatEngine.kt:387-389` 只调 `store.onChatArchiveState(chatId, archived)`，`ChatStore.kt:334-338` 只改 archived，忽略 `mutedUntil`；归档/取消归档时静音状态可能短暂陈旧（影响 badge 静音判定直到下一次 REST 刷新）。
- **Minor r11：REST 全量列表刷新与同步增量并发时，话题 `replyCount` 可能重复计数。** `store.onNewMessage` 对话题回复无条件 `replyCount+1`（`ChatStore.kt:235-246`），而同步模式下重放的 reply 也会走这里；若 `syncManager.syncAll()`（`AppGraph.kt:119`，连接建立即触发）的 REST 快照先落地、随后重放 batch 再 +1，则 replyCount 短暂偏高（直到下次刷新）。同理，`lastMessage` 预览在 REST 快照与重放/实时 batch 交错时可能短暂回退。属"重复计数/元数据回退"路径，建议阶段 1 改为"同步增量只动时间线，列表元数据以服务端绝对值为准"。

### 2.7 隐藏风险复核

- FCM 请求体：**✅ 与后端 `dto/push.rs` 重构后的 `SubscribeBody` 完全匹配**（provider 字符串 `fcm` + `deviceToken`，camelCase；状态查询参数 `provider/deviceToken` 也一致）。未发现契约破坏。
- tab badge 静音语义：**⚠️ 已排除静音会话**（使用 `unreadUnmuted*`），但单位与 PWA 不同（message count vs conversation count），且缺失 `unreadUnmutedAttentionCount` 提及角标；`appBadgeCount/mainUnread` 未消费（见 r6/r7）。
- `session.invalidated` 线上隐患：**⚠️ 部分修复**。"UI 停留在主界面"的核心隐患已修（`store.sessionInvalidated` → `MainActivity.kt:148-158` 以 `CLEAR_TASK` 回登录页；`AuthActivity.kt:76-84` 新登录清标记；`ChatEngine.kt:419` 幂等守卫），但"清登录态/清数据/清游标"在通知路径上不可靠（Major-1）。

### 2.8 前端/协议一致性交叉核对（RPC vs ticket）

- 未协商 `messageSync` 时：后端只对 sync 客户端停发 legacy 消息事件（`docs/message-sync.md:5-10`），Android 未协商时继续走 legacy 事件与 REST（`ChatEngine.kt:362-409`、`MessageSyncManager.kt:104-108`），兼容路径成立。
- 但**完全没有 ticket 协议回退**（旧 `WsClientMessage/auth` 路径已删除，见 `dfc872b` 中 `ChatEngine.kt` 删除 `WsClientMessage`）。"后端不支持 JSON-RPC"时客户端会无限重试且无实时消息（文档 §8 已声明）。发布时必须保证后端先升级到含 RPC 会话的版本；旧后端 + 新 APK 属不可用组合，需要在灰度/发版流程中锁定。

---

## 3. 问题清单（按严重度）

### Blocker

无。

### Major

**M1（P1）会话失效清理与连接 teardown 的取消竞态 —— 失效清理可能只执行一部分**

- 位置：`ChatEngine.kt:254-262`（通知入 1024 channel）、`:264-274`（唯一消费者）、`:308-333`（`finally` 中 `connection.close(); notifications.close(); consumer.cancel()`）、`:337-355`（消费者调 `handleNotification`）、`:418-430`（`handleInvalidated` 先 `activeConnection?.close()` 再 `runCatching { onSessionInvalidated }`、最后 `store.setSessionInvalidated`）；`AppGraph.kt:105-115`（清理由 5 个 suspend/sync 步骤组成：`stopMessaging` / `pushRegistration.unregister()` / `session.clear()` / `messageSync.reset(clearPersisted=true)` / `conversationWatches.reset()` / `store.clear()`）；`SessionManager.kt:184-190`、`PushRegistration.kt:94-110`（均 suspend）。
- 机理：`handleInvalidated` 在通知消费者协程内运行。它先 `activeConnection.close()` → `closedSignal.complete` → 连接协程进入 `finally` → `connection.close()/notifications.close()/consumer.cancel()`。被 cancel 的正是正在执行 `onSessionInvalidated` 的消费者协程；`session.clear()` 等 suspend 调用在第一个挂起点抛 `CancellationException`，被 `runCatching` 吞掉，后续 `messageSync.reset / conversationWatches.reset / store.clear` 全部跳过。若 server 先 close 再被 teardown 抢先，通知本身也可能整条丢失（此时依赖后续 `open`/`wsTicket` 的 401/1001 路径兜底，才会走完整清理）。
- 期望：`handleInvalidated` 的清理必须在 `withContext(NonCancellable)` 内执行；teardown 在通知消费完成之后再做 `consumer.cancel()`（或先 flush channel 再 cancel）；不要用 `runCatching` 吞掉 `CancellationException`（至少 `rethrow`）。
- 影响：失效后登录态未清（session.clear 被中断）、`store` 保留旧账号数据（重新登录后短暂串号/闪现旧会话）、`chahua_sync` 游标未清；虽然 UI 回登录页可靠（`store.setSessionInvalidated` 是同步写），但"线上隐患已修复"只覆盖了 UI 跳转，未覆盖数据/登录态清理。这是阶段 1（依赖登录态与同步状态）前必须修的。
- 依据：本次审计在本地无法直接复现该时序（无设备集成测试），但从代码路径与 suspend/cancel 语义可确定该竞态存在；`runCatching` 对 `CancellationException` 的吞掉是确定性的（Kotlin `runCatching` 捕获所有 `Throwable`）。

**M2（P1）resume 长时间持锁 → 唯一通知消费者饥饿 → 1024 队列溢出强制重连（大账号同步无法建立）**

- 位置：`MessageSyncManager.kt:320-365`（`resume()` 在**整个**分片循环 + 每次 `caller.call` 响应的等待期间持有 `mutex`）、`:367-381`（`applyBatch` 需要同一把 `mutex`）、`:222-233`（Ready 也需要 `mutex`）；`ChatEngine.kt:249-262`（channel 容量 1024，`trySend` 失败即 `closedSignal.complete(IOException)` 触发断连）、`:264-274`（单消费者 FIFO）。
- 机理：服务端在一次 `messageSync.resume` 控制调用里**先发完该片所有 per-chat 事件，再回 `{}`**（后端 `services/message_sync/driver.rs:116-146`、`rpc_tests.rs:784-803`）。客户端 resume 协程持锁等响应期间，消费者拿不到锁、所有通知堆在 channel；单个 resume 的通知帧数 = 每个 manifest 会话（Batch+Ready）或每个成员（Reset/Revoked），超过 ~1022 帧必然溢出 → 引擎主动断连 → `onDisconnected` → 重连 → 同样的 resume → 再次溢出。循环成立，同步永远停在 `isResumed=false`。
- 触发门槛：≥512 个"有积压会话"或 ≥1024 个成员（首次登录空 manifest 时每个成员一条 `Reset(noBaseline)`，`driver.rs:130-133,139-141`）。普通用户难触发，但**无上限保护**，对重社群用户等价 Blocker；同理会拖慢 resume 期间的心跳/失效通知处理（ping 响应不受影响，但若单次 resume >20s，`ChatEngine.kt:446-467` 的 20s ping 超时会叠加触发断连）。
- 期望：resume 不要把"等待控制响应"与"应用同步通知"互斥；例如：resume 不持锁发请求（用单独串行队列保证顺序）、通知消费不依赖 manager 锁（或 resume 期间把通知先落本地队列）、channel 容量按需上界或按帧数预算控制。
- 影响：部分账号（重社群/首次登录成员多）实时同步不可用，且会高频重连；这不是理论洁癖——`driver.rs` 明确一次性重放整个 manifest。

### Minor

| 编号 | 问题 | 位置 | 影响/建议 |
|---|---|---|---|
| r1 | `session.invalidated` 的"先关闭"判断恒 false（wire 是对象，判断只看字符串） | `RpcConnection.kt:204-212,312-313`；后端 `rpc/events.rs:189-197` | 防御失效；测试 `RpcConnectionTest.kt:306-337` 用手工 hook 自证，未覆盖真实行为。建议按 `params.reason` 解析并让测试走真实 payload。 |
| r2 | page 结果 `at==null 且 page!=null` 未拒绝 | `MessageSyncManager.kt:429-431` vs PWA `message-sync.ts:261-267` | 协议不变量缺失；后端理论不会发，但建议对齐 PWA。 |
| r3 | 同步 delete 不做列表/话题元数据对账 | `MessageSyncManager.kt:393-396` vs PWA `message-sync.ts:242-254` | 聊天列表预览/话题计数在删除后可能陈旧到下次刷新。 |
| r4 | `page()` 先取 caller 再等 resume | `MessageSyncManager.kt:282-286` | 重连窗口内白丢失一次同步页（回退 REST）。 |
| r5 | `cursors` 锁协议不一致（mutex vs synchronized） | `MessageSyncManager.kt:115,376,444-452` | 极小概率 CME 且发生在无 try/catch 的 `launch` 中 → 可能杀进程。统一锁。 |
| r6 | tab 角标单位/维度与 PWA 不同（message vs conversation count），缺提及角标 | `ChatListScreens.kt:159-191` vs PWA `chat-list-store.ts:155-170` | 产品语义差异，需确认；非阻塞。 |
| r7 | `appBadgeCount` / `mainUnread` 未消费 | `RpcModels.kt:196-215`、`ChatStore.kt:74-95,386-397`；`ChatListViewModel.kt:27-28` | 服务端每次发布白算；阶段 1 需接应用图标角标/Main 返回角标。 |
| r8 | `ConversationWatchManager` 跨线程可变状态无锁 | `ConversationWatchManager.kt:41-61,100-137,191-257` | 主线程与引擎 IO 线程并发发布，理论丢发布/重复 requestId；建议加锁或串行化。 |
| r9 | `Revoked` 无 UI 收敛 | `ChatViewModel.kt:137`、`MessageSyncManager.kt:410-419` | 被撤销的会话停留在空聊天页，发送才报错。 |
| r10 | `chatArchiveStateChanged.mutedUntil` 被丢弃 | `ChatEngine.kt:387-389`、`ChatStore.kt:334-338`；模型已有字段 `Models.kt:785-789` | 归档时静音状态可能陈旧，影响 badge 静音判定。 |
| r11 | REST 全量刷新与同步重放并发时话题 replyCount/预览可能重复计数或回退 | `ChatStore.kt:235-246`、`AppGraph.kt:119`、`MessageSyncManager.kt:383-398` | 建议同步增量只维护时间线，列表元数据以服务端绝对值为准（或先 refresh 后 resume 的有序协调）。 |
| r12 | `ChatEngine` 主循环缺少非取消异常兜底 | `ChatEngine.kt:247-335`（仅 catch `CancellationException`） | `messageSync.onAuthenticated` 内 `cursorStore.load` 等若抛非取消异常，会直接杀死 `connectionLoop` 协程且不再重连；建议外层 try/catch + 退避重启。 |

### Nit

| 编号 | 问题 | 位置 | 说明 |
|---|---|---|---|
| n1 | 文档写"心跳 前台 5s / 后台 30s"，代码实际是 30s（仅 `showLatency` 开启时 5s） | `docs/realtime-sync.md:43,50` vs `ChatEngine.kt:69-71,446-449` | 文档与实现不符；功能上 30s 远小于后端 300s stale，可接受。 |
| n2 | 实现者文档 §5 称"置顶等只落类型化快照"，实际 pin 4 种与 `notificationExceptionsCleared` 只广播、`notification` 无消费者 | `docs/realtime-sync.md:105-110` vs `ChatStore.kt:475-526` | 文档需修正。 |
| n3 | `RpcConnection.callNoWait` 无调用方 | `RpcConnection.kt:165-178` | 死代码（或为后续预留）。 |
| n4 | `RpcConnection.close()` 不完成 `handshake` deferred | `RpcConnection.kt:181-187` | 当前无可达路径（open 期间外部拿不到连接引用），但建议防御式 `handshake.completeExceptionally`。 |
| n5 | `ChatEngine.runJob/pingJob` 非 `@Volatile`，且 `start/stop/reconnectNow` 会被主线程与后台线程并发调用 | `ChatEngine.kt:78-79,115-143` | 极小概率双连接循环；建议加锁或 volatile/原子交换。 |

---

## 4. 未覆盖/无法验证的风险

1. **真机与真实后端联调未做**：本次只有 JVM 单测 + `assembleDebug`，没有 instrumentation/端到端。`session.invalidated` 时序、resume 大 manifest、后台 Doze、OkHttp WebSocket 实际分帧等只能靠代码审查推断。
2. **后端 wire 真值只做了静态比对**：未启动 `chahua/backend` 跑 `rpc_tests` 或让 Android 客户端连真实实例。若部署后端版本早于本协议（无 RPC `/ws`），客户端无 ticket 回退，实时功能整体不可用（见 §2.8）；发布顺序必须后端先行。
3. **大账号边界**：resume 帧数上界、1024 channel、512 watchStates 上限、100 条 REST 分页等组合行为未压测（M2 的触发门槛未实测）。
4. **进程被杀/重启**：消息窗口不持久化（`docs/realtime-sync.md:78`），重启后首屏 REST + resume 补增量；`Reset(expired/tooLarge)` 时旧本地窗口不 purge（与 PWA `requiresMessagePurge` 行为一致，因此不算回归），但"本地窗口是否覆盖游标"的证明链在客户端并不存在（PWA 也只是注释层面约束），REST 回退窗口与同步游标并存时的展示一致性未验证。
5. **安全/越权**：`session.open` 用 `/ws/ticket` 的 legacy token（`services/api/ws/mod.rs:11-15`）；后端 generation 校验覆盖（`services/authentication.rs:151-179`），但 RPC 连接不再走 HTTP header 鉴权（`handlers/ws/mod.rs:163-176`），若未来允许 header-only 客户端会不一致——当前 Android 行为正确，记录备查。
6. **可观测性**：`AppLogSink` 目前只把同步协议错误写日志（`MessageSyncManager.kt:454-457,482-489`），没有指标/埋点；阶段 1 排障建议补 resume 帧数、channel 深度、invalidated 清理结果日志。

---

## 5. 构建与测试实测记录（2026-12-02，独立执行）

工具链：Windows PowerShell 5.1 + `powershell.exe -NoProfile -ExecutionPolicy Bypass -File tools/agent-gradle.ps1 <args>`（脚本内含跨 agent 文件锁，未直接调用 `gradlew.bat`）。

| 命令 | 结果 | 说明 |
|---|---|---|
| `:app:testDebugUnitTest`（首次，00:44:58 结束） | **BUILD SUCCESSFUL in 8s**；15 个测试类、**164 tests / 0 failures / 0 errors / 0 skipped** | 编译任务 `UP-TO-DATE`（上一 agent 已编译同一份源码，mtime 核对无更晚改动）；测试任务真实执行，报告 `app/build/test-results/testDebugUnitTest/*.xml` 时间戳与本次一致 |
| `:app:testDebugUnitTest`（复核，00:57:21 结束） | **BUILD SUCCESSFUL in 1m 40s**；同样 164/0/0/0 | 在 HEAD `dfc872b` 干净工作区复核，结论一致 |
| `:app:assembleDebug` | **BUILD SUCCESSFUL in 5m 07s**（39 tasks：18 executed / 21 up-to-date），产出 `app-arm64-v8a/armeabi-v7a/universal/x86/x86_64-debug.apk` | 无编译错误；`stripDebugDebugSymbols` 有常规 "Unable to strip ... packaging as they are" 警告，非失败 |

新增测试规模（`git show --stat dfc872b`）：RPC transport 493 行、MessageSyncManager 597 行、ConversationWatchManager 383 行、ChatStoreRealtime 410 行、RpcProtocol 231 行、TestFakes 76 行，另有 RealtimeEventsTest/MessageModelsTest（commit `abcf840`）。

### 5.3 测试覆盖缺口（高风险未覆盖）

1. **`ChatEngine` 完全无单测**：连接循环、重连退避、`session.invalidated` 处理、心跳、通知队列溢出都是阶段 0 最核心的状态机，却没有任何 JVM 测试；M1/M2 都落在这个盲区。
2. 没有针对"resume 期间通知消费者阻塞/队列溢出"的测试（需可注入的队列或把 channel 抽出来）。
3. `session.invalidated` 清理链路的"取消/不取消"两种时序无测试；`RpcConnectionTest.kt:306-337` 用 hook 手工关闭，未验证 `RpcConnection` 自身的失效前置处理（r1）。
4. 模型/事件解码测试使用**手写 JSON**（如 `RealtimeEventsTest.kt:651+`），没有从后端 `rpc_tests.rs`/OpenRPC schema 生成或抽取 wire fixture；两边字段漂移时测试不会报警（本次人工比对发现 `chatArchiveStateChanged.mutedUntil` 被实现丢弃、`ChatStore` 未处理 `notificationExceptionsCleared`）。
5. `ConversationViews.forTabs` 的合法性（≤32 视图/唯一 key/categories≤4）没有以"后端校验规则"为断言的测试；当前构造正确，但后续加视图容易越界。
6. `ChatViewModel` 的同步页 → REST 回退顺序、`Reset(requiresWindowReload)` 触发 `loadMessages` 无测试（Android 侧 `viewModel` 单测缺失，可考虑 Robolectric 或抽纯函数）。
7. 中断/恢复（进程重启、账号切换、换服务器）只有 Manager 级单测，无跨模块（Service + AppGraph + engine）联调测试。

---

## 6. 已提交代码 vs 工作区未提交内容的说明

- 审计启动时（约 00:43:50）工作区存在：5 个已修改生产文件（`ChatEngine.kt`、`ChatStore.kt`、`realtime/ConversationWatchManager.kt`、`realtime/MessageSyncManager.kt`、`realtime/RpcConnection.kt`）、6 个未跟踪测试文件、`docs/realtime-sync.md`。
- **审计进行中（00:45:37），lead 将上述内容全部提交为 `dfc872b`**（提交信息 `test(realtime): cover RPC transport, message sync, unread watches`，同时含 `page` 会话匹配修复、引擎生命周期串行化、有界通知队列等生产修正）。自此工作区 `git status --porcelain` 为空。
- 因此本报告结论针对 **HEAD `dfc872b`（已全部提交）**，不存在评审时仍未提交的生产代码。为确认构建/测试结果对应 HEAD 内容：所有源码 mtime 均早于测试执行时间（无文件在测试后修改），且提交后复核运行 `:app:testDebugUnitTest` 仍 164/0/0/0。
- 分支相对基线 `1636a4f` 的提交：`549d5cb`（JSON-RPC 协议地基）、`abcf840`（切换 RPC 会话 + 同步/未读管理）、`dfc872b`（测试 + 文档 + 上述修正）。另含构建基础设施 `tools/agent-gradle.ps1`、`.gitignore` 的 agent 锁忽略项（不影响 APK 产物）。

---

## 7. 阶段 1 衔接建议（按优先级）

1. **先修 M1/M2**（进入阶段 1 的前置条件）：
   - M1：`handleInvalidated` 清理整体包 `withContext(NonCancellable)`；通知消费者改为"先处理完已入队通知再 cancel"；`onSessionInvalidated` 内部去掉会吞 `CancellationException` 的 `runCatching`（或 `catch` 后 `rethrow`）。
   - M2：把 resume 的"发送控制请求"与"应用同步通知"解耦（resume 不长期持 manager 锁，如独立串行发送队列 + 通知侧本地待应用队列），或把通知 channel 容量/背压与一次 resume 的帧数上界解耦；补"resume 期间通知可处理"的回归测试。
2. **补 ChatEngine 测试**（可用接口注入 `RpcCaller`/队列/时钟）：重连退避、1001/invalidated、unavailable、心跳 stale、队列溢出、清理执行顺序。
3. **Badge 阶段 1 接线**：确认 tab 角标单位（message vs conversation count）、补 `unreadUnmutedAttentionCount` 提及角标、接 `appBadgeCount`（应用图标）/`mainUnread`（Main 返回角标）、`chatArchiveStateChanged.mutedUntil` 回写；归档列表行未读刷新。
4. **会话内同步收敛**：`Revoked` 关闭/提示会话页；同步 delete/update 对会话列表预览与话题计数做对账；`Reset(expired/tooLarge)` 的窗口 purge 策略与 PWA 对齐确认。
5. **可观测性与压测**：resume 帧数/耗时、channel 深度、invalidated 清理完成标记；大 manifest（500+ 会话）与 1000+ 成员账号的联调压测。
6. **兼容性发版纪律**：先升级后端（RPC `/ws` + watch 方法）再灰度客户端；保留"后端不支持 RPC"的明确用户提示（当前无限重试无引导）。
7. 顺带清理 Nit（心跳文档、死代码、`RpcConnection.close` 的 handshake 兜底、`runJob/pingJob` 并发可见性）。

---

## 8. 修复跟踪（lead，2026-12-02）

审计结论为「条件通过（Accept with Major fixes）」。两个 Major 与其余关键 Minor 已在审计后修复，并用真实后端 + MuMu 模拟器（Android 12）做了端到端冒烟验证。

### 8.1 Major 修复

| 编号 | 问题 | 修复 |
|---|---|---|
| M1 | `handleInvalidated` 在通知消费者协程内先关连接，suspend 清理会被 `consumer.cancel()` 打断且被 `runCatching` 吞掉 → 登录态/数据/游标只清一部分；`RpcConnection` 对 `session.invalidated` 的内部关闭判断恒 false（死代码） | `ChatEngine.handleInvalidated` 先把 `onSessionInvalidated` 包进 `withContext(NonCancellable)` 执行完清理，再关闭连接/写失效标记；删除 `RpcConnection` 中失效前置关闭的死代码，契约改为只转发通知、由引擎关闭（测试已锁定） |
| M2 | `resume` 在整段网络调用期间持 mutex，同步通知需要同一把锁；>1024 per-chat 帧时撑爆引擎通知队列 → 强制重连循环；大账号可能永远建不起同步 | `resume` 改为只在「快照 manifest」和「提交最终状态」时短暂加锁，网络调用期间不持锁；通知消费与 resume 可并行。新增单测 `resumeSuspendedOnNetworkCallStillConsumesNotifications`（旧实现下超时失败）。引擎通知队列保持 1024 有界并在溢出时主动重连 |

### 8.2 其他修复与对齐

- `messageSyncPageResult`：`page != null` 时要求 `at` 非空且等于已安装游标（与 PWA 一致），`page == null` 视为合法空结果；新增/校准 3 个 page 用例。
- `cursors` 改为 `ConcurrentHashMap`，消除 mutex 与 `synchronized` 混用导致的潜在 CME（resume 清单顺序不再依赖插入序，测试改为顺序无关断言）。
- `chatArchiveStateChanged.mutedUntil` 不再丢弃；同步 replay 不再本地 +1 话题 `replyCount`（由服务端绝对投影响应；legacy 路径保持 +1），避免重连后回复数重复计数。
- `session.invalidated` 通知不依赖服务端立刻 close 也能工作（引擎主动收尾）。

### 8.3 端到端冒烟（真实后端 + MuMu 模拟器，本地 PostgreSQL 种子库）

1. 本机后端（当前主力 HEAD，含 RPC + messageSync）跑在 3000；Android debug 包通过开发会话 JWT 登录 UID 1（种子用户/8 群/3 DM）。
2. 后端 metrics 证实客户端走了新协议：`api_request_duration_seconds_count{api="messageSync.resume",transport="rpc"} 1`、`conversations.watchUnread/watchStates,transport=rpc`、`messageSync.page,transport=rpc`；`ws_connections_total=1/2`。
3. **实时 + 服务端未读**：UID 2 通过 REST 发 DM 消息，列表页 1.5s 内出现预览与未读角标（全部=1、好友=1，来自 watchUnread/watchStates，非本地 sumOf）；打开会话后 `messageSync.page` RPC 命中。
4. **断线补增量**：断开模拟器网络 → UID 2 再发一条 → 恢复网络；客户端重连（`messageSync.resume` 计数 2）并把离线期间的消息补进已打开会话，顺序正确、无重复。
5. **会话失效**：DB bump UID 1 token generation + 重启后端 → 客户端被 1001/401 拒绝；App 自动清空 `auth_key/me_json`、从会话页返回登录页（实测 UI 显示登录表单），不再停留在 401 主界面。

> 说明：端到端验证在 MuMu 模拟器上的 debug 包完成，结束后已恢复模拟器原有 release 应用（v1.5.0）及其数据；后端改动仅限本机种子库，生产数据未触碰。

### 8.4 仍保留到后续阶段

- 第二章的 12 个 Minor/5 个 Nit 中，与阶段 1 功能耦合的仍延后：`Revoked` 的会话页收敛、同步 delete 的列表/话题对账、`appBadgeCount/mainUnread` 消费、tab 角标单位（message vs conversation count）、提及角标、`ChatEngine` 专项单测、后端 wire fixture 自动化对照。
