# 签名配置

签名材料（keystore 与口令）**不进仓库**：`.gitignore` 已排除 `*.jks` / `*.keystore`，
仓库里也没有任何口令。构建脚本只从环境变量或本机 gradle 属性里读。

实现位置：`app/build.gradle.kts` 顶部的 `signingMaterial(...)` 与 `signingConfigs { }`。

## 变量

| 变量 | 含义 |
|---|---|
| `CHAHUA_KEYSTORE_FILE` | keystore 绝对路径（Windows 用正斜杠，`D:/keys/release-key.jks`） |
| `CHAHUA_KEYSTORE_PASSWORD` | 库口令（PKCS12 下同时就是密钥口令） |
| `CHAHUA_KEY_ALIAS` | 密钥别名 |
| `CHAHUA_KEY_PASSWORD` | 密钥口令；**仅 JKS 需要**，PKCS12 会被忽略 |

解析优先级：**环境变量 > `-P` 命令行参数 > 项目 `gradle.properties` > `~/.gradle/gradle.properties`**。

四个关键项缺失或不成立（文件不存在等）时不会让构建失败，而是回退到默认行为：
release 产出未签名包，debug 用 Android 默认的 `~/.android/debug.keystore`。

## 本机怎么配

推荐写在用户级 `~/.gradle/gradle.properties`（不在任何仓库里，换项目也不冲突）：

```properties
CHAHUA_KEYSTORE_FILE=D:/Customer_File/android-key/release-key.jks
CHAHUA_KEYSTORE_PASSWORD=********
CHAHUA_KEY_ALIAS=chahua-release
CHAHUA_KEY_PASSWORD=********
```

Windows 也可以用一次性环境变量：

```powershell
setx CHAHUA_KEYSTORE_FILE "D:/Customer_File/android-key/release-key.jks"
setx CHAHUA_KEYSTORE_PASSWORD "********"
setx CHAHUA_KEY_ALIAS "chahua-release"
```

（`setx` 只对新开的终端生效。）

## 一个坑：PKCS12 没有独立的密钥口令

仓库用的 `release-key.jks` 实际上**是 PKCS12 容器**。PKCS12 不支持给单个密钥设不同口令，
`keytool -keypass` 会被直接忽略，只认库口令。如果按"两个口令"去配，会得到：

```
com.android.ide.common.signing.KeytoolException: Failed to read key ... from store ...:
Get Key failed: Given final block not properly padded.
```

构建脚本按文件魔数（`FE ED FE ED` = JKS）判断容器类型：JKS 用 `CHAHUA_KEY_PASSWORD`，
PKCS12 一律用库口令，所以把 `CHAHUA_KEY_PASSWORD` 写错也不会踩这个坑。

## debug 与 release 共用同一张证书

配置好签名材料后，`debug` 也使用正式证书（`buildTypes.debug.signingConfig = release`）。理由：

- 模拟器 / 真机上可以直接 `adb install -r` 覆盖安装正式包，**不用卸载、数据不丢**；
- `assetlinks.json` 里的指纹对 debug 包同样成立，App Links 的域名校验才有机会通过；
- 代价：debug 包带着正式证书，不能当"随便外发"的临时包。

没配签名材料时保持 Android 默认行为，新克隆的仓库照样能 `assembleDebug`。

## 与 App Links 的关系

`assetlinks.json`（`tools/well-known/assetlinks.json`）里的 `sha256_cert_fingerprints`
必须和实际签名证书一致，否则域名校验不通过（链接仍可用，但会走系统选择器）。
自查：

```bash
keytool -list -v -keystore <keystore> -storepass <库口令> | grep SHA256
# 或对产物：
apksigner verify --print-certs app/build/outputs/apk/release/app-x86_64-release.apk
```

当前证书指纹：`EA:F9:B5:02:94:55:58:21:D3:3A:D2:99:B4:F3:27:C5:0B:79:B6:92:3D:BA:35:CC:D9:AD:B1:8A:D9:D9:F9:16`

> 注意：`https://chahua.app/.well-known/assetlinks.json` 现在被 Cloudflare 的托管挑战挡住
> （返回 403 + "Just a moment..."）。Android 的校验器不会执行 JS，读不到文件就永远不会
> 变成 `verified`。需要在 Cloudflare 上给 `/.well-known/*` 关掉挑战（或加缓存/绕过规则），
> 并保证直接返回 `200` + `application/json`。

## CI（GitHub Actions）

`.github/workflows/android.yml` 不再手工 `zipalign` / `apksigner sign`，而是：

1. 用 `secrets.KEYSTORE_BASE64` 解码出 `release.jks`；
2. 把 `KEYSTORE_PASSWORD` / `KEY_PASSWORD` / `KEY_ALIAS` 映射成上表的 `CHAHUA_*` 环境变量；
3. `./gradlew assembleRelease` 直接产出已签名、已对齐的 APK；
4. `apksigner verify --print-certs` 只做校验，然后按 ABI 改名归档。

需要配置的 secrets：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_PASSWORD`、`KEY_ALIAS`。
`KEY_PASSWORD` 对 PKCS12 容器无意义，可留空或与库口令相同。
