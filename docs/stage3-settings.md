# 阶段 3：设置 / 隐私 / 通知 / 贴纸（+ 系统消息、更新日志、开发者日志、消息缓存）

本文记录阶段 3 的实现边界。协议真值源（后端）：

- 隐私：`backend/src/handlers/friends.rs`（全局策略在 `/me/presence-settings`、
  `/me/read-receipt-settings`、`/me/privacy-exceptions`；单个好友的覆盖值在
  `/friends/{uid}/presence-settings`、`/friends/{uid}/read-receipt-settings`。
  注意 `/friends/me/...` 会被路由当成 `{uid}` 解析而 400，不要用）；
- 拉黑：`backend/src/handlers/blocks.rs`；
- 通知：`backend/src/handlers/notification_preferences.rs`（`/users/me/notification-settings`、
  `/users/me/notification-exceptions`）、`backend/src/handlers/groups.rs`
  （`PUT /group/{chat_id}/notification-setting`）；
- 聊天偏好：`backend/src/handlers/users.rs`（`PUT /users/me/chat-settings`）；
- 贴纸：`backend/src/handlers/stickers.rs`（`GET/POST/PATCH/DELETE /stickers/packs`）、
  RPC `stickers.createFromMessage`。

对照审计：阶段 3 的 16–20 组功能 +「系统消息点击」「更新日志 Markdown」「开发者日志」
「消息本地缓存」四项增补。

## 1. 隐私（16）

实现：`ui/main/PrivacyViewModel.kt`、`ui/main/SettingsPrivacyScreens.kt`、`ui/main/ChatMuteDialog.kt`。

隐私子页与 PWA 的隐私子页（`pwa/src/app/settings` 下的 `privacy-settings` /
`blocked-users` / `friend-verification-settings` / `presence-settings` /
`read-receipt-settings` / `privacy-exceptions`）保持行为一致：

- **隐私首页**四行摘要全部消费服务端绝对设置：拉黑人数、好友验证模式、
  在线状态可见性 + 例外数、已读回执开关 + 例外数。每行独立加载：加载中显示
  spinner，失败显示「加载失败，点击重试」，点击只重试这一行、不跳转。
- **拉黑列表**：解除拉黑后就地移除并 Toast 结果；点击行/头像打开与聊天内一致的资料弹窗。
- **好友验证**：非「回答问题」模式选中即保存，问题模式由顶栏「保存」提交并在成功后返回；
  保存失败回滚草稿并提示「保存失败，请重试」；有未保存修改时返回先二次确认。
- **在线状态 / 已读回执**：在线状态用三个带图标的单选（所有人 / 我的好友 / 不允许任何人），
  已读回执用单个开关（开启 = 私聊可见）。两者都在卡片底部显示保存中 / 保存失败可重试 /
  已保存；写入后立刻刷新在线快照（`PresenceManager.refresh()`），已读回执变化会清空
  `ChatStore` 缓存的 DM 已读游标，进会话时重新拉取。
- **隐私例外**：按好友覆盖（始终分享 / 始终隐藏 / 移除后回落到 `inherit`），
  点行或从选择器挑好友后弹单选，未选不能保存；保存失败就地提示且选择器保持打开；
  清空例外前二次确认。在线状态例外变化会刷新 presence 快照，已读回执例外
  由服务端逐 DM 发 `readReceiptChanged` 失效。
- 文案与 PWA 的 `zh-CN` / `zh-TW` / `en` 三套语言包对齐，改文案时两边一起改。

测试：`ui/main/PrivacySettingsStateTest` 覆盖好友验证的脏检查（模式 / 问题文本）与
1–100 字的问题长度规则。构建：`./gradlew :app:testDebugUnitTest`。

## 2. 通知分类与临时静音（17）

实现：`ui/main/NotificationSettingsViewModel.kt`、`ui/main/SettingsNotificationCategoryScreens.kt`、
`ui/main/ChatMuteDialog.kt`。

- 通知页新增「聊天通知」分区：私聊/群聊两行摘要 = 账号默认开关 + 服务端例外总数；
  例外数取分页响应的 `totalCount`，不是已加载行数。
- 分类页支持分页（`nextCursor`）、会话级模式修改、恢复默认（写 `inherit`）、清空全部。
- 会话通知模式选择器与群资料页共用，选项按状态裁剪（已永久静音不再提供临时静音；
  当前模式相同的永久选项隐藏），提供 1h / 8h / 1d / 7d 四档临时静音；
  选中即写入 `PUT /group/{chatId}/notification-setting` 并同步会话列表静音态。

## 3. 账号级聊天偏好（18）

实现：`ui/main/ChatSettingsViewModel.kt`、`ui/main/SettingsChatScreens.kt`。

- 「未读数按消息条数计算」：关闭按会话数（默认），开启按消息数；
- 「显示成员进出群消息」：关闭后群里不显示成员加入/退出系统消息；
- 两项都存服务端并在多设备同步；每次进入页面重新取 `GET /users/me`，
  保存后回写会话快照（`SessionManager.setMe`）。

## 4. 高级页与诊断复制（19）

实现：`ui/main/SettingsAdvancedScreens.kt`、`data/Diagnostics.kt`。

- 「出错时记录诊断信息」：请求失败时由 `ErrorLoggingInterceptor` 把一份脱敏诊断
  写入应用日志（可在开发者菜单的日志查看器里复制）；
