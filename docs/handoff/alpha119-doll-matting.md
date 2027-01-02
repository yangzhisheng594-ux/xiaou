# alpha119 · 人偶抠像补洞

- 任务名：`agent/alpha119-doll-matting`
- 分支 / worktree：`agent/alpha119-doll-matting` @ `D:\work\xiaou-alpha119`
- 对应版本：`0.1.0-alpha119`（versionCode `156`）
- 状态：已完成
- 日期与窗口：2027-01-02

## 1. 现象

用户截图红圈标出课表右下角静置打坐人偶底部残缺：深色裤腿和袜口出现像被挖掉的白色缺口与碎边，看着像人偶少了一块。用户问“为什么人偶残缺了？”，并要求直接修复并装机。

## 2. 已确认事实

- 检查 `app/src/main/res/drawable-nodpi/doll_sleep.png` 的 alpha 通道：角色内部大面积镂空（idle 1938 / think 1925 / happy 2909 / sleep 2313 个旧版近透明像素被重新补实），位置对应深色裤子底部、绿色衣襟/腰带。
- 根因在 `docs/design/process_doll.py` 旧版抠像规则：按 `g/max(r,b)` 比值并把 `m < 110 && g - m > 9` 一律判透明。深色裤子/袜口被绿幕反光染绿的像素、以及衣服原生的青绿色饰边（采样 gex 仅 10–18）被误判成绿幕；这些像素变透明后透出白色页面，肉眼就像底图残缺，并非新包又贴了白底。
- 源图 `docs/design/doll-source.jpg` 中打坐人偶底部本身完整；背景阴影的 gex 约 87–130，而角色暗部/饰边 gex ≤ 28，可用绿通道绝对超出值区分。

## 3. 待验证假设

无。

## 4. 验收标准

1. 四态 PNG 角色内部无透明镂空：新脚本按 `g-max(r,b) <= 28` 判角色、`>= 60` 判背景，再从四边对非不透明像素做 flood fill；被角色包住的低 alpha 区域强制恢复不透明并还原原色。— 输出 PNG 已核对，alpha 补实数量 idle 1938 / think 1925 / happy 2909 / sleep 2313。
2. 打坐底部完整：`doll_sleep.png` 合成到白底/深底检查，裤腿、袜口、绿色饰边均完整；轮廓 2px 去绿溢色。— `build/doll-preview.png` 通过。
3. 开心状态三颗黄色星星保留：仅保留最大连通块 + 黄色星星块，去掉地面阴影碎点。— 预览通过。
4. 自动验证：`python scripts/verify_android.py` → BUILD SUCCESSFUL；Unit tests `{'tests': 296, 'failures': 0, 'errors': 0, 'skipped': 3}`；lint `0 errors`。
5. 发版：`:app:assembleSheetRelease :app:assemblePocketRelease` 成功，签名后安装一加13并核对 versionCode 156 / versionName `0.1.0-alpha119-sheet`。

## 5. 禁止改动范围

- 不调用任何生图工具；不重画人偶，不改角色造型、四态设计、Pod 姿态与动效代码（`AssistantDoll.kt` 未改）。
- 不改课表、三栏结构、主色、Logo 与设计语言。
- 只改四张 `doll_*.png` 与 `docs/design/process_doll.py`，以及版本三处/CHANGELOG/本交接文档。

## 6. 变更与遗留

- 改动文件：
  - `app/src/main/res/drawable-nodpi/doll_idle.png`、`doll_think.png`、`doll_happy.png`、`doll_sleep.png`：重新抠像输出。
  - `docs/design/process_doll.py`：改为仓库相对路径，按 gex 抠像 + 四边连通域填充 + 最大块/星星保留 + 轮廓去绿溢色。
  - 版本三处 `app/build.gradle.kts`（156 / 0.1.0-alpha119）、`README.md`、`update.json`（sha256 `18b3d5e5913ec1322828f1c7df7eccbb7c0f411053626051b1edf3174fa32993`，size 33581283）与 `CHANGELOG.md`。
- 已知未覆盖项：真机打坐态需静置 45 秒才会出现；安装后需真机截图复核，其余状态以 `build/doll-preview.png` 与 alpha 检查为准。
