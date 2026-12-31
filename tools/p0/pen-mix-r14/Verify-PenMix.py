"""Offline integrity checks for the round-fourteen C delivery."""

import hashlib
import json
import time
from html.parser import HTMLParser
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round14/C/run-001"


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


class Links(HTMLParser):
    def __init__(self):
        super().__init__()
        self.refs = []

    def handle_starttag(self, tag, attrs):
        for name, value in attrs:
            if name in {"href", "src"} and value is not None:
                self.refs.append((tag, name, value))


def main():
    started = time.perf_counter()
    params = json.loads((RUN / "params.json").read_text(encoding="utf-8"))
    metrics = json.loads((RUN / "metrics.json").read_text(encoding="utf-8"))
    key = json.loads((RUN / "preview/blind-key.json").read_text(encoding="utf-8"))
    checks = []

    def check(condition, message):
        if not condition:
            raise AssertionError(message)
        checks.append(message)

    note = ROOT / "tools/p0/pen-mix-r14/inputs/mixed-note.txt"
    formulas = ROOT / "tools/p0/pen-mix-r14/inputs/unified-formulas.json"
    check(sha256(note) == json.loads((RUN / "pengpt/meta.json").read_text(encoding="utf-8"))["inputSha256"],
          "note input hash matches PenGPT meta")
    check(sha256(formulas) == params["inputs"]["formulaInputSha256"], "formula input hash matches params")
    check(sha256(formulas) == "3C35BB04B4E4A74760869F604DF0EECDA86A1B880205FB0F38EEC0DAA2DBA09C",
          "formula input matches round-thirteen unified formulas")
    check(set(key["mapping"].values()) == {"original", "coordA", "coordB"}, "blind mapping is a permutation")
    labels = {"original": "原样", "coordA": "协调甲·蓝黑轻公式", "coordB": "协调乙·暖黑重汉字"}
    for variant_id, variant in metrics["variants"].items():
        page = ROOT / variant["page"]
        check(page.exists(), f"{variant_id} page exists")
        check(sha256(page) == variant["pageSha256"], f"{variant_id} page hash matches metrics")
        check(Image.open(page).size == (params["page"]["width"], params["page"]["height"]),
              f"{variant_id} page is 1500x1714")
        check(len(variant["rows"]) == 10, f"{variant_id} has 10 placed rows")
        check(any(row["kind"] == "zh" for row in variant["rows"]) and
              any(row["kind"] == "formula" for row in variant["rows"]), f"{variant_id} has both kinds")
        for detail in variant["details"]:
            for suffix in ("1x", "2x"):
                path = ROOT / detail["oneX" if suffix == "1x" else "twoX"]
                check(path.exists(), f"{variant_id} {detail['id']} {suffix} exists")
                expected = tuple((detail["box"][2] - detail["box"][0], detail["box"][3] - detail["box"][1]))
                if suffix == "2x":
                    expected = (expected[0] * 2, expected[1] * 2)
                check(Image.open(path).size == expected, f"{variant_id} {detail['id']} {suffix} dimensions")
                digest = json.loads((RUN / "metrics.json").read_text(encoding="utf-8"))["variants"][variant_id]["details"]
                stored = next(item for item in digest if item["id"] == detail["id"])
                check(sha256(path) == stored["oneXSha256" if suffix == "1x" else "twoXSha256"],
                      f"{variant_id} {detail['id']} {suffix} hash")
        check(sha256(ROOT / variant["page"]) == sha256(RUN / "preview/assets" / (
            "blind-" + next(letter for letter, value in key["mapping"].items() if value == variant_id) + "-full.png")),
            f"{variant_id} blind full copy hash")
        for detail in variant["details"]:
            letter = next(letter for letter, value in key["mapping"].items() if value == variant_id)
            for suffix in ("1x", "2x"):
                source = ROOT / detail["oneX" if suffix == "1x" else "twoX"]
                copy = RUN / "preview/assets" / f"blind-{letter}-{detail['id']}-{suffix}.png"
                check(copy.exists() and sha256(source) == sha256(copy),
                      f"{variant_id} blind {detail['id']} {suffix} copy hash")
        check(variant["zh"]["medianPx"] == variant["formulaMain"]["medianPx"] or variant_id == "original",
              f"{variant_id} coordinated median widths match")
    check(metrics["variants"]["original"]["zh"]["medianPx"] != metrics["variants"]["original"]["formulaMain"]["medianPx"],
          "original has a measurable median-width mismatch")
    for variant_id, stress in metrics["stress"].items():
        path = ROOT / stress["file"]
        check(path.exists() and sha256(path) == stress["sha256"], f"{variant_id} stress sheet hash")
    for profile in ("original", "coordA", "coordB"):
        meta = json.loads((RUN / "formulas" / profile / "meta.json").read_text(encoding="utf-8"))
        check(len(meta["items"]) == 9 and all(item["ok"] for item in meta["items"]),
              f"{profile} has nine rendered formulas")
        for item in meta["items"]:
            check((ROOT / item["file"]).exists(), f"{profile} {item['id']} file exists")

    text = (RUN / "preview/index.html").read_text(encoding="utf-8")
    parser = Links()
    parser.feed(text)
    local = 0
    for tag, name, value in parser.refs:
        if value.startswith("#"):
            continue
        check(not value.lower().startswith(("http://", "https://", "//", "data:")),
              f"preview has no remote reference ({tag} {name})")
        target = (RUN / "preview" / value).resolve()
        check(target.exists(), f"preview reference exists: {value}")
        local += 1
    check("http://" not in text and "https://" not in text, "preview HTML contains no http(s) string")
    check(len(parser.refs) >= 15, "preview exposes blind assets")
    result = {
        "schema": "pen-mix-r14/verify-1",
        "checks": len(checks),
        "localPreviewReferences": local,
        "blindMapping": key["mapping"],
        "variants": {
            variant_id: {
                "zhMedianPx": data["zh"]["medianPx"],
                "zhMeanPx": data["zh"]["meanPx"],
                "formulaMedianPx": data["formulaMain"]["medianPx"],
                "formulaMeanPx": data["formulaMain"]["meanPx"],
                "pageSha256": data["pageSha256"],
                "page": data["page"],
                "ink": data["ink"],
                "zhScale": data["zhScale"],
                "zhWeight": data["zhWeight"],
                "formulaSettings": data["formulaSettings"],
                "formulaIndent": data["formulaIndent"],
                "formulaOffsetY": data["formulaOffsetY"],
            } for variant_id, data in metrics["variants"].items()
        },
        "wallSeconds": None,
    }
    result["wallSeconds"] = round(time.perf_counter() - started, 3)
    (RUN / "logs/verify.json").write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"VERIFY_OK checks={len(checks)} localRefs={local} mapping={key['mapping']} wallSeconds={result['wallSeconds']}")


if __name__ == "__main__":
    main()
