#!/usr/bin/env python3
"""Generate custom Cinderwatch XR 3D spatial launcher icons (obsidian keep + blazing ember beacon)."""
import math
import os
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')


def make_background(size=512):
    img = Image.new('RGBA', (size, size), (9, 11, 17, 255))
    px = img.load()
    cx, cy = size * 0.5, size * 0.56
    for y in range(size):
        for x in range(size):
            dx = (x - cx) / (size * 0.52)
            dy = (y - cy) / (size * 0.52)
            d = math.hypot(dx, dy)
            # Warm ember radial glow rising from deep night obsidian
            glow = max(0.0, 1.0 - d * 1.05) ** 2.2
            r = int(min(255, 11 + glow * 135))
            g = int(min(255, 13 + glow * 54))
            b = int(min(255, 22 + glow * 16))
            # Subtle vignette
            vig = max(0.35, 1.0 - max(0.0, d - 0.55) * 0.9)
            px[x, y] = (int(r * vig), int(g * vig), int(b * vig), 255)

    draw = ImageDraw.Draw(img)
    # Stone keep battlements silhouette at bottom
    stone_dark = (22, 24, 34, 255)
    stone_lit = (54, 44, 40, 255)
    b_top = int(size * 0.66)
    draw.rectangle([0, b_top, size, size], fill=stone_dark)
    # Keep tower pedestal in center
    tw = int(size * 0.34)
    tx0 = (size - tw) // 2
    draw.rectangle([tx0, int(size * 0.54), tx0 + tw, size], fill=(32, 30, 38, 255))
    draw.rectangle([tx0 + 8, int(size * 0.54), tx0 + tw - 8, int(size * 0.57)], fill=stone_lit)
    # Crenellations (battlements)
    merlon_w = size // 11
    for i in range(0, 11, 2):
        mx = i * merlon_w + 6
        draw.rectangle([mx, b_top - int(size * 0.065), mx + merlon_w - 8, b_top + 4], fill=stone_dark)
    # Warm aged-brass circular border ring
    pad = int(size * 0.055)
    draw.ellipse([pad, pad, size - pad, size - pad], outline=(138, 106, 58, 210), width=max(4, size // 56))
    return img


def make_flame_layer(size=512):
    # Soft glow halo behind pixel flame
    halo = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    hd = ImageDraw.Draw(halo)
    cx, cy = size // 2, int(size * 0.44)
    hd.ellipse([cx - int(size * 0.28), cy - int(size * 0.28), cx + int(size * 0.28), cy + int(size * 0.28)], fill=(255, 128, 42, 130))
    halo = halo.filter(ImageFilter.GaussianBlur(radius=size * 0.085))

    # Crisp pixel-art beacon flame (matches Cinderwatch's iconic 16x16 favicon & fire aesthetic!)
    fg = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(fg)
    grid = 16
    cell = size / grid

    outer = [
        (7, 2), (8, 2),
        (7, 3), (8, 3),
        (6, 4), (7, 4), (8, 4), (9, 4),
        (6, 5), (7, 5), (8, 5), (9, 5),
        (5, 6), (6, 6), (7, 6), (8, 6), (9, 6), (10, 6),
        (5, 7), (6, 7), (7, 7), (8, 7), (9, 7), (10, 7),
        (4, 8), (5, 8), (6, 8), (7, 8), (8, 8), (9, 8), (10, 8), (11, 8),
        (4, 9), (5, 9), (6, 9), (7, 9), (8, 9), (9, 9), (10, 9), (11, 9),
        (4, 10), (5, 10), (6, 10), (7, 10), (8, 10), (9, 10), (10, 10), (11, 10),
        (5, 11), (6, 11), (7, 11), (8, 11), (9, 11), (10, 11),
        (6, 12), (7, 12), (8, 12), (9, 12),
    ]
    mid = [
        (7, 5), (8, 5),
        (6, 6), (7, 6), (8, 6), (9, 6),
        (6, 7), (7, 7), (8, 7), (9, 7),
        (5, 8), (6, 8), (7, 8), (8, 8), (9, 8), (10, 8),
        (5, 9), (6, 9), (7, 9), (8, 9), (9, 9), (10, 9),
        (6, 10), (7, 10), (8, 10), (9, 10),
        (7, 11), (8, 11),
    ]
    core = [
        (7, 7), (8, 7),
        (6, 8), (7, 8), (8, 8), (9, 8),
        (6, 9), (7, 9), (8, 9), (9, 9),
        (7, 10), (8, 10),
    ]
    embers = [(3, 5), (12, 4), (4, 3), (11, 6), (13, 8), (2, 7)]

    def put_cells(cells, color, scale=0.82, dy=-0.04):
        ox = size * (1 - scale) * 0.5
        oy = size * (1 - scale) * 0.5 + size * dy
        cs = cell * scale
        for gx, gy in cells:
            x0 = int(round(ox + gx * cs))
            y0 = int(round(oy + gy * cs))
            x1 = int(round(ox + (gx + 1) * cs))
            y1 = int(round(oy + (gy + 1) * cs))
            draw.rectangle([x0, y0, x1, y1], fill=color)

    # Brazier bowl under the flame
    brazier = [(5, 12), (6, 12), (7, 12), (8, 12), (9, 12), (10, 12), (6, 13), (7, 13), (8, 13), (9, 13)]
    put_cells(brazier, (112, 86, 48, 255))
    put_cells([(6, 12), (7, 12), (8, 12), (9, 12)], (232, 176, 74, 255))

    put_cells(outer, (238, 114, 44, 255))
    put_cells(mid, (255, 178, 74, 255))
    put_cells(core, (255, 240, 184, 255))
    put_cells(embers, (255, 196, 104, 235))

    return Image.alpha_composite(halo, fg)


def main():
    bg = make_background(512)
    fg = make_flame_layer(512)
    combined = Image.alpha_composite(bg, fg)

    targets = [
        (os.path.join(RES, 'mipmap-xxxhdpi', 'ic_spatial_launcher.png'), combined),
        (os.path.join(RES, 'drawable', 'ic_launcher_foreground.png'), fg),
        (os.path.join(RES, 'drawable', 'icon_3d_layer_0.png'), bg),
        (os.path.join(RES, 'drawable', 'icon_3d_layer_1.png'), fg),
    ]
    for path, im in targets:
        os.makedirs(os.path.dirname(path), exist_ok=True)
        # Preserve original dimensions if file exists and is smaller/different
        if os.path.exists(path):
            with Image.open(path) as old:
                w, h = old.size
            out = im.resize((w, h), Image.Resampling.LANCZOS) if (w, h) != im.size else im
        else:
            out = im
        out.save(path, 'PNG')
        print(f'Wrote {path} ({out.size[0]}x{out.size[1]})')


if __name__ == '__main__':
    main()
