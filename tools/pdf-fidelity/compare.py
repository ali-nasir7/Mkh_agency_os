"""Pixel comparison of a rendered PDF against the reference PDF.

Masks are regions where the output intentionally differs (documented in docs/06).
Prints the share of differing pixels outside the masks and writes a diff image.
"""
import json
import sys

import pymupdf
from PIL import Image, ImageChops

ref, out, diff_png = sys.argv[1:4]
masks = json.loads(sys.argv[4]) if len(sys.argv) > 4 else []
DPI = 110


def raster(path):
    pix = pymupdf.open(path)[0].get_pixmap(dpi=DPI)
    return Image.frombytes("RGB", (pix.width, pix.height), pix.samples).convert("L")


a, b = raster(ref), raster(out)
d = ImageChops.difference(a, b).point(lambda v: 255 if v > 48 else 0)
s = DPI / 72
for x0, y0, x1, y1 in masks:
    d.paste(0, (int(x0 * s), int(y0 * s), int(x1 * s), int(y1 * s)))
changed = sum(1 for v in d.get_flattened_data() if v) if hasattr(d, "get_flattened_data") else sum(1 for v in d.getdata() if v)
total = d.width * d.height
Image.merge("RGB", (a.point(lambda v: v // 2 + 127), a.point(lambda v: v // 2 + 127), ImageChops.invert(d))).save(diff_png)
pct = 100 * changed / total
limit = float(__import__("os").environ.get("FIDELITY_MAX_PCT", "1.0"))
print(f"differing pixels: {changed} of {total} ({pct:.3f}%), limit {limit}%")
sys.exit(0 if pct <= limit else 1)
