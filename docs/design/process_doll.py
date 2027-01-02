# -*- coding: utf-8 -*-
"""把四格绿幕人偶图处理成 4 张透明底状态 PNG（供小U App 使用）。仅用 Pillow。"""
import os
from PIL import Image

SRC = r"D:\work\xiaou-doll-build\doll\doll_sheet_raw.png"
OUT = r"D:\work\xiaou-doll-build\doll\out"
os.makedirs(OUT, exist_ok=True)

T0, T1 = 1.14, 1.30          # g/max(r,b) 比值：>=T1 判为绿幕，<=T0 判为角色
ALPHA_CUT = 12               # 低于该 alpha 直接透明

sheet = Image.open(SRC).convert("RGB")
S = sheet.size[0]
half = S // 2
cells = {
    "idle": (0, 0, half, half),
    "think": (half, 0, S, half),
    "happy": (0, half, half, S),
    "sleep": (half, half, S, S),
}


def key_cell(img):
    w, h = img.size
    px = list(img.getdata())
    out = []
    for (r, g, b) in px:
        m = r if r > b else b
        ratio = (g + 1.0) / (m + 1.0)
        # 暗部里带明显绿偏的像素是绿幕上的投影残留（角色暗部是棕/紫/黑，不会比 r/b 高出 9 以上）
        if m < 110 and g - m > 9:
            out.append((0, 0, 0, 0))
            continue
        if ratio >= T1:
            out.append((0, 0, 0, 0))
            continue
        if ratio <= T0:
            # 亮部中性色（白袜、白袖口）被绿幕反光染绿的，轻量去绿
            hi = max(r, g, b)
            lo = min(r, g, b)
            if hi > 150 and hi - lo < 45 and g >= r and g >= b:
                out.append((r, m, b, 255))
            else:
                out.append((r, g, b, 255))
            continue
        a = int(round(255 * (T1 - ratio) / (T1 - T0)))
        if a < ALPHA_CUT:
            out.append((0, 0, 0, 0))
            continue
        # 半透明边缘去绿溢色：绿通道压到 max(r,b)
        out.append((r, m, b, a))
    return Image.new("RGBA", (w, h)), out


def build(cell_img):
    _, data = key_cell(cell_img)
    rgba = Image.new("RGBA", cell_img.size)
    rgba.putdata(data)
    return rgba


keyed = {}
for name, box in cells.items():
    keyed[name] = build(sheet.crop(box))

bboxes = {}
for name, im in keyed.items():
    a = im.getchannel("A")
    bb = a.point(lambda v: 255 if v > ALPHA_CUT else 0).getbbox()
    bboxes[name] = bb
    print(name, "bbox", bb, "size", (bb[2] - bb[0], bb[3] - bb[1]))

CANVAS = 384
MARGIN = 6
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

# 预览图：白底 / 浅灰底 各一行，检查边缘与观感
prev = Image.new("RGB", (CANVAS * 4, CANVAS * 2), (255, 255, 255))
order = ["idle", "think", "happy", "sleep"]
for i, n in enumerate(order):
    prev.paste(finals[n], (i * CANVAS, 0), finals[n])
dark = Image.new("RGB", (CANVAS * 4, CANVAS), (32, 36, 44))
for i, n in enumerate(order):
    dark.paste(finals[n], (i * CANVAS, 0), finals[n])
prev.paste(dark, (0, CANVAS))
prev.save(os.path.join(OUT, "preview.png"))
print("preview saved")
