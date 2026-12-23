# 阶段 1：消息能力（转发 / 多选 / 链接预览 / 已读回执 / 系统消息 / 剧透与代码块）

本文记录阶段 1 的实现边界。协议真值源仍是后端仓库
（`backend/src/dto/messages.rs`、`backend/src/handlers/chats/messages.rs`、
`backend/src/rpc/methods/messages.rs`、`backend/src/dto/link_previews.rs`），
本仓库只做客户端接入，未修改后端。

对照 `chahua/pwa` 的功能清单，本阶段落地的是审计里的 A1–A13、A16、A17 与
「阶段 1：消息能力」的 6 组功能。阶段 0 已完成的同步层（`messageSync.*`、
`conversations.watchUnread/watchStates`、`session.invalidated`）是这些功能的前置条件。

## 1. 新增协议能力

| 能力 | 通道 | 实现位置 |
|---|---|---|
| 单条转发 | `POST /chats/{dest}/messages/{messageId}/forward` | `ChatApi.forwardMessage` / `ChatEngine.forward` |
| 合并转发（2–100 条） | `POST /chats/{dest}/messages/forward` | `ChatApi.forwardMessages` |
| 转发记录 | `GET /chats/{cid}/messages/{mid}/forwarded-messages` | `ChatApi.forwardedMessages` |
| 转发里的转发 | `GET /chats/{cid}/messages/{mid}/forwarded-bundles/{bid}/messages` | `ChatApi.forwardedBundleMessages` |
| 批量撤回（1–100 条） | `POST /chats/{cid}/messages/bulk-delete` | `ChatApi.bulkDeleteMessages` |
| 链接预览草稿 | RPC `messages.previewLinks` | `ChatEngine.previewLinks` |
| DM 已读回执 | `GET /chats/{cid}/read-receipt` + `readReceiptChanged` 事件 | 阶段 0 已接入，本阶段消费 |

`messages.previewLinks` **只存在于 RPC 方法表**，没有对应的 REST 端点，因此
`ChatEngine` 新增了 `rpcCall(method, params)` 这一层薄封装：未连接 / 超时 / 报错时
返回 null，调用方按「能力不可用」降级（不阻塞输入与发送）。

## 2. 消息渲染

### 2.1 剧透 `||文字||`

- 解析器（`ChatMarkdown`）新增 `MdStyle.SPOILER`：`||` 成对，单竖线保持字面量，
  与 Web 端规则一致（只按「与标记相邻的字符是否为空白」判定开闭，可以与文字直接相邻）。
- 渲染层（`MessageBody`）默认用与正文同色的底色把这段完全遮住，点击揭示，
  再点一下重新遮住；揭示后保留一层很淡的底色作为「这里本来是剧透」的提示。
- 剧透内部仍可嵌套粗体、链接等行内样式；代码区域里的 `||` 保持字面量。

### 2.2 代码块卡片

