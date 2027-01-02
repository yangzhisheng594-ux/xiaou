# -*- coding: utf-8 -*-
"""把 docs/design/doll-source.jpg 的四格绿幕人偶处理成 4 张透明底状态 PNG（供小U App 使用）。仅用 Pillow。

旧脚本按 g/max(r,b) 比值抠像，会把深色裤子/袜子被绿幕反光染绿的像素、以及衣服原生的绿色饰边误判为绿幕，
在角色内部抠出透明洞（页面白底透出来就像人偶残缺）。这里改为按绿通道绝对超出值 g-max(r,b) 抠像，
并从四边做连通域填充：只有与外部连通的低 alpha 区域才算背景，被角色包住的绿色饰边/暗部保持不透明。
"""
import os
from collections import deque
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = os.path.join(ROOT, "docs", "design", "doll-source.jpg")
OUT = os.path.join(ROOT, "app", "src", "main", "res", "drawable-nodpi")
PREVIEW = os.path.join(ROOT, "build", "doll-preview.png")

GEX_SOLID = 28       # g - max(r,b) 低于此值：完全属于角色（暗部/绿色饰边/反光）
GEX_CLEAR = 60       # 高于此值：完全属于绿幕背景
ALPHA_CUT = 12       # 低于该 alpha 直接透明
CANVAS = 384
MARGIN = 6


def key_cell(img):
    w, h = img.size
    src = list(img.getdata())
    n = w * h
    alpha = [0] * n
    rgb = list(src)
    for i, (r, g, b) in enumerate(src):
        m = r if r > b else b
        gex = g - m
        if gex <= GEX_SOLID:
            alpha[i] = 255
        elif gex >= GEX_CLEAR:
            alpha[i] = 0
        else:
            a = int(round(255 * (GEX_CLEAR - gex) / (GEX_CLEAR - GEX_SOLID)))
            if a < ALPHA_CUT:
                alpha[i] = 0
            else:
                alpha[i] = a
                rgb[i] = (r, m, b)

    # 从四边沿非不透明像素做 flood fill；凡是没有和外部连通的低 alpha 区域都是角色内部，必须保持不透明。
    outside = bytearray(n)
    q = deque()
    for x in range(w):
        for y in (0, h - 1):
            i = y * w + x
            if alpha[i] < 255 and not outside[i]:
                outside[i] = 1
                q.append(i)
    for y in range(h):
        for x in (0, w - 1):
            i = y * w + x
            if alpha[i] < 255 and not outside[i]:
                outside[i] = 1
                q.append(i)
    while q:
        i = q.popleft()
        x = i % w
        for j in (i - w, i + w, i - 1 if x > 0 else -1, i + 1 if x < w - 1 else -1):
            if 0 <= j < n and not outside[j] and alpha[j] < 255:
                outside[j] = 1
                q.append(j)
    for i in range(n):
        if not outside[i] and alpha[i] < 255:
            alpha[i] = 255
            rgb[i] = src[i]

    # 保留最大连通角色块，以及开心状态的黄色星星装饰；丢掉地面阴影残留的小碎点。
    seen = bytearray(n)
    comps = []
    for start in range(n):
        if seen[start] or alpha[start] <= 128:
            continue
        comp = []
        q = deque([start])
        seen[start] = 1
        while q:
            i = q.popleft()
            comp.append(i)
            x = i % w
            for j in (i - w, i + w, i - 1 if x > 0 else -1, i + 1 if x < w - 1 else -1):
                if 0 <= j < n and not seen[j] and alpha[j] > 128:
                    seen[j] = 1
                    q.append(j)
        comps.append(comp)
    comps.sort(key=len, reverse=True)
    keep = bytearray(n)
    for idx, comp in enumerate(comps):
        if idx == 0 or (len(comp) >= 400 and sum(src[i][0] for i in comp) > 200 * len(comp)
                        and sum(src[i][1] for i in comp) > 150 * len(comp)
                        and sum(src[i][2] for i in comp) < 140 * len(comp)):
            for i in comp:
                keep[i] = 1
    for i in range(n):
        if alpha[i] > 0 and not keep[i]:
            x = i % w
            if any(0 <= j < n and keep[j] for j in (i - w, i + w, i - 1 if x > 0 else -1, i + 1 if x < w - 1 else -1)):
                continue
            alpha[i] = 0

    # 只对轮廓边缘 2px 去绿溢色（裤子/袜口被绿幕反光的绿边）；内部原生绿色饰边不动。
    ring = bytearray(n)
    for i in range(n):
        if alpha[i] <= 0 or outside[i]:
            continue
        x = i % w
        if any(0 <= j < n and outside[j] for j in (i - w, i + w, i - 1 if x > 0 else -1, i + 1 if x < w - 1 else -1)):
            ring[i] = 1
    for _ in range(2):
        nxt = bytearray(ring)
        for i in range(n):
            if ring[i] or alpha[i] <= 0 or outside[i]:
                continue
            x = i % w
            if any(0 <= j < n and ring[j] for j in (i - w, i + w, i - 1 if x > 0 else -1, i + 1 if x < w - 1 else -1)):
                nxt[i] = 1
        ring = nxt
    for i in range(n):
        if ring[i] and alpha[i] > 0:
            r, g, b = rgb[i]
            m = r if r > b else b
            if g > m:
                rgb[i] = (r, m, b)

    out = Image.new("RGBA", (w, h))
    out.putdata([(rgb[i][0], rgb[i][1], rgb[i][2], alpha[i]) for i in range(n)])
    return out


