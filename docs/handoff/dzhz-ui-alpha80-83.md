# 岱宗盒子 UI 源码移植记录（alpha80–alpha83）

> 记录窗口：小U 界面对齐岱宗盒子。代码已合入本仓库 `restore-alpha84` 线，集中落在提交 `9f84eb0d`，并随 `v0.1.0-alpha84` 标签之后的 `restore-alpha84` 远端分支保存。

## 版本对应

| 版本 | versionCode | 本轮内容 | 安装/产物 |
| --- | --- | --- | --- |
| 0.1.0-alpha80 | 115 | 顶栏/页内圆钮切岱宗完整浮层玻璃渲染链路；资料库搜索栏切 `ContinuousCapsule + softRim + FloatShade` 胶囊 | `dist/xiaou-alpha80-dzhzfull.apk`（已装一加13，已本地忽略） |
| 0.1.0-alpha81 | 116 | 页底统一 `#F0F1F2`、资料库去蓝色光晕、排序胶囊改白/浅灰、课表白卡周网格、「我的」设置图标换厚实圆角 | `dist/xiaou-alpha81-dzhzpolish.apk` |
| 0.1.0-alpha82 | 117 | 课表周日期条、顶部「第X周·N节」、2027「第X周·日期」三处旧毛玻璃换岱宗白胶囊软影 | `dist/xiaou-alpha82-dzhzcapsule.apk` |
| 0.1.0-alpha83 | 118 | 课表左侧周标签「第18周」→「18周」，16sp Bold，左侧区 56dp + 1dp 浅分隔线 | `dist/xiaou-alpha83-weeklabel.apk` |

## 源码来源与移植链路

- 上游：`compose-dzhz-ui`（COUI-Kit，MPL-2.0），参考源在 `D:\work\verify\compose-dzhz-ui-src\compose-dzhz-ui-main`。
- 圆钮：保留 `GlassTopAppBarButtonDefaults` 的 `circleShape = GlassShape(999.dp, 2f)`、浅/深色 AGSL material 与 shadow 参数（16dp、黑 30% 浮影、lightY -160dp、caustic 0x2EFFFFFF 等）；`DzhzGlassButton` 使用 `GlassFloatingRenderer.standalone()` + `glassFloatingSurface(...)` 驱动原渲染链路，含 `GlassShadowRenderer` 网格投影、`GlassCausticShader` 焦散、`GlassEdge` 描边/内光晕、`GlassContour` 轮廓。
- 小U适配：`core/ui/src/main/java/io/github/dzhz/ui/` 下同包名移植源文件；最小垫片（`GlassBackdropShims`、`GlassHostShims`、`MotionShims`、`ThemeShims`、`SoftRim` 去主题依赖、`GlassShadowRenderer` 合并 expect/actual）只做宿主适配，不改光影参数。
- 封装入口：`core/ui/src/main/java/com/openschedule/core/ui/DzhzGlassButtons.kt`（`DzhzGlassButton` / `DzhzGlassIconButton`）。各页 `LiquidGlassIconButton` 转发到该入口，图标维持明快彩色（绿/橙/蓝/紫/粉）。
- 实底胶囊：`core/ui/src/main/java/io/github/dzhz/ui/surface/SoftRim.kt` 的 `softRim` + `ContinuousCapsule` + 黑 30% `FloatShade` 投影（alpha82 在课表内用 `dzhzSoftCapsule` 统一复用）。

## 主要页面改动

- `MaterialsPage.kt`：浅色页底 `#F0F1F2`；搜索胶囊白底/深色 `#1C1C1E` + `softRim`，未聚焦 0.5、聚焦 1.0 浮起；排序选中纯白胶囊 + 4dp 柔影，未选浅灰 `#E6E8EA`；去掉科目卡蓝色光晕。
- `AppShell.kt` / `XiaouTimetablePage.kt`：学堂、课表页底统一 `#F0F1F2`；周网格包 26dp 圆角白卡，保留 7 列周网格、课程全名和教室完整显示；周日期条改为白胶囊 + 10dp 柔影 + `softRim`，左侧「18周」16sp Bold + 56dp 宽 + 1dp 分隔线。
- `ProfileHome.kt`、`SchoolHome.kt`、`GamesScreen.kt`、`NoticeCenter.kt`、`AssistantUi.kt`、`AssistantPanel.kt`：圆钮接入 `DzhzGlassIconButton`，彩色图标；「我的」设置图标 `Icons.Rounded.Settings`。
- 2027 背面周选择胶囊、顶部「第X周·N节」统一白胶囊 6dp 柔影。

## 验证情况

- 编译：`:app:compileDebugKotlin` 通过（alpha80–alpha83 每轮均通过）；release 由 `:app:assembleRelease --offline --console=plain -Pxiaou.gameApiBase=https://game.aijiayouzhan.com` 产出，zipalign + `apksigner` v3 签名验证通过。
- 安装：alpha80–alpha83 均 `adb install -r` 成功，一加13 上 versionCode 115/116/117/118 已依次确认。
- 实机：alpha80 课表首屏三圆钮亮环/灰影无崩溃；alpha81 学堂页灰底 + 浅彩卡正常；alpha82/alpha83 未逐页截图验收（用户正在用机，避免抢屏）；用户反馈确认白胶囊方向正确后才追加 alpha83 周标签微调。
- 已知边界：`origin/feat/xiaou-android` 仍是旧分叉线，不含本 UI 改动；本 UI 改动在 `restore-alpha84` 分支与 `v0.1.0-alpha84` 标签内。`dist/*.apk` 为本地构建产物，已被 `.gitignore` 忽略，不入库。
