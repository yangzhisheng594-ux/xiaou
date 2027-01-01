# 小U 玩家小游戏 SDK（H5 投稿开发包）

任何人（包括用豆包写的小游戏）都能给小U投稿自己的 H5 小游戏。通过审核后上架到「小U → 游戏 → 玩家小游戏」，带作者署名，可参与广告收益分成。

## 1. 一个最小的小游戏长什么样

```
my-game/
├── manifest.json   # 必填：身份信息
├── index.html      # 默认入口（可在 manifest.entry 改）
└── ...             # 其余 js / css / 图片，相对路径引用即可
```

`manifest.json`：

```json
{
  "id": "yourname.mygame",
  "name": "游戏名",
  "version": "1.0.0",
  "author": "作者名",
  "description": "一句话介绍",
  "entry": "index.html",
  "icon": "icon.png",
  "orientation": "portrait",
  "permissions": ["sound", "haptic", "score"],
  "network": false
}
```

| 字段 | 规则 |
| --- | --- |
| id | 3~41 位小写字母/数字/`.`/`-`/`_`，全局唯一，建议 `作者名.游戏名` |
| name / author | 1~16 个字 |
| version | `主.次.修` 三段数字，如 `1.0.0`，更新投稿必须比旧版高 |
| entry | 相对路径，必须在 zip 内存在 |
| icon | 可选，相对路径 |
| orientation | `portrait` / `landscape`，默认 portrait |
| permissions | 只支持 `sound` / `haptic` / `score` |
| network | 第一版必须 `false`（纯单机、离线可玩） |

直接从 `template/` 复制改最省事：`template/` 里就是一个完整可玩的小游戏（点点星光）。

## 2. 接入小U桥接（可选，但强烈建议）

宿主 WebView 注入全局对象 `window.XiaouGameBridge`。所有方法都可能不存在（比如用户浏览器预览），调用前判空 + try/catch。

| 方法 | 说明 |
| --- | --- |
| `ready()` | 游戏加载完成，可以开始时通知宿主 |
| `submitScore(score)` | 提交实时分数（数字） |
| `finishRun(score)` | 一局结束，宿主记录最高分并展示 |
| `bestScore()` | 返回本机历史最高分（数字） |
| `playSound(name, rate)` | 播放小U合成音效。`rate` 0.5~2.0 变调；`name` 见下表 |
| `haptic(type)` | 震动反馈：`tick` / `success` / `error` |
| `exit()` | 主动退出小游戏回到大厅 |

可用音效 `name`（与小U原生小游戏同一套合成音，不占包体）：

`BOING` `POP` `BLOOP` `SLIDE_UP` `SLIDE_DOWN` `BONK` `COIN` `SAD_TROMBONE` `TADA` `SQUEAK` `SWISH` `KNOCK` `CHIME` `CHOIR` `UH_OH` `TICK`

宿主还会调用你暴露的两个全局函数，请按需实现，保证切后台/回前台不丢局：

```js
window.pauseGame = function () { /* 暂停计时、停止 rAF */ };
window.resumeGame = function () { /* 恢复计时、继续 rAF */ };
```

### 音效开关（宿主统一管，作者不用自己做）

小U 有一个全局的「小游戏音效」开关：游戏大厅顶部 `全部音效开 / 全部静音`，每个游戏页右上角也有喇叭按钮，一键静音/恢复，状态记在本机，对所有原生小游戏和玩家小游戏同时生效。

- 用 `XiaouGameBridge.playSound(name, rate)` 发的声音会自动跟随这个开关，静音时直接不响，你不需要在游戏里再做开关按钮。
- 如果游戏里用了 `<audio>` / `<video>` 播放自己的音频，宿主在静音时会自动把它们静音并暂停，恢复音效后新播放的音频正常出声。
- 震动（`haptic`）不受音效开关影响。

## 3. 打包与体积限制

- 把所有文件打包成 `.zip`，**`manifest.json` 必须在 zip 根目录**（不要多包一层文件夹）。
- zip ≤ 5MB、解压后 ≤ 12MB、文件数 ≤ 200。
- 不允许 `..`、绝对路径、反斜杠、盘符等路径穿越。
- 禁止联网请求（`network: false`），宿主会拦截一切外部地址。
- 包体越小越容易过审，图片建议压缩或直接用 Canvas 画。

## 4. 本地自测（不用等上架）

1. 在手机上打开「小U → 游戏 → 玩家小游戏 → 我要投稿」。
2. 选择打好的 zip，App 先做规则预检（格式、体积、manifest），通过后直接进入试玩。
3. 试玩没问题，在弹出的投稿框里留联系方式提交，进入人工审核。

## 5. 审核与收益

见 [`投稿说明.md`](./投稿说明.md)。要点：人工审核、通过后署名上架；接入广告后按广告净收入 50% 分给作者、月结。

## 6. 目录说明

```
minigames-sdk/
├── README.md          # 本文件：SDK 与开发规范
├── 投稿说明.md         # 投稿流程、审核标准、收益分成
└── template/          # 可直接运行的最小模板（点点星光）
    ├── manifest.json
    └── index.html
```