def main():
    os.makedirs(OUT, exist_ok=True)
    os.makedirs(os.path.dirname(PREVIEW), exist_ok=True)
    sheet = Image.open(SRC).convert("RGB")
    S = sheet.size[0]
    half = S // 2
    cells = {
        "idle": (0, 0, half, half),
        "think": (half, 0, S, half),
        "happy": (0, half, half, S),
        "sleep": (half, half, S, S),
    }
    keyed = {name: key_cell(sheet.crop(box)) for name, box in cells.items()}

    bboxes = {}
    for name, im in keyed.items():
        bb = im.getchannel("A").point(lambda v: 255 if v > ALPHA_CUT else 0).getbbox()
        bboxes[name] = bb
        print(name, "bbox", bb, "size", (bb[2] - bb[0], bb[3] - bb[1]))

    max_h = max(bb[3] - bb[1] for bb in bboxes.values())
    max_w = max(bb[2] - bb[0] for bb in bboxes.values())
    scale = min((CANVAS - 2 * MARGIN) / max_h, (CANVAS - 2 * MARGIN) / max_w)
    print("scale", round(scale, 4), "maxH", max_h, "maxW", max_w)

    finals = {}
    for name, im in keyed.items():
        bb = bboxes[name]
        crop = im.crop(bb)
        nw = max(1, int(round(crop.size[0] * scale)))
        nh = max(1, int(round(crop.size[1] * scale)))
        resized = crop.resize((nw, nh), Image.LANCZOS)
        canvas = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
        x = (CANVAS - nw) // 2
        y = CANVAS - 4 - nh
        canvas.alpha_composite(resized, (x, y))
        path = os.path.join(OUT, f"doll_{name}.png")
        canvas.save(path, optimize=True)
        finals[name] = canvas
        print("saved", path, os.path.getsize(path), (nw, nh), "at", (x, y))

    # 预览图：白底 / 浅灰底 / 深底各一行，检查边缘与完整性
    order = ["idle", "think", "happy", "sleep"]
    prev = Image.new("RGB", (CANVAS * 4, CANVAS * 3), (255, 255, 255))
    for i, n in enumerate(order):
        prev.paste(finals[n], (i * CANVAS, 0), finals[n])
    light = Image.new("RGB", (CANVAS * 4, CANVAS), (242, 243, 245))
    for i, n in enumerate(order):
        light.paste(finals[n], (i * CANVAS, 0), finals[n])
    prev.paste(light, (0, CANVAS))
    dark = Image.new("RGB", (CANVAS * 4, CANVAS), (32, 36, 44))
    for i, n in enumerate(order):
        dark.paste(finals[n], (i * CANVAS, 0), finals[n])
    prev.paste(dark, (0, CANVAS * 2))
    prev.save(PREVIEW)
    print("preview saved", PREVIEW)


if __name__ == "__main__":
    main()