- 解析器记录每个围栏代码块的字符区间与语言（围栏 info 串的第一个词，如 ` ```kotlin `）。
- 正文被代码块切成若干段，每段单独布局；代码块画成独立卡片：
  - 顶栏左侧语言标签（没有语言时显示「代码」/「code」），右侧复制按钮；
  - 复制只复制块内代码，不含围栏与语言标签；
  - 正文等宽字体、可横向滚动。
- 由于正文分段，链接 / 剧透的命中测试会把坐标换算回整条消息的字符偏移，
  长按仍然落到外层气泡的消息菜单。

### 2.3 系统消息

- 服务端存的是英文展示文本，客户端按稳定字段 `systemKind` 输出译文
  （`ui/common/SystemMessages.kt`）：加入 / 退出 / 邀请加入 / 移出 / 置顶 / 取消置顶 /
  话题内置顶 / 话题内取消置顶 / 接受好友请求。
- 被操作者名字从英文原文里裁剪（与 Web 端 `system-message.ts` 相同规则），
  渲染为「发送者 + 译文」的一行居中文本。
- 点击整行：优先跳到 `systemLinks.messageId` 指向的消息，其次打开 `systemLinks.uid`
  对应用户的资料页（Web 端是分别点击名字/消息，Android 上收敛为整行点击）。
- 会话列表预览同样本地化（`messagePreviewWithSender`）。

### 2.4 邀请卡片与占位消息

- `messageType == "invite"`：正文是邀请码或邀请链接，卡片按码取
  `GET /invites/invite?inviteCode=` 展示群名 / 简介 / 过期与撤销状态；
  点击进入邀请页并预填邀请码（不自动入群）。
- `messageType == "placeholder"` + `message ∈ {pendingAudio, nestedForward}`：
  本地化为「[待转码语音]」/「[聊天记录]」，不可播放、不可展开。

### 2.5 转发来源与聊天记录卡片

- `forwardedFrom != null`：气泡顶部一行「转发自 X」。
- `messageType == "forwarded"`：卡片展示「聊天记录 + 总条数 + 前 3 条摘要」，
  点击进入只读的转发记录页（`ForwardedRecordsActivity`），
  支持从消息束（`forwardedBundleId`）继续展开「转发里的转发」。

### 2.6 长消息折叠（chahua-android#99）

- 折叠判定按**渲染行数**，不按字符数：正文先经 Markdown（含提及、链接、剧透）渲染，
  再用 `TextMeasurer` 按气泡当前可用宽度实测每段行数；代码块内部不换行（横向滚动），
  行数按换行符算并加一行标题栏。超过 `MessageFold.ROWS = 30` 行才折叠。
  于是「短文本 + 一堆换行」「大代码块」也会折叠，刚好排得下的长文本不会；
  字号缩放（`FontSizeOption`）改变的是正文样式，实测行数自然跟着变。
- 逻辑在 `ui/chat/components/MessageFold.kt`（分段 + 行预算，纯函数，有单测），
  测量与绘制在 `MessageBody`。折叠时只画前 30 行，气泡底部给「展开 / 收起」
  （`chat_message_fold_more` / `chat_message_fold_less`）：它是气泡 chrome，
  独立可点，不抢正文的链接 / 剧透命中，也不影响长按菜单与多选。
- 折叠只影响绘制：`MessageDto.message` 始终是全文，复制、转发、编辑、引用都用全文。
- 展开状态按 **message id** 存在 `ChatScreen`（`expandedTextIds`），不放进气泡内：
  `LazyColumn` 复用行时不会把上一条消息的展开态串到别条；`remember(threadMode)`
  让状态在离开会话或切换话题时自然清空。
- 跳转（深链 / 引用 / 置顶 / 提及与表态）与高亮会先展开目标消息，
  等一帧重新测量行高再滚动，命中落在折叠区下方也能看到。
- 不折叠：撤回与删除（`mergeChatItems` 直接过滤）、系统消息、邀请卡片、聊天记录卡片、
  占位消息，以及还没发出去的待发气泡（`PendingBubble`，正文还不完整）。
  收藏消息页与转发记录页不复用 `MessageBody`，保持紧凑，不给展开入口。
- 行数上限 30 与 PWA（chahua#683）、Apple（chahua-apple#67）共用同一规则；
  输入框按 UTF-8 字节数预检属于后端 cap（chahua#682），不在折叠这批里做。

### 2.7 编辑标记

- 服务端的 `MessageResponse` 只给 `isEdited` 布尔（后端由 `updated_at.is_some()` 计算），
  没有编辑时间字段，所以气泡时间行只在时间前加一个「已编辑」标签，不追编辑时刻；
- 撤回 / 删除的消息不显示该标签；待发气泡没有编辑概念，也不会出现；
- 标签与时间同字号同颜色（`labelSmall` / 10sp），不额外占一行，长按菜单与多选不受影响。

## 3. 链接预览

三条链路都接通了，缺一条预览就出不来：

1. **草稿自动预览**：输入停顿 500ms 后按 `LinkPreviewUrls.extract` 取最多 3 条候选
   URL（规则与后端 `validate_url` 对齐：https、域名、无账号密码 / 端口 / IP），
   走 `messages.previewLinks` 取标题 / 描述 / 配图；输入区上方的胶囊可逐条开启或关闭预览。
2. **发送时提交意图**：`CreateMessageBody.metadata.linkPreviews`
   （`status = enabled | disabled`）。若后端认为 URL 与正文不匹配会 400，
   `ChatEngine.sendMessage` 会去掉 metadata 重试一次，保证消息不丢。
3. **气泡与其他位置的渲染**：气泡内最多 3 张卡片（`ready` 显示图 / 标题 / 描述 / 域名，
   `pending` 显示加载态，`disabled` 显示「已关闭预览」）；会话列表用 `[分享]标题`
   代替裸 URL（`ui/common/LinkSummary.kt`，规则同 Web 端 `link-summary.ts`）。

## 4. 已读回执

- 进入 DM 会话时取 `GET /chats/{cid}/read-receipt`，之后由 `readReceiptChanged`
  事件触发 REST 刷新（阶段 0 已接线）；群聊不显示回执。
- 气泡时间行：自己发出的消息在 DM 里显示单勾 / 双勾（`message.id <= 对端已读游标`），
  双勾用主色并带无障碍描述。
- 回执只是**展示**：不改变未读计数（未读仍以 `watchStates` 的 `lastReadMessageId` 为准）。

## 5. 转发

```
消息菜单「转发」/ 多选工具栏「转发」
   └─ ChatViewModel.startForward(sources)
        └─ ChatStore.pendingForward（跨页面存活）
             ├─ 目标 = 当前会话/话题 → 输入区上方「待转发」横幅（可填写附言）
             └─ 目标 = 其他会话 → 打开目标 ChatActivity，横幅同样出现
   └─ 发送：先发附言（若有），再转发来源消息
        ├─ 1 条 → 单条转发端点（保留原消息类型 + 转发来源）
        └─ ≥2 条 → 合并转发端点（2–100 条，生成聊天记录消息）
