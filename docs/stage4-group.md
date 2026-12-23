# 阶段 4：群管理 / 成员 / 话题 / 邀请 / 好友

协议真值源（后端）：

- 发言权限：`backend/src/services/speaking.rs`、`backend/src/handlers/groups.rs`
  （`PUT /group/{chat_id}/speaking-mode`）、`backend/src/handlers/members.rs`
  （`PUT /group/{chat_id}/members/{uid}/speaking-mode`）；
- 成员变动消息可见范围：`PATCH /group/{chat_id}` 的 `membershipMessageVisibility` 字段；
- 成员管理：`POST/PATCH/DELETE /group/{chat_id}/members[/{uid}]`；
- 群内话题：`GET /chats/{chat_id}/threads`、`GET /chats/{chat_id}/threads/{root}/participants`；
- 邀请：`POST /invites`（`generic` / `targeted` / `membership` + `expiresAt`）、
  `POST /invites/send`；
- 好友：`DELETE /friends/{uid}`、`GET /friends/{uid}`。

## 1. 发言权限（群级 + 成员级 + 输入区联动）

实现：`ui/group/GroupAdminScreens.kt`、`ui/group/GroupInfoViewModel.kt`、
`ui/chat/ChatViewModel.kt`、`ui/chat/ChatModels.kt`、`ui/chat/ChatActivity.kt`。

- 群资料快照带 `speakingMode` / `mySpeakingMode` / `effectiveSpeakingMode` / `myRole`，
  群管理页的四档顺序与服务端枚举严格程度一致：不限制 → 仅话题 → 仅回复 → 禁止；
- 成员级限制在成员页「⋯」里设置；设为管理员会由服务端清除个人限制并回写成员行；
- 合并规则与服务端 `effective_mode` 同口径：管理员豁免，其余取更严格的一档；
- 输入区联动：主聊天在 `threadsOnly` 及以上改用受限占位文案并直接不发请求；
  话题内回复只在 `readOnly` 时拦；
- 实时事件 `groupSpeakingModeChanged` / `memberSpeakingModeChanged` 到达即刷新有效模式；
- 服务端 403 `speakingRestricted` 会被翻译成对应档位的说明，而不是原始 JSON。

## 2. 成员变动消息可见范围

- 群管理页单选：全体成员可见 / 仅管理员可见 / 所有人不可见；
- 服务端只把它用作读取、实时扇出与未读统计的过滤条件，消息本身始终落库，
  因此本地只回写群资料快照，不自行删除已加载的系统消息；
- 事件 `membershipMessagePolicyChanged` 不带快照，收到后按需重新取群资料。

## 3. 成员管理

- 成员行「⋯」（仅管理员、且不是自己）：个人发言限制、设为/解除管理员、移除出群；
- 移除时可选「保留历史消息 / 删除最近 24 小时 / 删除全部消息」，
  对应 `DELETE ...?deleteMessages=last24h|all`；
- 自己退群仍走原来的确认流程；DM 的「退出」改为解除好友（服务端没有删 DM 接口，
  解除后 DM 变只读、历史保留）。

## 4. 群内话题与参与者

实现：`ui/group/GroupThreadsScreens.kt`。

- 群内话题列表消费 `GET /chats/{chatId}/threads`，返回的是**话题根消息**，
  按根消息 ID 排序，因此只展示正文、回复数与参与者入口；
- 点一行进入该话题会话（`ChatActivity.createThreadIntent`）；
- 参与者弹窗按 uid 升序分页（`nextCursor` 是数字 uid），点行打开用户资料。

## 5. 邀请条件与有效期

实现：`ui/group/GroupInviteAdminScreens.kt`。

- 类型：通用 / 指定用户（从群成员里选）/ 需先加入其它群（从我所在的群里选）；
- 有效期：1 天 / 7 天 / 30 天 / 永久 / 自定义天数。服务端只认 `expiresAt`（RFC3339），
  所有档位都在客户端换算；
- 创建后可直接「发送到会话」，走 `POST /invites/send`（来源群必须是当前管理的群），
  成功后会话里收到 `messageType = "invite"` 的消息；
- 邀请链接用页面域生成：`https://chahua.app/chats/join/{code}`。

## 6. 好友与资料页操作

实现：`ui/common/UserProfileDialog.kt`、`data/ChatApi.kt`。

- 资料页拉 `GET /friends/{uid}` 关系壳后按状态裁剪操作：
  解除好友（仅好友关系存在时）、拉黑 / 解除拉黑（对方拉黑我时不显示拉黑）；
- 两个操作都要二次确认；成功后重新拉关系壳，不关闭弹窗；
- 解除好友不会删除 DM 会话，只会让它变成只读（服务端语义）。

## 7. 测试与已知限制

- 构建：`./gradlew :app:testDebugUnitTest`（248 项通过）；
- 群管理页对非管理员整页只读，但入口本身只对管理员显示，隐藏了只读分支；
- 「需先加入其它群」的群列表取 `GET /group`（我所在的群），不含当前群；
- 邀请的有效期展示按本地时区格式到分钟，服务端返回的是 UTC 时间；
- 成员变动消息的可见性变化不会主动清理已渲染的系统消息，需要重新进入会话；
  这与 PWA 一致（服务端在读取时过滤）。
