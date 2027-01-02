# 交接卡：小U Personal Agent 虚拟人偶（3D 小沙僧）

- 任务名：`agent/assistant-doll`
- 分支 / worktree：`agent/assistant-doll` @ `D:\work\xiaou-doll`
- 对应版本：基于 `0.1.0-alpha114`（versionCode `151`），本分支未改版本号，未发版
- 状态：待验收（已完成编码、构建、模拟器实测；未装真机）
- 日期与窗口：`2027-01-02`

## 1. 现象

用户反馈：希望小U 有像豆包一样的 3D 虚拟人偶作 Personal Agent 形象；原来右下角只是一个圆形 Logo 悬浮球，没有“小U在场”的感觉。用户同时要求先到 GitHub 找虚拟人偶/桌宠的 skill、提示词和工具；简笔画风格不合适，改用豆包那种 3D 质感。

## 2. 已确认事实

- 小U 官方吉祥物即 3D 黏土小沙僧（`res/drawable-nodpi/xiaou_brand.png`、`CHANGELOG.md`、`NewYearCards.kt` 均可证），本轮直接沿用官方形象，没有另造角色。
- 参考图：用户发的官方四格 3D 小沙僧 `D:\Pictures\小U\AI生成图像_1798881298401.png`；豆包 3D 参考图只用于学习打光与渲染质感。
- GitHub 调研（已写成可复用包，见窗口项目目录 `小U桌宠人偶创作包/`）：
  - `PC2005-cloud/dsh-pet`（约 7.5k★）：完整“AI 提示词→绿幕视频→透明动画→插件”的 `MAKE-YOUR-OWN-PET.md` 与 `prompts/`（10 秒动作按秒分解、睡觉三段接力首尾帧规则、素材链脚本）
  - `lokicorvus/crosspet`（约 1.0k★）：待机/工作/等待/完成/出错状态机，立绘 CC BY-NC-SA 不可商用直抄
  - `OpenPetsHQ/openpets`（约 1.5k★）：pet-format 状态→动画映射与插件 SDK 语义
  - 结论：Android 单 APK 不适合 Live2D/VRM/Electron 运行时，采用“透明 PNG 四态 + Compose 动画”
- 新增/修改文件（白名单内）：
  - `app/src/main/res/drawable-nodpi/doll_{idle,think,happy,sleep}.png`：由多参考图生成的 2×2 绿幕四态设定图（`docs/design/doll-source.jpg`）经 `docs/design/process_doll.py` 抠像裁剪为 384×384 RGBA
  - `app/src/main/java/com/openschedule/app/AssistantDoll.kt`：人偶渲染与状态机（忙碌托腮 `THINK`；忙完欢呼 2.4s `HAPPY`；45s 无操作盘腿打坐 `SLEEP`；默认挥手 `IDLE`）；呼吸/缩放/轻微摆动锚在脚底（`transformOrigin` 0.92），`Crossfade` 换态，点按 Q 弹弹簧，拖动放大 1.08；自绘柔光 + 脚底投影
  - `AssistantUi.kt`：仅把原悬浮球容器里的蓝底圆球 `Image(xiaou_brand)` 换成 `AssistantDoll`，位置 `DockMath`、点击开聊、长按说话、主动气泡 `ProactiveBubbleOverlay` 全部沿用
  - `AssistantState.kt`：`size` 默认 54→92dp，旧值读取 `coerceAtLeast(72)` 兼容老安装
  - `AssistantSettings.kt`：设置项改名「小人偶」，尺寸档 72/92/112dp，补一行用法说明，恢复默认尺寸 92
  - `CampusStart.kt`：首次引导「试试悬浮球」改「认识小人偶」，文案同步
- 模拟器实测（`XiaoUVerify`，1080×2400，Release sheet 包 alpha113 基线；随后分支已变基到 alpha114 并重编）：
  - 主页待机：浅色底挥手人偶立在课表网格右侧，透明边缘无绿边，脚下投影正常
  - 点人偶：对话面板从底部弹出，人偶收起；返回键两次（第一次收键盘、第二次合面板）后人偶回到原位置
  - 拖动：从右侧拖到中左，跟手并停在落点
  - 深色模式：柔光把深棕头发托出来，可见；静置 47 秒后自动切盘腿打坐
