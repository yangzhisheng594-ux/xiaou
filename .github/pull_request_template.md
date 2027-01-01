## 任务卡（缺一项不合）

- 对应 handoff：`docs/handoff/<任务>.md`
- 分支 / worktree：
- 预期结果（可验收）：
- 允许改的文件：
- 前置依赖：
- 验收命令与最近一次输出：

## 改动摘要

<!-- 3 条以内，只写做了什么，不贴背景 -->

## 自检清单

- [ ] 只改了任务卡白名单内的文件
- [ ] 未破坏 `AGENTS.md` 第 4 节产品硬约束（课表 7 列网格、三栏结构、设计语言、版本三处一致）
- [ ] 已跑验收命令并把输出贴在上面（至少 `:app:compileDebugKotlin` 与 `:app:testDebugUnitTest`，或 `python scripts/verify_android.py`）
- [ ] 已更新 `docs/handoff/<任务>.md`（现象 / 已确认事实 / 待验证假设 / 验收标准 / 禁止改动范围）
- [ ] 版本号有变化时，三处已同步且 `CHANGELOG.md` 已加记录
- [ ] UI 改动附了截图或复现步骤