```

- 系统消息与邀请消息不能转发（客户端菜单不出现，服务端也会拒绝）。
- 服务端要求确认占位替换时返回 400：客户端按错误文案识别「未转码语音」与
  「嵌套聊天记录」，弹确认框后带 `allowPlaceholders = true` 重试同一批消息；
  附言只发一次，重试不会重复。
- 目标选择器列出已加载会话并支持按名称过滤；选完目标若不在当前会话，
  直接打开目标会话（横幅保持），与 Web 端「跳转后确认」的交互一致。

## 6. 多选与批量撤回

- 消息菜单「多选」进入多选模式（同时选中该条）；点击气泡切换选中，
  长按 = 「选择到这里」（在锚点到目标之间按可选中消息扩选，跳过系统消息）。
- 顶栏显示已选条数，提供转发与撤回；一次最多 100 条（与后端上限一致），
  超出时给提示并保留原选区。
- 撤回前确认（DM / 群聊文案不同）；成功后本地移除消息，`complete=false` 时补拉一次窗口。

## 7. 菜单项与权限

顺序对齐 PWA：`＋1（Android 自有设置项）/ 回复 / 话题 / 复制 / 转发 / 编辑 / 收藏 /
贴纸收藏 / 多选 / 表态 / 链接 / 置顶 / 撤回`。

- 私聊双方都能置顶（`canPin = 群管理员 || DM`），修复了原来只认 `isAdmin` 的问题。
- 「链接」（复制消息永久链接）在私聊与邀请消息上不出现（与 Web 端一致）。

## 8. 失败与降级

| 场景 | 行为 |
|---|---|
| RPC 未连接时打开草稿链接 | 不显示预览胶囊；发送仍提交 `enabled` 意图，由服务端抓取 |
| 后端拒绝 linkPreviews（URL 不匹配） | 去掉 metadata 重发一次，消息照常发出 |
| 转发被要求占位确认 | 弹确认框；继续则带 `allowPlaceholders` 重试，取消则保留待转发状态 |
| 转发记录不可达 / 被撤回 | 只读页显示「聊天记录已无法访问」 |
| 批量撤回部分失败 | 服务端语义：已撤回视为成功；客户端按返回结果清理并提示 |
| 邀请码无效 / 过期 | 卡片显示对应状态，点击仍进入邀请页手工输入 |

## 9. 测试

JVM 单测（`app/src/test/java/net/paigu/chahua/`）：

- `ui/common/markdown/ChatMarkdownTest`：剧透配对（相邻文字、嵌套粗体、单竖线、
  未闭合、代码内保持字面量）、围栏代码块的语言与区间。
- `data/LinkPreviewUrlsTest`：URL 抽取 / 去重 / 上限 / 尾部标点 / 与后端一致的拒绝规则、
  `enabled|disabled` 元数据。
- `data/models/MessageModelsTest`：转发请求体、批量撤回请求体、转发记录反序列化
  （含嵌套消息束）、本地合并转发摘要、可转发/可多选判定、占位消息判定、
  发送元数据序列化。
- `ui/common/LinkSummaryTest`：`[分享]标题` 的成立条件（单链接、单预览、ready、URL 匹配）。
- `ui/common/SystemMessagesTest`：系统消息里被操作者名字的裁剪规则。

构建：`./gradlew :app:testDebugUnitTest`（CI 见 `.github/workflows/android.yml`）。

## 10. 已知限制（留给后续阶段）

- 多选顶栏只有「转发 / 撤回」，Web 端还有批量操作的其他入口；系统消息不支持长按菜单。
- 转发目标选择器目前只列会话（主时间线），不能直接把一批消息转发进某个话题；
  在话题里发起的转发默认目标仍是当前会话的主时间线或当前话题（取决于发起位置）。
- 已读回执只做 DM 主时间线的展示；话题作用域的回执会覆盖同一会话的缓存值
  （`ChatStore.readReceipts` 以 chatId 为 key），阶段 2 引入 `presence` / 标题状态行时一并整理。
- 草稿链接预览不做「本地缩略图」，`pending` 状态只显示加载行，最终由消息增量同步
  把 `ready` 结果推回气泡。
- 消息菜单未接入「保存为贴纸」「建群/发名片」等 Web 端后续能力。
