# 小U 多窗口协作工作流（2027-01-01 版）

依据 2026-12-31 多窗口并行开发复盘制定，复盘全文见 [reports/2026-12-31-多窗口并行开发复盘.md](reports/2026-12-31-多窗口并行开发复盘.md)。目标：每个窗口拿到可验证目标，少返工、少烧 token。

## 四层结构

### 1. 仓库层：单一事实源

- `main` = 当前已发布版本的代码，任何时候 clone 下来都能构建出 README 写的那一版。
- 分支只保留 `main` 与进行中的 `agent/<任务>`；一次性迁移/修复分支合并后删除，删除前打 `archive/<分支名>` 标签留档。
- 标签只打发布版 `v0.1.0-alphaN`；上游标签保留原名供追溯，不参与本应用发布。
- 版本三处一致：`app/build.gradle.kts`、`update.json`、`README.md` 版本行；历史变更记在 `CHANGELOG.md`。
- 一次任务一个 PR，用 `.github/pull_request_template.md`。

### 2. 单任务层：任务卡 + worktree

开工前把下面四要素写进任务卡（或 `docs/handoff/<任务>.md` 顶部），缺一条不开工：

| 要素 | 要求 |
| --- | --- |
| 预期结果 | 可观察、可复现的验收标准 |
| 允许改的文件 | 白名单，白名单外不动 |
| 前置依赖 | 分支、PR、接口或另一任务 |
| 验收命令 | 至少一条自动命令，UI 任务补截图/复现步骤 |

隔离命令（Windows PowerShell 示例）：

```powershell
git fetch origin
git worktree add D:\work\xiaou-<任务> -b agent/<任务> origin/main
```

禁止：在 `main` 上直接提交、多窗口共用同一目录、跨任务 `git stash`。未完成的工作必须 commit 到自己分支并 push。

### 3. 交接层：一份文档一个入口

每个任务（完成或中断）都留 `docs/handoff/<任务>.md`，用 [handoff/TEMPLATE.md](handoff/TEMPLATE.md)：现象 / 已确认事实 / 待验证假设 / 验收标准 / 禁止改动范围。PR 与聊天只链这一份，不重复讲背景，省 token 省在上下文重述上。

### 4. 个人层：控制并行度

- 一次最多派 2 个互不碰同一文件的任务；队列里还有等复核的分支时，先清队列再派新活。
- 报障用固定模板，一次只说一件事：版本 / 位置 / 复现步骤 / 实际现象 / 期望现象 / 只改什么 / 别动什么 / 验收标准 / 要不要出包。
- 每条问题先问「这是不是架构问题」：是就先改架构再改 UI。

## 开工检查清单（窗口进入时照抄执行）

1. `git fetch origin && git log -5 origin/main`：确认当前主线版本与最近提交。
2. 读 `README.md`、`AGENTS.md`、本文件、与任务相关的 `docs/handoff/*.md`。
3. 核对任务卡四要素是否齐全；不齐先问，不开工。
4. 建 worktree 与分支，开工。
5. 改完跑验收命令，把输出贴进 PR；更新 handoff 文档。
6. 合并后删分支（或打 `archive/` 标签再删），同步更新 `CHANGELOG.md`。

## 发布流程

1. 合并所有本版任务到 `main`，确认 `main` 可构建。
2. 改三处版本：`app/build.gradle.kts`（versionCode +1，versionName `0.1.0-alphaN`）、`README.md` 版本行。
3. 构建 APK，跑 `python scripts/verify_android.py`，记下 SHA-256 与体积。
4. 打标签 `v0.1.0-alphaN`，发 Release（标题带版本号与主题，正文列变更），上传 APK。
5. 提交 `update.json`（新版本号、APK 地址、SHA-256）到 `main`。
6. 在 `CHANGELOG.md` 顶部加一条记录，格式：`## v0.1.0-alphaN（YYYY-MM-DD）` + 3~6 条变更。

## 反复修不好时的止损规则

同一问题连续两轮没修好，不再换实现，先按四条根因排查并写结论：需求是否只是症状？哪里的事实源过期？缺少哪条门禁？隔离是否出错？结论写进 handoff 后再动手。

## CI 门禁

已启用：`.github/workflows/android-ci.yml`（workflow 名 `Android CI`，job `verify`），`pull_request` 与 `push main` 触发，跑 `python3 scripts/verify_android.py`（编译 + 单测 + lint + APK 检查）。gh 令牌已补 `workflow` scope。以下为 workflow 内容存档：

```yaml
name: Android CI

on:
  pull_request:
  push:
    branches: [main]

concurrency:
  group: android-ci-${{ github.ref }}
  cancel-in-progress: true

jobs:
  verify:
    runs-on: ubuntu-latest
    timeout-minutes: 60
    steps:
      - uses: actions/checkout@v4

      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '25'

      - name: Install SDK platform and build-tools
        run: |
          SDKM="$(command -v sdkmanager || echo "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager")"
          yes | "$SDKM" --licenses > /dev/null || true
          "$SDKM" "platforms;android-37.0" "build-tools;36.0.0"

      - name: Make gradlew executable
        run: chmod +x gradlew

      - name: Compile, unit tests, lint, APK check
        run: python3 scripts/verify_android.py
```
