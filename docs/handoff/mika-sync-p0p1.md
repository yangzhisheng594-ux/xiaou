# Mika 上游同步 P0/P1 · 交接（2027-01-01，分支 agent/mika-sync）

## 现象

本地 vendor 基线为 Mika v0.1.72（`cf4a1ee`），落后上游 v0.1.73 / v0.1.74 + HEAD。本轮按 `docs/Mika上游同步-调研与纳入清单-2026-12-31.md` 的 P0 七项、P1 七项挑选可独立移植的上游修复，直接打到 `mika-core/`、`mika-app/`。

## 已确认事实（本轮已移植）

| 清单 # | 上游 commit | 内容 | 本地文件 |
| --- | --- | --- | --- |
| P0-4 | `8301c028` | 付款闸误判：「5000+人付款」「分期付款」「现货购买」不再当作要付款 | `core/safety/gate/IrreversibleDetector.kt` + 单测 |
| P0-6 | `df22fe9c` | 生图/视频/音频工具：文件名、首帧路径先校验再扣费（#1701） | `core/cap/{audio,image,video}/*Tools.kt` + 单测 |
| P0-2 | `f906d0bd`（前半） | Android 14+ 熄屏后继续读屏 | `mika-app/cap/phone/shell/ScreenOffFocus.kt`、`ShellService.kt` |
| P0-5 | `f906d0bd`（后半）+ `f90bff21` | 沙箱启动失败能认出并带原因；PRoot seccomp 加速起不来时自动关掉 | `mika-app/cap/sandbox/{AndroidSandbox,ProcRunner,RootfsInstaller}.kt`、新增 `ProotAcceleration.kt` |
| P1-12 | `216d7a83`、`252bc6b8` | 日程/联系人局部更新：没给的字段沿用原值（只改开始时间不缩成一小时、只改公司不清职位、只改生日不删纪念日） | `mika-app/cap/phonedata/{CalendarData,PhoneDataSupport,CommsData}.kt` |
| P1-11 | `8fbfd983` + `a1da6f0c` | 全角半角读回统一归一：输入法通道读回、动作效果读回、树外自绘框核对 | `mika-app/cap/phone/a11y/TextInput.kt`、`core/screen/uistate/{Accuracy,ActionEffect,UnseenField}.kt`、`core/cap/phone/TypingPacing.kt` + 单测 |
| P1-14 | `46389560` | 自检按依赖关系并行跑 | `core/selfcheck/{SelfCheck,SelfCheckRunner}.kt`、`mika-app/selfcheck/AndroidSelfCheck.kt` + 单测 |
| P1-10 | `b2cbdfb5` + `9499d36d` | 桌面版网页上手指拖不动只听鼠标的控件（滑块验证等）：接管时补发手指鼠标事件 | 新增 `mika-app/cap/web/FingerMouse.kt`，改 `cap/web/{WebInput,WebTab}.kt` |

## 未移植（原因）

| 清单 # | 上游 commit | 原因 |
| --- | --- | --- |
| P0-1 | `425bcb91` | 依赖上游 `d76a440a` 的模型层 `OptionalFields` 重构（四种协议），本地 v0.1.72 模型层结构不同，不能直接打补丁 |
| P0-3 | `c6d6f9df`、`eed671f8`、`14b006ca`、`d67e4dc1`、`8e9b09c5`、`8d3afdda`、`02d3f678`、`91c6f431`、`54183e50`、`c0b7ecec`、`f49b3ec3`、`7c2aa1e1` 等 | 11+ 个 commit 叠在 `phone_collect` 上，需逐条核对本地收集路径，本轮未做 |
| P0-5（CLI 截断） | `4e79454c` | 改的是 `companions/mika/scripts/mika_cli.py`，小U 未 vendor 这一块 |
| P0-7 | `d76a440a` 内 + `25398044` | 备份上限统一 / 失败不丢旧备份属 `d76a440a` 大重构；`25398044` 清理暂存依赖本地没有的 spool 机制 |
| P1-8 | `a473c1c4`（后续 `7b4b6e6a`） | 只读工具并发框架，本轮未做 |
| P1-9 | `3c8ae820`、`e9486831` | 依赖上游后来的 `DeskTurn` / `availableDeskParent` / `reportScheduled` 所需 Turn 字段与字符串资源，本地 v0.1.72 没有 |
| P1-13 | `204a9623`、`25398044` | 依赖本地没有的 `core/screen/words`（UiWords 多语言词库）与 spool 机制，已回退 |

## 待验证假设

- `mika-core` 全量单测在 Windows 下有 117 个既有失败（`workspace/sandbox/prompt/wechat/agent` 等 28 个测试类），与本次改动无关，Linux/CI 上应为绿。
- 手机端无障碍熄屏读屏、沙箱 PRoot 加速关闭需真机验证。

## 验收标准

- `.\gradlew.bat :mika-core:test`：本轮改动/新增的 8 个测试类 0 失败（AudioToolsTest 7 / ImageToolsTest 8 / VideoGenerationTest 31 / IrreversibleDetectorTest 33 / SelfCheckRunnerTest 14 / TypingPacingTest 10 / ActionEffectTest 17 / UnseenFieldTest 10）。
- `.\gradlew.bat :mika-app:compileDebugKotlin :adapter:mika:compileDebugKotlin` BUILD SUCCESSFUL。

## 禁止改动范围

- 不把 Mika 类泄漏进 `app/`；适配层改动只留 `adapter/mika/`。
- 本轮不改版本号、不出包。