- 「复制诊断信息」：版本、设备、Android 版本、服务器 host、uid、认证方式、
  连接状态、延迟、日志等级、推送方式/FCM 状态、最近错误；
  **不含** JWT、FCM 令牌、消息内容或好友关系，服务器地址截断到 host。

## 5. 贴纸（20）

实现：`ui/main/StickerDiscoveryViewModel.kt`、`ui/main/SettingsStickerDiscoveryScreens.kt`、
`ui/main/StickersViewModel.kt`、`ui/chat/SaveAsStickerDialog.kt`。

- **发现页**：搜索（300ms 防抖）、热门/最多订阅、分页、订阅、新建贴纸包；
  只展示公开且非空的贴纸包，空态按「是否在搜索」区分文案。
- **可见性**：包主可在详情页改为公开/私有，切换前二次确认（私有会从发现页消失）；
- **删除贴纸包**：红色警告说明订阅者也会失去贴纸包，确认后删除；
- **拖拽重排**：设置列表长按拖动排序，落点按「被拖行中心最近的行」计算；
  只给被移动的包算新的 `lastUsedOn`（相邻中点 / ±10000 / 当前时间），
  与 PWA 的排序语义一致，失败时重新拉列表回滚；
- **从消息存为贴纸**：图片消息菜单新增入口，选择已有贴纸包或新建，
  通过实时通道 `stickers.createFromMessage` 复用附件原图（未连接时提示稍后重试）。

## 6. 系统消息点击（增补）

实现：`ui/common/SystemMessages.kt`（`systemMessageClickTarget`）、
`ui/chat/components/MessageContent.kt`、`ui/chat/ChatActivity.kt`。

- 有 `messageId` → 跳到被置顶的消息；有 `uid` → 打开该用户资料页；
- 入群/退群/接受好友请求没有独立 `uid`，用发送者兜底（点击「xxx 加入了群聊」
  打开加入人的主页，与点头像一致）；
- 目标用户只带 uid 时，用已加载消息的发送者与 DM 对端补全昵称/头像；
- 无法定位对象时不响应点击。

## 7. 更新日志（增补）

实现：`ui/common/markdown/ChangelogMarkdown.kt`、`ui/main/ChangelogDialog.kt`。

- 块级解析：标题 / 段落 / 列表（有序保留序号）/ 引用 / 围栏代码块 / 分割线 / 图片；
- 行内样式复用聊天 Markdown 解析器（粗体/斜体/删除线/行内代码/链接样式）；
- 图片按宽度自适应、限高 240dp，带 alt 文案；
- 内容区限高滚动；开机检查更新与设置页检查更新共用同一弹窗。

## 8. 开发者日志与网络日志（增补）

实现：`data/AppLog.kt`、`data/NetworkLog.kt`、`data/LogExport.kt`、
`ui/main/LogViewerViewModel.kt`、`ui/main/SettingsLogScreens.kt`。

- **应用日志**：`AppLog` 在写 Logcat 的同时维护 2000 条内存环形缓冲，
  按当前日志等级过滤；查看器支持等级筛选、关键字搜索、复制、清空。
- **网络日志**：`NetworkLoggingInterceptor` 记录 API 请求的方法、脱敏 URL、
  状态码、耗时、请求/响应字节数；失败响应保留 ≤1KB 片段。
  查询串中的 `token/ticket/jwt/auth/password/secret/code` 值替换为 `***`。
  图片/视频请求不经过该拦截器，避免媒体流刷满缓冲。
- 两个查看器都只保留内存副本，重启即清空。

## 9. 消息本地缓存（增补）

实现：`data/local/MessageCacheStore.kt`、`core/AppGraph.kt`、`ui/chat/ChatViewModel.kt`。

- 目录按「服务器 host + 账号 uid」隔离，文件名是 `chatId|threadId` 的 SHA-1；
- 每个会话保留最近 200 条已确认消息，每个账号最多 120 个时间线文件（按写入时间淘汰）；
- 写入使用临时文件 + rename，损坏/版本不符的文件直接删除；
- 进入会话先读缓存并只在 store 时间线为空时写入（网络先返回时不会被旧缓存覆盖），
  消息变化 800ms 防抖落盘；
- 退出登录（仅清本账号）、切换服务器、设置里「清除缓存」时同步清理。

## 10. 测试

- `ui/common/SystemMessagesTest`：点击目标优先级（消息 > uid > 发送者）、未知类型不可点。
- `ui/common/markdown/ChangelogMarkdownTest`：标题/列表/有序列表/代码块/图片提取/
  段落合并/引用/HTML 注释。
- `data/NetworkLogTest`：URL 脱敏（大小写、无 `=` 的段）、日志与网络日志导出格式。
- `data/local/MessageCacheStoreTest`：读写、账号隔离、损坏文件丢弃、空列表删文件、
  话题与主时间线分离。
- `ui/main/PrivacySettingsStateTest`：好友验证的脏检查与问题长度规则。
- 构建：`./gradlew :app:testDebugUnitTest`。

## 11. 已知限制

- 隐私设置只在已登录且后端为对应版本时可用；旧后端接口缺失时对应行显示加载失败。
- 临时静音选择器的勾选回显按「剩余时长最接近的档位」推断，服务端不返回原始模式。
- 贴纸发现页的「新建贴纸包」默认公开；需要私有请在包详情里切换。
- 网络日志不记录请求体；如需完整请求体请使用调试构建的 Logcat。
- 消息缓存不包含待发队列、未读游标与置顶信息：它们仍以服务端与实时同步为准。