- 截图存证：`docs/design/doll-shots/`（home-light / panel-open / home-dark-sleep）

## 3. 待验证假设

- 「小人偶」设置页在真机上的布局/切尺寸效果未逐项点过（模拟器里「我的」入口在二级页，本轮没继续点）；代码只是 `BallSettings` 的三个档位与文案。
- 真机一加13 当时不在线（`adb connect 192.168.1.100:39229` 不通、IP 不可 ping），APK 未装真机。
- 后台跑任务（`s.busy=true`）时人偶托腮、结束欢呼 2.4s 的状态切换只做了代码审查，没有配置模型实测完整一轮。

## 4. 验收标准

1. `./gradlew.bat :app:compileSheetDebugKotlin :app:compilePocketDebugKotlin` 通过。
2. `./gradlew.bat :app:testSheetDebugUnitTest` 通过；`python scripts/verify_android.py` 通过（alpha113 基线上 296 tests / 0 failures / 0 lint errors）。
3. 主页右下角显示 3D 小沙僧挥手人偶，有呼吸起伏，白底/深色底无绿边。
4. 点人偶展开对话面板、人偶收起；合上后回到原位；可拖动并记住位置。
5. 45 秒不操作后自动盘腿打坐；点一下唤醒并打开对话。
6. 等待回复时托腮，完成后欢呼约 2.4 秒。
7. 「我的 → 小人偶」可切小/中/大（72/92/112dp）、隐藏/显示、恢复默认。

最近一次输出（变基到 alpha114 后的最终分支）：`:app:compileSheetDebugKotlin`、`:app:compilePocketDebugKotlin`、`:app:testSheetDebugUnitTest`、`:app:assembleSheetRelease`、`:app:assemblePocketRelease` 全部 EXIT=0；`python scripts/verify_android.py` 通过（VERIFY_EXIT=0，0 errors / 344 warnings，debug 包 `0.1.0-alpha114-sheet` versionCode 151）。

## 5. 禁止改动范围

未动课表 7 列周网格、底部三栏（课表/学堂/我的）、主色 `#2F6FD6`、Logo `xiaou_brand`、Mika 引擎、发版三件套版本号/`update.json`/`README.md`；未做系统悬浮窗（`OutsideBall` 原样）；未改其他分支与看板文件。

## 6. 变更与遗留

- 提交号 / 改动摘要：`feat(assistant): 悬浮球升级为3D小沙僧小人偶，四态表情随任务开合变化` + `docs(handoff): 小人偶交接记录与实测截图`（`agent/assistant-doll`，已变基到 `origin/main` = `v0.1.0-alpha114` / versionCode 151）
- 构建产物：
  - `D:\work\xiaou-0.1.0-alpha114-doll-sheet.apk`（31.9MB，`com.youyou.xiaou` 0.1.0-alpha114-sheet，versionCode 151，SHA-256 `CD786FBDBF0715C1029EA9C10D17B88B8AD16150EF948F6BE0454764617D72F1`）
  - `D:\work\xiaou-0.1.0-alpha114-doll-pocket.apk`（32.0MB，`com.youyou.xiaou.pocket`，SHA-256 `F4C85E635F036D5E7C1B045C0E7612E697ADE245DA284D3F3DBBF7AC4C73547D`）
  - 均为 Uziliao 证书签名（与线上同签名，可直接覆盖安装）；本分支未发 GitHub Release、未改 `update.json`
- 外部创作包：`C:\Users\yzs\Doubao\chats\2027-01-02\new-chat-31\小U桌宠人偶创作包\`（`SKILL.md` + 两份提示词 + `tools/process_doll.py` + `assets/` + GitHub 调研清单）
- 已知未覆盖项 / 下一步：装到一加13 真机复验；`BallSettings` 切档与忙碌/完成态在人偶上做一轮肉眼确认；想要连续动作（转身/睡觉三段接力）时按创作包 `prompts/02` 走绿幕视频素材链。
