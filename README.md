# 小U · 华中农业大学校园助手

面向华农学生的 Android 应用，打开后从「课表」「学堂」「我的」进入校园服务。项目由社区维护，非校方官方产品。

**试用版 0.1.0-alpha07** · Android 10 及以上 · `com.youyou.xiaou` · versionCode 42。已建立 GitHub 版本标签与 APK 校验值，发布类型为调试签名的公开预览版。需在一加 13 上安装并确认校园网、教务登录和系统助理权限后，才可对外试推。

安装包、逐提交历史和 [独立模型接手说明](docs/交接-0.1.0-alpha02.md)都在 [GitHub v0.1.0-alpha07 预览发布](https://github.com/yangzhisheng594-ux/xiaou/releases/tag/v0.1.0-alpha07)。下一轮改动从 `feat/xiaou-android` 新建任务分支，先阅读接手说明和当前验收边界。

## 第一次试用

1. 选择「先逛学堂」，无需账号即可搜索入口、编辑四个常用项、查看指南，在右上角铃铛里添加待办。
2. 点蓝色小U，试问「怎么办理宿舍报修？」。再输入「记住我喜欢分步说明」「查看记忆」，可以编辑或删除这条偏好。试着从「我的 → 回复风格」切换四种口吻。
3. 「课表 → 导入课表」可进入学校官网导入流程。校外先连接校方 aTrust。导入后核对开学日期、周次和节次，再问「下周一有什么课」。
4. 一般问答和图片分析需要在「我的 → 模型设置」填写可信服务的 HTTPS 地址、模型名和自己的密钥。支持 OpenAI 兼容协议、Claude 和 Gemini。

## 当前边界

| 功能 | 当前行为 | 待验证或补齐 |
| --- | --- | --- |
| 课表和成绩 | 今日、周、学期视图，教务导入，等级制成绩与 GPA 分开显示。成绩本机加密缓存，选开启成绩红点后，进学堂时每 6 小时最多请求一次 | 本次环境访问华农官网、教务和门户仍全部返回 HTTP 403。真实登录、真实成绩和成绩更新须用校园网或 aTrust 验收。测试账号不在仓库 |
| 学堂 | 随包分发 9 个华农插件，公告按来源缓存。全局搜索支持入口、指南、公告及本机已导入资料。待办支持一次、每天和每周本机提醒 | 校园卡、校园黄页已改接华农官方入口；提醒取决于通知权限和系统省电策略，需在真机验收 |
| 界面与交互 | iOS 液态玻璃底部导航：RenderNode 录制真实页面背景 + AGSL 边缘折射/色散 + 底座低白罩深模糊 + 选中胶囊尾滴融合与弹簧回弹 + 按压加深折射；分段标签栏清透透镜 + 图标文字放大回填；主按钮与滑动确认玻璃化；首页分组纸面卡、2 列紧凑入口、独立图标块与文字分区 | 最终观感与拖拽手感需在一加 13 上验收 |
| 指南和资料 | 15 条办事指南与华农官方入口链接，提示具体以学校当期通知为准；可预览并导入个人网盘目录 | 内置资料清单为空，不能当作已有资源 |
| 助手 | 本地课表与指南问答、语音、图片、可选悬浮球。设为默认助理且系统支持时，可预览屏幕截图并自行决定带入对话。图像只在用户点「发送」后交给自选模型 | 默认助理、快捷键、截屏回调及模型上传待一加 13 真机验证。截图手动选择也须由用户点发送。进程被清理后悬浮球会消失 |
| 教小U | 可录制、检查、保存、回放和删除学堂入口步骤。无障碍只处理本应用学堂入口和搜索框，执行前确认 | 无障碍授权后点击与输入仍需真机验证。不能代办第三方应用中的操作 |
| 校园小窗 | 独立虚拟屏展示本机课表、指南和通知，可触控。Shizuku 需手动配对和授权，仅按需运行固定的只读身份检查 | 未完成通用后台操作、锁屏执行、通话代理、小应用、MCP 和周期任务 |
| 小游戏 | 跳一跳（华农地标，含音效与触感）、合成华农 2048、数字华容道、推箱子、扫雷、井字棋、五子棋、中国象棋（人机 / 双人）、9 路围棋（人机 / 双人）、记忆翻牌、反应挑战；全部离线，记录只存本机 | 新增益智游戏与象棋/围棋 AI 待一加 13 真机验收触控、音效和性能 |

账号、模型配置、对话、记忆、GPA 以及导入的网盘清单加密保存在本机。教务成绩在校园账号切换或退出时清除。对话按 30 天清理，偏好需单独删除。开启偏好共享后才会把最近 10 条偏好附给配置的模型。图片、系统助理截图只在用户点「发送」后交给模型。请勿将真实账号、网盘清单、对话、个人截图或签名材料提交到仓库。

## 构建与验证

使用仓库自带的 Gradle Wrapper。已测试 JDK 25、JVM 目标 17、Android SDK Platform `platforms;android-37.0` 与 Build Tools `36.0.0`。安装 platform-tools，配置 `ANDROID_HOME` 或让 `adb` 位于 PATH 中。Gradle 也可通过本地 `local.properties` 的 `sdk.dir` 找到 SDK。

```sh
# Windows 仅出调试包，macOS / Linux 使用 bash gradlew :app:assembleDebug
./gradlew.bat :app:assembleDebug

# Python 3.10+，仅用标准库，默认不接触设备
python scripts/verify_android.py

# 可选。先启动专用的测试模拟器，用实际编号替换示例。测试会写入模拟器中的应用数据
python scripts/verify_android.py --emulator emulator-5554
```

输出在 `app/build/outputs/apk/debug/app-debug.apk`。脚本会编译主包和测试包，运行单元测试与 Android Lint，验证 APK 签名、应用 ID、100 MB 上限、插件及许可证内容，最后打印 SHA-256。调试签名因构建环境而异，不同密钥生成的 APK 无法互相覆盖升级。请先备份本地数据。

本次通过 146 项单元测试，2 项因上游未附带 `demo-app.osplugin` 和 `demo-native.osplugin` 跳过。13 项 Android 模拟器交互测试全部通过，另通过多模块构建、APK 签名与大小检查和 Android Lint。Lint 报告为 0 错误、259 警告、1 提示。本地运行结果与限制详见接手说明。测试覆盖加密成绩缓存、账号隔离、更新红点判断、搜索直达指南、搜索离页返回、每周提醒恢复和取消、用户确认截图路径。不验证真实登录、模型网络、截图系统回调、通知到达或实体机的权限授权。

## 导入资料清单

进入「学堂 → 资料库 → 导入清单」，选择 UTF-8 JSON 数组。预览后确认才会替换原清单。文件不超过 1 MiB，最多 2000 行记录，同科目的相同链接只保留首条。

| 字段 | 说明 |
| --- | --- |
| `subject`、`name` | 必填字符串，科目最多 60 字，名称最多 180 字 |
| `url` | 必填字符串，限 `https://pan.baidu.com/` 下有路径的分享链接 |
| `code` | 可选字符串，4 位英文字母或数字 |
| `date`、`bytes` | 可选，分别为 `YYYY-MM-DD` 字符串和非负整数字节数 |

清除导入只恢复内置目录，不删除网盘文件。请仅使用有权分享的资料。

## 多人和多模型协作

> 新窗口接手前，先读 [docs/AI协作错误复盘与避坑规则.md](docs/AI协作错误复盘与避坑规则.md)：已复盘错误、源码搬运闸门、不懂就问、未验证项标注均以该文件为准。

从同一基线新建任务分支，每个分支只改一件事。以下示例从本次交付标签开始，后续迭代可改用最新的 `origin/feat/xiaou-android`。

```sh
git --no-pager fetch origin --tags
git --no-pager switch -c test/catalog-boundary v0.1.0-alpha02
python scripts/verify_android.py
```

提交时说明改动范围和测试结果，合并请求的目标选择 `feat/xiaou-android`。请勿覆盖既有标签或强推共享分支。修改应用后发布下一个试用包时同步递增 `app/build.gradle.kts` 中的 `versionCode` 和 `versionName`，验证通过后再创建新标签。

| 可独立分派的工作 | 从哪里开始 | 验收依据 |
| --- | --- | --- |
| DeepSeek · 补资料边界测试 | `app/src/test/java/com/openschedule/app/MaterialCatalogTest.kt` | 覆盖超限、非法日期、重复项、非网盘域名，使用合成数据 |
| DeepSeek · 核对指南与搜索词 | `app/src/main/java/com/openschedule/app/CampusResources.kt`、`CampusHome.kt` | 每条变更有学校公开来源，核对日期只在确实核对后更新 |
| DeepSeek · 审阅成绩缓存和更新提醒 | `core/data/src/main/java/com/openschedule/core/data/ScoreSnapshot.kt`、`ScoreSnapshotTest.kt`、`plugin/scores/src/main/java/com/openschedule/plugin/scores/CampusGrades.kt` | 检查学期、等级制、改分判重和换账号隔离，保持提醒只在用户开启后联网 |
| 设备测试 · 默认助理截图 | `app/src/main/java/com/wangzan101/mika/assist/XiaoUScreenSession.kt`、`app/src/androidTest/java/com/openschedule/app/AssistantFlowTest.kt` | 先在系统设置设为默认助理，在实体机检查预览、取消、在小U查看和再次点发送，确认模型未被自动请求 |
| 独立测试 · 待办重复提醒 | `app/src/test/java/com/openschedule/app/TaskReminderTest.kt`、`TaskReminder.kt` | 验证每天、每周、夏令时、延迟补发、重启恢复、任务改期及完成后取消 |
| 独立测试 · 排查课表异常 | `CampusSchedule.kt`、`CampusAssistantTest.kt` | 开学日、跨周、最后一周和假期查询均对照固定日期复现 |
| Opus · 审核权限和数据流 | `AssistantState.kt`、`AssistantApi.kt`、`CampusAccess.kt`、`CampusBrowser.kt` | 检查切换服务后旧对话隔离、撤权、取消和敏感字段处理，先给复现步骤再修复 |

真机验收请逐项记录设备系统、版本、复现步骤和结果。优先验证冷启动、三栏切换、校园网登录、课程周次和真实查分。再逐项验证通知、语音、悬浮、无障碍、Shizuku 和断开后的行为。问题记录中移除学号、姓名、凭据与会话信息。

## 上游与署名

- 基于 PanSomeone 的 [OpeningSchool](https://github.com/PanSomeone/OpeningSchool) 修改。原上游的[开发文档](docs/开发文档.md)可供参考，小U 的入口及版本以本分支为准。
- 助手包含 wangzan101 的 [Mika](https://github.com/wangzan101/Mika) 源码及改编组件，适用 Apache-2.0，详见 [来源](third_party/mika/ORIGIN)、[许可](third_party/mika/LICENSE) 和 [声明](third_party/mika/NOTICE)。
- 跳一跳小游戏、部分液态玻璃导航/首页布局及小U助手动效，移植或参考自 [岱宗盒子](https://github.com/xjtu-dzhz/dzhz) 与 [compose-dzhz-ui](https://github.com/xjtu-dzhz/compose-dzhz-ui)（GPL-3.0，Copyright (C) 岱宗盒子项目作者与贡献者），已做华农本土化修改；详见 [来源与修改说明](third_party/dzhz/ORIGIN)、[许可](third_party/dzhz/LICENSE) 和 [声明](third_party/dzhz/NOTICE)。
- Shizuku API 与 Provider 来自 [RikkaApps](https://github.com/RikkaApps/Shizuku-API)，适用 [MIT 许可](third_party/shizuku/LICENSE)。打包时会将署名和许可放在 APK 的 `assets/licenses/` 中。
- 雨课堂只读接口协议参考 powercess 的 [@powercess/yuketang-mcp](https://github.com/powercess/yuketang-mcp)，Copyright (c) 2026 powercess，适用 MIT 许可。

## 致谢

- 特别感谢 [岱宗盒子](https://github.com/xjtu-dzhz/dzhz) 的作者与贡献者：[yeliqin666](https://github.com/yeliqin666)、[Hz6826](https://github.com/Hz6826)、[Guochaoo](https://github.com/Guochaoo)、[JimmyWang0417](https://github.com/JimmyWang0417) 及所有社区贡献者。
- 感谢 [PanSomeone/OpeningSchool](https://github.com/PanSomeone/OpeningSchool)、[wangzan101/Mika](https://github.com/wangzan101/Mika)、[powercess/yuketang-mcp](https://github.com/powercess/yuketang-mcp)、[RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API) 等上游项目与贡献者。
- 感谢杨卓恺（墨衫）的校园公益项目 [充电桩在哪儿（华农版）](https://bus.hzau.edu.cn/cdz/)：小U 的充电桩实时数据接口、点位坐标与地图/可等筛选/桩位明细/导航等设计参考并依赖了原项目，版权归原作者所有，详见 [NOTICE](NOTICE)。
- 其余第三方依赖与数据署名见 [NOTICE](NOTICE) 与 [third_party](third_party/)。

## 开源许可

- 应用主体（`app`、`core`、`feature`、内置插件）：**AGPL-3.0**，全文见 [LICENSE](LICENSE)。
- 外部适配器协议与示例（`core/plugin-api`、`adapter/sample-external`）：**Apache-2.0**，全文见 [core/plugin-api/LICENSE](core/plugin-api/LICENSE)。
- 名称、Logo、应用图标、赞助二维码、截图：**保留所有权利**，不随代码许可授权。
- release 签名密钥、插件签名/审核、未来的云端服务：不公开或单独授权。
- 第三方依赖与数据署名（Open-Meteo、AreaCity 行政区划等）见 [NOTICE](NOTICE)。

完整分析与源码保护建议见 [docs/LICENSING.md](docs/LICENSING.md)。
