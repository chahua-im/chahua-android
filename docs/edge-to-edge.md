# 沉浸式导航栏（edge-to-edge）在小屏 / 大屏上的差异与修复

实现：`ui/theme/EdgeToEdge.kt`，所有 Activity 的 `onCreate` 统一调用
`ComponentActivity.setUpEdgeToEdge()`（不再直接调 `enableEdgeToEdge()`）。

## 1. 现象

| 设备 | 系统 | 现象 |
| --- | --- | --- |
| 小米平板 5（nabu） | Android 13 / HyperOS | 手势小白条**偶尔**不沉浸：底部出现一条与页面底色不同的窄带 |
| 黑鲨 4（AWM-A0） | Android 10 / JOYUI 12 | **完全**不沉浸：导航栏区域始终是系统底色，内容到不了小白条后面 |

两台设备的导航栏高度不同（平板 36px / 黑鲨 42px），但截图取样后底部条带的颜色
都不是页面内容色，而是系统合成的底色。

## 2. 根因

### 2.1 `enableEdgeToEdge()` 默认会打开对比度底衬

`androidx.activity` 的 `enableEdgeToEdge()` 默认 `navigationBarStyle` 是
`SystemBarStyle.auto(DefaultLightScrim, DefaultDarkScrim)`。在 API 29 及以上，
它会把 `Window#isNavigationBarContrastEnforced` 置为 `true`，系统于是在手势小白条
后面再画一层“对比度底衬”（浅色主题接近纯白、深色主题接近纯黑）。

这一层画在应用窗口之上，页面内容永远到不了这条里面 —— 表现就是“小白条底下有一条
白/黑色的带子”。平板在浅色页面上不明显、遇到深色或彩色底时明显，所以看起来像
“偶尔”；黑鲨的 JOYUI 12 把底衬画得更实，看起来就是“完全用不了”。

### 2.2 API 29 及以下靠 legacy flag，会被 ROM 清掉

API 30 之前没有 `Window#setDecorFitsSystemWindows`，edge-to-edge 只能靠
`SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN` / `SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION`。
实测黑鲨上（`dumpsys window windows`）应用窗口只剩：

```
vsysui=LAYOUT_STABLE LIGHT_STATUS_BAR LIGHT_NAVIGATION_BAR
```

两个 LAYOUT flag 都不在，说明内容从一开始就被限制在系统栏之内，底部 42px 完全由
系统绘制。`enableEdgeToEdge()` 只在 `onCreate` 里跑一次，之后没有任何补偿。

### 2.3 MIUI 系 ROM 会在布局变化后重置窗口状态

键盘弹出收起、分屏 / MIUI magic window、任务栏出现、系统栏配色切换之后，
MIUI / JOYUI 会重新计算 `appBounds` 并可能把 `navigationBarColor`、
`decorFits` 状态、legacy flag 重置回默认值。应用侧没有任何监听，于是同一台设备
上“有时好、有时坏”。

## 3. 修复

`setUpEdgeToEdge()` 做三件事：

1. 用完全透明的 `SystemBarStyle` 初始化，并显式设置
   `isStatusBarContrastEnforced = false` / `isNavigationBarContrastEnforced = false`，
   去掉系统底衬；
2. 显式补 `WindowCompat.setDecorFitsSystemWindows(window, false)` 与 API 30 之前的
   `LAYOUT_FULLSCREEN | LAYOUT_HIDE_NAVIGATION`，不依赖库内部实现；
3. 挂两个补偿点：`decorView` 的 `OnGlobalLayoutListener`（布局变化时检查，状态被改坏
   才重放）和 lifecycle 的 `onResume`（回到前台无条件重放一次）。写入值与当前值
   一致时不会触发 relayout，不会和系统互相打架。

API 26–28 的虚拟三键导航保留一层半透明底色（`0xe6ffffff` / `0x801b1b1b`），否则
浅色页面上导航键会看不见；API 29 起才用全透明。

## 4. 真机验证

- 黑鲨 4 / Android 10：底栏颜色从系统白条 `#FDFDFD` 变为底栏自身的 `#EDEDEE`，
  内容铺到 2160 行；`vsysui` 补回 `LAYOUT_HIDE_NAVIGATION LAYOUT_FULLSCREEN`。
- 小米平板 5 / Android 13：聊天页输入栏、主界面 `NavigationBar` 都铺到导航栏后面，
  键盘弹出与收起、横竖屏切换后保持沉浸。
- 键盘弹出时导航栏由输入法与系统接管（白色），属于系统行为，收起后恢复。

## 5. 维护约定

- 新增 Activity 时在 `onCreate` 里调用 `setUpEdgeToEdge()`，不要直接调
  `enableEdgeToEdge()`；
- 需要自己隐藏系统栏的页面（如 `MediaViewerActivity`）继续调用
  `WindowInsetsControllerCompat.hide(systemBars())` 即可，`setUpEdgeToEdge()` 只改
  配色与 fit 状态，不会把系统栏显示回来；
- 页面内如果希望背景延伸进导航栏，把 `navigationBarsPadding()` 加在**内容**上，
  背景容器不要加，否则背景会被一起抬起来，露出窗口底色。
