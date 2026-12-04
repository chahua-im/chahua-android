# App Links 部署清单

Android 客户端把下面这些链接识别为应用内深链（`AndroidManifest.xml` 里 `autoVerify` 的目标域是 `chahua.app`）：

| 链接形态 | 行为 |
|---|---|
| `https://chahua.app/m/{encoded}` | 打开对应消息（可跨会话定位并高亮） |
| `https://chahua.app/chats/chat/{chatId}` | 打开会话 |
| `https://chahua.app/chats/chat/{chatId}/thread/{rootId}` | 打开话题 |
| `https://chahua.app/chats/chat/{chatId}#msg={messageId}` | 打开会话并定位消息 |
| `https://chahua.app/chats/chat/{chatId}/pins` | 打开会话并展开置顶消息 |
| `https://chahua.app/chats/chat/{chatId}/thread/{rootId}/pins` | 打开话题并展开话题内置顶 |
| `https://chahua.app/chats/saved` | 打开收藏消息 |
| `https://chahua.app/chats/chat/{chatId}/message/{mid}/forwarded[/{bundleId}]` | 打开转发记录（会话来源） |
| `https://chahua.app/chats/saved/{savedId}/forwarded[/{bundleId}]` | 打开转发记录（收藏来源） |
| `https://chahua.app/chats/join/{code}` | 打开邀请码兑换页并预填邀请码 |
| `https://chahua.app/landing?token={jwt}` | 用登录链接登录并进主界面 |
| `chahua://landing?token={jwt}` | 同上，域名未验证时的兜底 scheme |

仍未接的候选：`/profile/{uid}`（后端还没有 `GET /users/{uid}`）、`/chats/friends` 系列
（没有实体参数，价值≈打开 App）。`/settings/**`、`/media`、`/search`、`/sticker/{id}`
是面板式内部路由，不建议接成对外深链。

## 需要部署的文件

把本目录下的 `assetlinks.json` 放到网站的 **`/.well-known/assetlinks.json`**，最终地址是：

```
https://chahua.app/.well-known/assetlinks.json
```

要求：

- 必须是 HTTPS、证书有效、**返回 200 且不跳转**（校验器不跟随 301/302）；
- `Content-Type: application/json`；
- 把 `sha256_cert_fingerprints` 里的 `REPLACE_WITH_APP_SIGNING_SHA256` 换成真实签名证书指纹
  （冒号分隔的大写十六进制）：

```bash
keytool -list -v -keystore <keystore 路径> -alias <alias> | grep SHA256
```

- 如果走 Google Play 的 Play App Signing，数组里要**同时**放「Play 应用签名证书」和「上传密钥证书」
  两个指纹，否则商店安装的包验证不过；
- debug 包指纹与 release 不同，本地联调可临时把 debug 指纹加进同一数组，上线前移除。

## 验证

```bash
adb shell pm get-app-links net.paigu.chahua          # 期望 chahua.app 显示 verified
adb shell pm verify-app-links --re-verify net.paigu.chahua
```

未验证时功能不会崩：链接仍会被系统投递给 App（走应用选择器），只是不能默认直达。

## 候选端点（还能接哪些）

PWA 路由（`pwa/src/app/app.routes.ts`）里已经存在、但 App 还没接的路径。
接一条的成本固定在三处：`AndroidManifest.xml` 加 `<data>`、`ui/share/DeepLinks.kt` 解析、
`ui/splash/SplashActivity.kt` 路由到目标页（外加目标页的入口参数与解析单测）。

| 链接形态 | 行为 | App 侧现状 | 优先级 |
|---|---|---|---|
| `/chats/chat/{chatId}/pins` | 打开会话并展开置顶消息 | `ChatActivity` 已有置顶页，只差入口参数 | 高 |
| `/chats/chat/{chatId}/thread/{root}/pins` | 话题内置顶 | 同上（带话题作用域） | 高 |
| `/chats/saved` | 打开收藏消息 | `MainActivity` 设置页里有收藏屏，需要外部入口 | 高 |
| `/chats/chat/{chatId}/message/{mid}/forwarded[/{bundleId}]` | 打开展开后的转发记录 | `ForwardedRecordsActivity.createIntent` 已存在 | 中 |
| `/chats/saved/{savedId}/forwarded[/{bundleId}]` | 收藏消息的转发记录 | 同上，来源是收藏而非会话 | 中 |
| `/profile/{uid}` | 打开用户资料 | 有 `UserProfileDialog`，需按 uid 拉资料 | 中 |
| `/profile/{uid}/request/{requestId}` | 好友申请卡片 | 同上，多一个申请 id | 低 |
| `/chats/friends`、`/chats/friends/archived-requests` | 好友 tab / 验证记录 | 无实体参数，价值接近"打开 App" | 低 |

不建议接：`/settings/**`、`/media`、`/search`、`/sticker/{id}`、`/stickers/{packId}` —— 这些是
面板式内部路由，没有对外分享语义，接进 App Links 等于把内部导航暴露成外部入口。

