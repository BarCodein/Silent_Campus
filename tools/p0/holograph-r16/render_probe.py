#!/usr/bin/env python3
"""Runtime-only probe for p3.write: log the real variant index chosen per CJK glyph.

This is launched with the isolated R16 child environment. It monkey-patches
Source.sample in memory only; no upstream file is modified.
"""
import atexit
import json
import os
import runpy
import sys
from pathlib import Path

import p2.page as page_module

orig_sample = page_module.Source.sample
entries = []


def logged_sample(self, ch):
    strokes, origin = orig_sample(self, ch)
    if "\u3400" <= ch <= "\u9fff":
        try:
            pool = len(self.g["cjk"][ch])
        except Exception:
            pool = None
        entries.append({"ch": ch, "variant_index": getattr(self, "last", None),
                        "pool": pool, "origin": origin})
    return strokes, origin


page_module.Source.sample = logged_sample
log_path = Path(os.environ["R16_PROBE_LOG"])
argv = sys.argv[1:]


def save():
    log_path.parent.mkdir(parents=True, exist_ok=True)
    log_path.write_text(json.dumps({"argv": argv, "entries": entries}, ensure_ascii=False, indent=2) + "\n",
                        encoding="utf-8")


atexit.register(save)
sys.argv = ["p3.write"] + argv
try:
    runpy.run_module("p3.write", run_name="__main__")
finally:
    save()
