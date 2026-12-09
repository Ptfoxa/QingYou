"""QingYou 启动器图标生成：插画母版 → 各密度 PNG。

输入：UI/icon/qingyou_new_icon.jpg（1440×1440 RGB 插画）
输出：
- app/src/main/res/mipmap-*/ic_launcher.png                  legacy 方形图标（内容约 85%，避免安装器圆角预览溢出）
- app/src/main/res/drawable-*/ic_launcher_foreground.png     adaptive 前景（108dp）
- app/src/main/res/drawable-*/ic_launcher_background.png     adaptive 纯白背景（108dp）

母版先按非白内容包围盒居中裁成正方形（adaptive 留 6% 边距，legacy 留约 18%），再按密度缩放。原图右侧的尾巴
会把视觉重心拉偏，居中裁切后图标内构图更稳。JPEG 白底会带少量 245～255 的噪声，
统一压成纯白，避免自适应图标的白底上出现方形色差边。
"""
import os

import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(ROOT, "UI", "icon", "qingyou_new_icon.jpg")
RES = os.path.join(ROOT, "app", "src", "main", "res")

CONTENT_THRESHOLD = 245
PADDING = 1.06          # adaptive 108dp 前景：内容约占 94%
LEGACY_PADDING = 1.18   # legacy 方形图标：内容约占 85%，给安装器圆角/圆形预览留边

# 密度 → (legacy launcher px, adaptive 108dp px)
DENSITY = {
    "mdpi": (48, 108),
    "hdpi": (72, 162),
    "xhdpi": (96, 216),
    "xxhdpi": (144, 324),
    "xxxhdpi": (192, 432),
}


def load_launcher_master(padding=PADDING):
    """插画 → 居中裁切的正方形白底母版（RGB）。"""
    img = Image.open(SRC).convert("RGB")
    arr = np.asarray(img).astype(np.uint8).copy()
    # JPEG 白底噪声归一：近白且低色偏的像素压成纯白
    chroma = arr.max(axis=2).astype(np.int16) - arr.min(axis=2).astype(np.int16)
    near_white = (arr.min(axis=2) >= 235) & (chroma <= 16)
    arr[near_white] = 255
    content = arr.min(axis=2) < CONTENT_THRESHOLD
    ys, xs = np.where(content)
    if len(xs) == 0:
        raise RuntimeError(f"launcher source has no visible content: {SRC}")
    cx = (int(xs.min()) + int(xs.max())) / 2.0
    cy = (int(ys.min()) + int(ys.max())) / 2.0
    side = int(max(int(xs.max()) - int(xs.min()) + 1,
                   int(ys.max()) - int(ys.min()) + 1) * padding + 0.5)
    left = int(round(cx - side / 2.0))
    top = int(round(cy - side / 2.0))
    canvas = Image.new("RGB", (side, side), (255, 255, 255))
    sx0, sy0 = max(0, left), max(0, top)
    sx1, sy1 = min(img.width, left + side), min(img.height, top + side)
    canvas.paste(Image.fromarray(arr, "RGB").crop((sx0, sy0, sx1, sy1)),
                 (sx0 - left, sy0 - top))
    return canvas


def save_rgb(img, dst_path, w, h):
    os.makedirs(os.path.dirname(dst_path), exist_ok=True)
    img.resize((w, h), Image.LANCZOS).save(dst_path, "PNG", optimize=True)
    print(f"{w}x{h}  {os.path.relpath(dst_path, ROOT)}")


def main():
    launcher = load_launcher_master(PADDING)
    legacy = load_launcher_master(LEGACY_PADDING)
    for dens, (launch_px, adapt_px) in DENSITY.items():
        save_rgb(legacy, os.path.join(RES, f"mipmap-{dens}", "ic_launcher.png"),
                 launch_px, launch_px)
        save_rgb(launcher, os.path.join(RES, f"drawable-{dens}", "ic_launcher_foreground.png"),
                 adapt_px, adapt_px)
        save_rgb(Image.new("RGB", (adapt_px, adapt_px), (255, 255, 255)),
                 os.path.join(RES, f"drawable-{dens}", "ic_launcher_background.png"),
                 adapt_px, adapt_px)
    print("done")


if __name__ == "__main__":
    main()
