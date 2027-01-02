# 小U · 华中农业大学校园助手

**当前版本 0.1.0-alpha111（versionCode 148）· 课件离线 OCR 识别 + 公告自动采集 + AI 识图/转写接线** · Android 10 及以上（minSdk 29）· arm64-v8a · `com.youyou.xiaou`

基于 [Open School（开源大学）1.1.4](https://github.com/OpeningSchool/Open-School) 二次开发的社区项目，不是校方官方产品。采用 AGPL-3.0，见 [LICENSE](LICENSE)、[NOTICE](NOTICE)。

由**友友校园 · 狮山百事通团队**（第一作者：杨志胜，团队成员共同参与开发与维护）开发维护 · 联系：微信公众号「狮山百事通」、邮箱 1562602410@qq.com。

## 打开后能做什么

应用只有三栏：**课表 · 学堂 · 我的**。

- **课表**：教务导入、周/学期视图、考试自动入表、2026 到 2027 翻面与续篇分享卡、跨年烟花、期末作战图、教室与完整课程名在 7 列网格内直接可见。
- **学堂**：华农入口便当格、全局搜索直达办事指南与公告、待办本机提醒、社团广场、教材与学辅合并的资料库卡片、华农校历（iOS 分组白卡，可左右滑月）。
- **我的**：账号面板、隐私开关、回复风格、模型设置、成绩页 GPA 分级评语、朋友圈分享海报、更新与关于。
- **小游戏**：2048、记忆翻牌、反应挑战、跳一跳（华农地标）、华容道、推箱子、扫雷、井字棋、五子棋联机、中国象棋、围棋、点掉挂科，附小游戏商城与排行榜；全部离线可玩，记录只存本机。
- **助手**：蓝色小U 悬浮球、主动消息气泡、语音输入；需要用户自行配置 HTTPS 模型服务与密钥，支持 OpenAI 兼容、Claude、Gemini 三种协议。
- **校园服务**：校园卡、校园网站入口、长江雨课堂扫码登录、教务 CAS 免密自动填单；校内系统需校内网或 aTrust，校外会给出探测提示。

## 构建与校验

使用仓库自带的 Gradle Wrapper，JDK 25（JVM 目标 17），Android SDK Platform `android-37.0`，Build Tools `36.0.0`。

```sh
./gradlew.bat :app:assembleDebug      # Windows
./gradlew :app:assembleDebug          # macOS / Linux

python scripts/verify_android.py      # 单元测试 + Lint + APK 签名与体积校验
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。调试签名因构建机而异，不同密钥签出的包不能互相覆盖升级，升级前先备份本机数据。

## 发布口径

改版本只改三处，保持一致，别在多处手写：

| 位置 | 作用 |
| --- | --- |
| `app/build.gradle.kts` | `versionName`、`versionCode`，版本号规则 `0.1.0-alphaN`，versionCode 单调递增 |
| `update.json` | 应用内更新清单，指向最新 Release 的 APK 地址与 SHA-256 |
| `README.md` 版本行 | 对外说明当前版本 |

发版必须同时做三件事：打 `v<版本号>` 标签并发 GitHub Release、上传 APK、更新 `update.json` 并同步到 `main`。中间版本不再单独打标签，只在 [CHANGELOG.md](CHANGELOG.md) 与 Release 说明里记录。

## 分支约定

| 分支 | 规则 |
| --- | --- |
| `main` | 已发布版本，随时可下载安装；不直接提交业务代码 |
| `agent/<任务>` | 一个任务一条分支，从 `main` 拉出，合并前跑构建与测试门禁 |

一个任务一个 `git worktree`，不要在同一个工作目录里并行改多个任务。任务说明与验收边界写在 `docs/handoff/<任务>.md`，PR 只链这一份文档。规则全文见 [docs/WORKFLOW.md](docs/WORKFLOW.md) 与 [AGENTS.md](AGENTS.md)。

## 目录

| 路径 | 内容 |
| --- | --- |
| `app/` | 应用主壳、导航、页面装配 |
| `feature/` | 课表、学堂、我的等功能模块 |
| `core/` | 基础库、数据、UI 组件（含液态玻璃与卡片转场） |
| `adapter/`、`market/` | 配置适配与插件市场 |
| `minigames-sdk/` | 内置小游戏 SDK |
| `plugin/`、`plugins/` | 华农插件本体与插件容器 |
| `mika-app/`、`mika-core/` | 助手运行时（上游 Mika） |
| `server/`、`third_party/` | 服务端与第三方依赖 |
| `scripts/` | 构建校验脚本与专项素材备份（如 `scripts/drop2026/`） |
| `docs/` | 架构、插件规范、许可、工作流、交接与复盘文档 |

## 已知边界

- 校园卡、门户、评教等校内系统需要校内网或 aTrust；校外访问会给出提示，真机未全部复测。
- 长江雨课堂扫码登录按官方网页协议实现，仍需真实扫码复测；失败时请附 logcat 与最终 URL。
- 账号、模型配置、对话、记忆与导入清单全部本机加密保存，不上传。

## 致谢

课表与插件底座来自 Open School；界面与交互参考岱宗盒子（GPL-3.0）；助手运行时参考 Mika；雨课堂协议参考长江雨课堂网页版。完整清单见 [NOTICE](NOTICE) 与 [docs/LICENSING.md](docs/LICENSING.md)。
