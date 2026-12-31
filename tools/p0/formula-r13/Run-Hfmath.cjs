// Render the fixed unified LaTeX samples with the published hfmath 0.0.2 package.
// hfmath only generates SVG paths; it does not use fonts, a browser, or the network.

const crypto = require("crypto");
const fs = require("fs");
const path = require("path");

const ROOT = path.resolve(__dirname, "../../..");
const DEFAULTS = {
  package: "target-round13/E/run-001/source/hfmath-repo/dist/hfmath.js",
  input: "tools/p0/formula-r13/inputs/unified-formulas.json",
  out: "target-round13/E/run-001/outputs/hfmath",
  scale: "28",
  stroke: "1.6",
};

function arg(name) {
  const at = process.argv.indexOf(`--${name}`);
  return at >= 0 && at + 1 < process.argv.length ? process.argv[at + 1] : DEFAULTS[name];
}

function main() {
  if (process.argv.includes("--help")) {
    console.log("Usage: node Run-Hfmath.cjs [--package file] [--input json] [--out dir] [--scale n] [--stroke n]");
    return;
  }
  const pkgPath = path.resolve(ROOT, arg("package"));
  const inputPath = path.resolve(ROOT, arg("input"));
  const outDir = path.resolve(ROOT, arg("out"));
  const scale = Number(arg("scale"));
  const stroke = Number(arg("stroke"));
  const { hfmath } = require(pkgPath);
  const items = JSON.parse(fs.readFileSync(inputPath, "utf8"));
  fs.mkdirSync(outDir, { recursive: true });
  const meta = {
    renderer: "hfmath 0.0.2 repository HEAD 7a34aa2c1bfe9bff8578f1ba5ef1162adf4a0d15",
    license: "ISC (package.json; package tarball has no standalone LICENSE file)",
    packagePath: path.relative(ROOT, pkgPath).replaceAll("\\", "/"),
    packageSha256: crypto.createHash("sha256").update(fs.readFileSync(pkgPath)).digest("hex").toUpperCase(),
    node: process.version,
    options: { SCALE_X: scale, SCALE_Y: scale, STROKE_W: stroke, MARGIN_X: 18, MARGIN_Y: 18 },
    input: path.relative(ROOT, inputPath).replaceAll("\\", "/"),
    inputSha256: crypto.createHash("sha256").update(fs.readFileSync(inputPath)).digest("hex").toUpperCase(),
    items: [],
  };
  for (const item of items) {
    const started = Date.now();
    try {
      const eq = new hfmath(item.latex);
      const svg = eq.svg(meta.options);
      const head = svg.match(/^<svg[\s\S]*?>/);
      if (!head) throw new Error("hfmath did not return an svg element");
      const width = Number((head[0].match(/\bwidth="([\d.]+)"/) || [])[1]);
      const height = Number((head[0].match(/\bheight="([\d.]+)"/) || [])[1]);
      const file = path.join(outDir, `${item.id}.svg`);
      fs.writeFileSync(file, svg, "utf8");
      meta.items.push({
        ...item,
        ok: true,
        file: path.relative(ROOT, file).replaceAll("\\", "/"),
        bytes: Buffer.byteLength(svg),
        width,
        height,
        sha256: crypto.createHash("sha256").update(svg).digest("hex").toUpperCase(),
        renderMs: Date.now() - started,
      });
    } catch (error) {
      meta.items.push({ ...item, ok: false, error: String(error && error.stack || error), renderMs: Date.now() - started });
    }
  }
  const metaPath = path.join(outDir, "meta.json");
  fs.writeFileSync(metaPath, JSON.stringify(meta, null, 2) + "\n", "utf8");
  for (const item of meta.items) {
    console.log(`${item.id}\tok=${item.ok}\t${item.ok ? `${item.width}x${item.height}` : item.error.split("\n")[0]}`);
  }
  console.log(`meta=${path.relative(ROOT, metaPath).replaceAll("\\", "/")}`);
}

main();
