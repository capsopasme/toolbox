#!/usr/bin/env python3
"""烘焙硬币两面的浮雕贴图：左半正面（日），右半反面（月）。

R、G = 表面法线的 x、y（0.5 为零；y 向上为正；存的是带符号的平方根，让平缓处精度更高），B = 磨砂程度（浮雕磨砂、底面镜面）。
依赖 numpy、scipy、Pillow 和 Noto Serif CJK Black（SIL OFL 1.1，只用到“正”“反”两个字的轮廓）。

    python3 tools/coin/bake.py
"""
import math
import pathlib

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage as ndi

TILE = 640                      # 成品每面的像素
S = TILE * 3                    # 绘制分辨率
R = S / 2
FONT = "/usr/share/fonts/opentype/noto/NotoSerifCJK-Black.ttc"
OUT = pathlib.Path(__file__).resolve().parents[2] / "app/src/main/res/drawable-nodpi/coin_relief.webp"

yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
X = (xx + 0.5 - R) / R
Y = -(yy + 0.5 - R) / R
RAD = np.hypot(X, Y)


def mask(draw_fn):
    im = Image.new("L", (S, S), 0)
    draw_fn(ImageDraw.Draw(im))
    return np.asarray(im) > 127


def px(x, y):
    return (R + x * R, R - y * R)


def raise_(m, height, bevel, dome=0.0):
    """把一块区域抬高：边缘是圆润的斜坡，dome 再让中间微微鼓起。单位都是硬币半径。"""
    d = ndi.distance_transform_edt(m).astype(np.float32) / R
    t = np.clip(d / bevel, 0, 1)
    h = height * np.sqrt(1 - (1 - t) ** 2)
    if dome:
        h += dome * (1 - np.exp(-d / (bevel * 5)))
    return h


def polar(r, a):
    return px(r * math.cos(a), r * math.sin(a))


def glyph(ch, size, cx, cy):
    f = ImageFont.truetype(FONT, int(size * R), index=2)

    def d(dr):
        l, t, r, b = dr.textbbox((0, 0), ch, font=f)
        x, y = px(cx, cy)
        dr.text((x - (l + r) / 2, y - (t + b) / 2), ch, fill=255, font=f)

    return mask(d)


def circle(cx, cy, r):
    return np.hypot(X - cx, Y - cy) < r


def common():
    """外圈：抛光的凸边和一圈珠点。"""
    h = np.zeros((S, S), np.float32)
    frost = np.zeros((S, S), np.float32)
    t = np.clip((RAD - 0.905) / 0.022, 0, 1)
    h += 0.050 * t * t * (3 - 2 * t)
    e = np.clip((RAD - 0.965) / 0.035, 0, 1)
    h -= 0.070 * e * e
    beads = np.zeros((S, S), bool)
    n = 88
    for i in range(n):
        a = 2 * math.pi * i / n
        beads |= circle(0.862 * math.cos(a), 0.862 * math.sin(a), 0.0155)
    h += raise_(beads, 0.018, 0.0155)
    return h, frost


def star(cx, cy, r, points=4, inner=0.34, turn=math.pi / 2):
    pts = []
    for i in range(points * 2):
        a = turn + math.pi * i / points
        q = r if i % 2 == 0 else r * inner
        pts.append(px(cx + q * math.cos(a), cy + q * math.sin(a)))
    return mask(lambda d: d.polygon(pts, fill=255))


def add(h, frost, m, height, bevel, dome=0.0, rough=1.0):
    h = h + raise_(m, height, bevel, dome)
    return h, np.maximum(frost, m * rough)


def heads():
    h, frost = common()
    # 十六道光芒：长短相间，尖端收窄，每道中间有一条棱
    for i in range(32):
        a = math.pi / 2 + 2 * math.pi * i / 32
        long = i % 2 == 0
        r0, r1 = 0.485, (0.800 if long else 0.665)
        w = 0.040 if long else 0.024
        pts = [polar(r0, a - w), polar(r0, a + w), polar(r1, a + 0.004), polar(r1, a - 0.004)]
        m = mask(lambda d: d.polygon(pts, fill=255))
        h, frost = add(h, frost, m, 0.030 if long else 0.022, 0.030)
    # 日轮：一圈细环围着微凸的圆面
    ring = (RAD < 0.462) & (RAD > 0.436)
    h, frost = add(h, frost, ring, 0.020, 0.012, rough=0.0)
    disc = RAD < 0.400
    dome = np.where(disc, 0.10 * np.sqrt(np.clip(1 - (RAD / 0.62) ** 2, 0, 1)) - 0.10 * math.sqrt(1 - (0.4 / 0.62) ** 2), 0)
    h += dome + raise_(disc, 0.016, 0.014)
    h, frost = add(h, frost, glyph("正", 0.50, 0, 0), 0.034, 0.016)
    return h, frost


def tails():
    h, frost = common()
    # 水面：下半部分三层波纹，由远到近越来越开阔
    inside = RAD < 0.815
    for k, (y0, amp, waves, lift) in enumerate([(-0.44, 0.020, 7, 0.012), (-0.555, 0.027, 5, 0.014), (-0.685, 0.034, 3.6, 0.016)]):
        crest = y0 + amp * np.sin(waves * math.pi * X + k * 1.9) - 0.16 * X * X
        m = inside & (Y < crest) & (Y > crest - 0.050 - 0.008 * k)
        h, frost = add(h, frost, m, lift, 0.022)
    # 弯月：两圆相减，环抱着“反”字
    moon = circle(0, 0.115, 0.610) & ~circle(0.215, 0.185, 0.480)
    h, frost = add(h, frost, moon, 0.030, 0.045, dome=0.028)
    for cx, cy, r in ((0.655, 0.300, 0.070), (0.560, 0.560, 0.044), (0.715, 0.055, 0.036)):
        h, frost = add(h, frost, star(cx, cy, r), 0.024, 0.024)
    h, frost = add(h, frost, glyph("反", 0.50, 0.205, 0.160), 0.034, 0.016)
    return h, frost


def pack(h, frost):
    h = ndi.gaussian_filter(h, S / TILE * 0.55)
    gy, gx = np.gradient(h)
    nx, ny = -gx * R, gy * R                       # 图像 y 向下，法线 y 取向上
    k = 1 / np.sqrt(nx * nx + ny * ny + 1)
    frost = ndi.gaussian_filter(frost.astype(np.float32), S / TILE * 0.6)
    img = np.stack([nx * k, ny * k, frost], -1)
    img[RAD > 1.02] = 0
    img = img.reshape(TILE, S // TILE, TILE, S // TILE, 3).mean((1, 3))
    img[..., :2] = np.sign(img[..., :2]) * np.sqrt(np.abs(img[..., :2])) * (127 / 255) + 128 / 255
    return np.clip(np.round(img * 255), 0, 255).astype(np.uint8)


if __name__ == "__main__":
    out = np.concatenate([pack(*heads()), pack(*tails())], 1)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(out).save(OUT, lossless=True, quality=100, method=6)
    print(OUT, OUT.stat().st_size // 1024, "KB")
