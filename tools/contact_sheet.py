#!/usr/bin/env python3
"""Tile screenshots into one labelled contact sheet so Claude looks at one small
image instead of several large ones.

Claude models bill an image as ceil(w/28) * ceil(h/28) visual tokens, up to
2576 px / 4784 tokens. A 1080x2400 phone shot is ~3.3k tokens; this sheet keeps
the long edge <= --max-edge (default 1568 px, so at most ~3.1k tokens for the
whole sheet). Only pixel size matters: PNG vs JPEG/WebP costs the same.

usage: python3 tools/contact_sheet.py a.png b.png ... [--cols 3] [--crop x,y,w,h] [--out sheet.png]
"""
import argparse, math, os
from PIL import Image, ImageDraw


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("images", nargs="+")
    ap.add_argument("--cols", type=int, default=0, help="0 = auto")
    ap.add_argument("--max-edge", type=int, default=1568)
    ap.add_argument("--crop", help="x,y,w,h crop applied to every image first (region you changed)")
    ap.add_argument("--out", default="/tmp/contact-sheet.png")
    a = ap.parse_args()

    imgs = []
    for p in a.images:
        im = Image.open(p).convert("RGB")
        if a.crop:
            x, y, w, h = map(int, a.crop.split(","))
            im = im.crop((x, y, x + w, y + h))
        imgs.append((os.path.basename(p), im))

    n = len(imgs)
    cols = a.cols or min(n, 4 if imgs[0][1].height >= imgs[0][1].width else 2)
    rows = math.ceil(n / cols)
    pad, lab = 6, 16
    mw = max(im.width for _, im in imgs)
    mh = max(im.height for _, im in imgs)
    s = min(1.0,
            (a.max_edge - pad * (cols + 1)) / (cols * mw),
            (a.max_edge - pad * (rows + 1) - rows * lab) / (rows * mh))
    cw, ch = max(1, int(mw * s)), max(1, int(mh * s))
    W, H = cols * cw + pad * (cols + 1), rows * (ch + lab) + pad * (rows + 1)
    sheet = Image.new("RGB", (W, H), (30, 30, 34))
    d = ImageDraw.Draw(sheet)
    for i, (name, im) in enumerate(imgs):
        r, c = divmod(i, cols)
        x, y = pad + c * (cw + pad), pad + r * (ch + lab + pad)
        t = im.copy()
        t.thumbnail((cw, ch), Image.LANCZOS)
        sheet.paste(t, (x, y + lab))
        d.text((x + 2, y + 2), name[:40], fill=(230, 230, 230))
    sheet.save(a.out)
    tok = math.ceil(W / 28) * math.ceil(H / 28)
    print(f"{a.out}: {W}x{H}px, {n} images, ~{tok} visual tokens (scale {s:.2f})")


if __name__ == "__main__":
    main()
