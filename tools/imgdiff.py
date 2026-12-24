#!/usr/bin/env python3
"""Compact per-pixel diff (max channel delta > threshold) returning JSON boxes of
changed regions, so Claude diagnoses visual regressions in ~100 text tokens
before opening any PNG. Raise --threshold if anti-aliased text causes noise."""
import argparse, json, sys
import numpy as np
from PIL import Image

def find_regions(mask, pad=4):
    # Lightweight connected-band bounding boxes without requiring scipy
    ys, xs = np.where(mask)
    if len(xs) == 0:
        return []
    # Group changed rows separated by >12 clean rows into distinct regions
    rows = np.unique(ys)
    splits = np.where(np.diff(rows) > 12)[0] + 1
    bands = np.split(rows, splits)
    out = []
    for b in bands[:8]:
        sub = mask[b[0]:b[-1]+1, :]
        cxs = np.where(sub.any(axis=0))[0]
        x0, x1 = int(cxs[0]), int(cxs[-1])
        y0, y1 = int(b[0]), int(b[-1])
        out.append({
            "box": [max(0, x0 - pad), max(0, y0 - pad), (x1 - x0 + 1) + 2*pad, (y1 - y0 + 1) + 2*pad],
            "changed_pixels": int(sub.sum()),
        })
    return out

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("golden")
    ap.add_argument("actual")
    ap.add_argument("--threshold", type=int, default=4, help="Per-channel delta threshold")
    ap.add_argument("--max-changed", type=float, default=0.05, help="Max changed percent before exit 1")
    args = ap.parse_args()

    a = np.asarray(Image.open(args.golden).convert("RGB"), dtype=np.int16)
    b = np.asarray(Image.open(args.actual).convert("RGB"), dtype=np.int16)
    if a.shape != b.shape:
        print(json.dumps({"identical": False, "error": "size_mismatch", "golden": list(a.shape[:2]), "actual": list(b.shape[:2])}))
        sys.exit(1)

    diff = np.abs(a - b).max(axis=2)
    mask = diff > args.threshold
    changed = int(mask.sum())
    total = int(mask.size)
    pct = round(100.0 * changed / total, 4)
    res = {
        "identical": changed == 0,
        "size": [int(a.shape[1]), int(a.shape[0])],
        "changed_pixels": changed,
        "changed_percent": pct,
        "max_channel_delta": int(diff.max()),
        "regions": find_regions(mask),
    }
    print(json.dumps(res))
    sys.exit(1 if pct > args.max_changed else 0)

if __name__ == "__main__":
    main()
