# 小U · 华中农业大学校园助手

面向华农学生的 Android 应用，打开后从「课表」「学堂」「我的」进入校园服务。项目由社区维护，非校方官方产品。

**试用版 0.1.0-alpha01** · Android 10 及以上 · `com.youyou.xiaou` · versionCode 36。开发分支为 `feat/xiaou-android`，该版本对应标签 `v0.1.0-alpha01`。仅构建了调试包，尚未完成真机和校内网络验收。

## 第一次试用

1. 选择「先逛学堂」，无需账号即可搜索入口、编辑四个常用项、查看指南，在右上角铃铛里添加待办。
2. 点蓝色小U，试问「怎么办理宿舍报修？」。再输入「记住我喜欢分步说明」「查看记忆」，可以编辑或删除这条偏好。试着从「我的 → 回复风格」切换四种口吻。
3. 「课表 → 导入课表」可进入学校官网导入流程。校外先连接校方 aTrust。导入后核对开学日期、周次和节次，再问「下周一有什么课」。
4. 一般问答和图片分析需要在「我的 → 模型设置」填写可信服务的 HTTPS 地址、模型名和自己的密钥。支持 OpenAI 兼容协议、Claude 和 Gemini。「购买额度」仍为占位链接。

## 当前边界

| 功能 | 当前行为 | 待验证或补齐 |
| --- | --- | --- |
| 课表和成绩 | 今日、周、学期视图，教务导入与成绩同步入口 | 用授权账号核对真实课表、成绩和成绩更新提示。测试网络访问校方网站曾返回 HTTP 403 |
| 学堂 | 随包分发 9 个华农插件，公告按来源缓存，支持搜索、通知和本机待办提醒 | 校园卡、黄页及友友服务显示维护中。提醒受系统省电策略影响，通知送达待测 |
| 指南和资料 | 15 条指南初稿，显示来源与核对状态。可预览并导入个人网盘目录 | 指南待校方核对，内置资料清单为空，不能当作官方流程或已有资源 |
| 助手 | 本地课表与指南问答、语音、图片、可选悬浮球、系统助理入口 | 联网模型、语音服务与不同手机系统的唤起行为待实测。进程被清理后悬浮球会消失 |
| 教小U | 可录制、检查、保存、回放和删除学堂入口步骤。无障碍只处理本应用学堂入口和搜索框，执行前确认 | 无障碍授权后点击与输入仍需真机验证。不能代办第三方应用中的操作 |
| 校园小窗 | 独立虚拟屏展示本机课表、指南和通知，可触控。Shizuku 需手动配对和授权，仅按需运行固定的只读身份检查 | 未完成通用后台操作、锁屏执行、通话代理、小应用、MCP 和周期任务 |

账号、模型配置、对话、记忆和导入的网盘清单加密保存在本机。对话按 30 天清理，偏好需单独删除。开启偏好共享后才会把最近 10 条偏好附给配置的模型。选择图片并发送会把图片交给该服务。系统助理入口不会自动上传屏幕。请勿将真实账号、网盘清单、对话、个人截图或签名材料提交到仓库。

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

本版本本地运行了 140 项单元测试，其中 138 项通过、2 项因上游未附带 `demo-app.osplugin` 和 `demo-native.osplugin` 跳过。另有 9 项模拟器测试通过。Lint 报告为 0 错误、257 警告、1 提示。测试覆盖偏好的增改删与敏感内容拒绝、风格、教学回放、课表导入入口、提醒预览和改期取消、小窗触控释放、本进程身份校验。它们不验证真实登录、通知到达或高权限服务授权。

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

从同一基线新建任务分支，每个分支只改一件事。以下示例从本次交付标签开始，后续迭代可改用最新的 `origin/feat/xiaou-android`。

```sh
git --no-pager fetch origin --tags
git --no-pager switch -c test/catalog-boundary v0.1.0-alpha01
python scripts/verify_android.py
```

提交时说明改动范围和测试结果，合并请求的目标选择 `feat/xiaou-android`。请勿覆盖既有标签或强推共享分支。修改应用后发布下一个试用包时同步递增 `app/build.gradle.kts` 中的 `versionCode` 和 `versionName`，验证通过后再创建新标签。

| 可独立分派的工作 | 从哪里开始 | 验收依据 |
| --- | --- | --- |
| DeepSeek · 补资料边界测试 | `app/src/test/java/com/openschedule/app/MaterialCatalogTest.kt` | 覆盖超限、非法日期、重复项、非网盘域名，使用合成数据 |
| DeepSeek · 核对指南与搜索词 | `app/src/main/java/com/openschedule/app/CampusResources.kt`、`CampusHome.kt` | 每条变更有学校公开来源，核对日期只在确实核对后更新 |
| 独立测试 · 排查课表异常 | `CampusSchedule.kt`、`CampusAssistantTest.kt` | 开学日、跨周、最后一周和假期查询均对照固定日期复现 |
| Opus · 审核权限和数据流 | `AssistantState.kt`、`AssistantApi.kt`、`CampusAccess.kt`、`CampusBrowser.kt` | 检查切换服务后旧对话隔离、撤权、取消和敏感字段处理，先给复现步骤再修复 |

真机验收请逐项记录设备系统、版本、复现步骤和结果。优先验证冷启动、三栏切换、校园网登录、课程周次和真实查分。再逐项验证通知、语音、悬浮、无障碍、Shizuku 和断开后的行为。问题记录中移除学号、姓名、凭据与会话信息。

## 上游与署名

- 基于 PanSomeone 的 [OpeningSchool](https://github.com/PanSomeone/OpeningSchool) 修改。原上游的[开发文档](docs/开发文档.md)可供参考，小U 的入口及版本以本分支为准。
- 助手包含 wangzan101 的 [Mika](https://github.com/wangzan101/Mika) 源码及改编组件，适用 Apache-2.0，详见 [来源](third_party/mika/ORIGIN)、[许可](third_party/mika/LICENSE) 和 [声明](third_party/mika/NOTICE)。
- Shizuku API 与 Provider 来自 [RikkaApps](https://github.com/RikkaApps/Shizuku-API)，适用 [MIT 许可](third_party/shizuku/LICENSE)。打包时会将署名和许可放在 APK 的 `assets/licenses/` 中。

## 开源许可

- 应用主体（`app`、`core`、`feature`、内置插件）：**AGPL-3.0**，全文见 [LICENSE](LICENSE)。
- 外部适配器协议与示例（`core/plugin-api`、`adapter/sample-external`）：**Apache-2.0**，全文见 [core/plugin-api/LICENSE](core/plugin-api/LICENSE)。
- 名称、Logo、应用图标、赞助二维码、截图：**保留所有权利**，不随代码许可授权。
- release 签名密钥、插件签名/审核、未来的云端服务：不公开或单独授权。
- 第三方依赖与数据署名（Open-Meteo、AreaCity 行政区划等）见 [NOTICE](NOTICE)。

完整分析与源码保护建议见 [docs/LICENSING.md](docs/LICENSING.md)。