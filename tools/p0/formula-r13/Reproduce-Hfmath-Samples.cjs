// Reproduce the author's 26 hfmath samples with the options from tools/samples.js.
// Compares bytes with git blobs, avoiding Windows working-tree line-ending drift.

const crypto = require("crypto");
const fs = require("fs");
const path = require("path");
const { execFileSync } = require("child_process");

const ROOT = path.resolve(__dirname, "../../..");
const repo = path.join(ROOT, "target-round13/E/run-001/source/hfmath-repo");
const args = process.argv.slice(2);
function option(name, fallback) {
  const at = args.indexOf(`--${name}`);
  return at >= 0 && at + 1 < args.length ? args[at + 1] : fallback;
}
const packagePath = path.resolve(ROOT, option("package", "target-round13/E/run-001/source/hfmath-repo/dist/hfmath.js"));
const outDir = path.resolve(ROOT, option("out", "target-round13/E/run-001/outputs/hfmath-author-repro"));
const label = option("label", "hfmath repository HEAD");
const { hfmath } = require(packagePath);
const sha = (buffer) => crypto.createHash("sha256").update(buffer).digest("hex").toUpperCase();
const tests = fs.readFileSync(path.join(repo, "tools/tests.md"), "utf8")
  .replace(/\r\n?/g, "\n").split("$$").filter((part, index) => index % 2);
fs.mkdirSync(outDir, { recursive: true });
const meta = {
  implementation: label,
  packagePath: path.relative(ROOT, packagePath).replaceAll("\\", "/"),
  packageSha256: sha(fs.readFileSync(packagePath)),
  options: { SCALE_X: 24, SCALE_Y: 24, STROKE_W: 2, BG_COLOR: "white" },
  tests: tests.length,
  matchedGitBlobs: 0,
  mismatches: [],
  items: [],
};
for (let index = 0; index < tests.length; index++) {
  const name = String(index).padStart(3, "0") + ".svg";
  const svg = Buffer.from(new hfmath(tests[index]).svg(meta.options), "utf8");
  fs.writeFileSync(path.join(outDir, name), svg);
  const authorBlob = execFileSync("git", ["-C", repo, "show", `HEAD:samples/${name}`]);
  const same = sha(svg) === sha(authorBlob);
  if (same) meta.matchedGitBlobs++;
  else meta.mismatches.push(name);
  meta.items.push({
    index,
    latex: tests[index].trim(),
    author: `samples/${name}`,
    local: path.relative(ROOT, path.join(outDir, name)).replaceAll("\\", "/"),
    authorSha256: sha(authorBlob),
    localSha256: sha(svg),
    match: same,
  });
}
meta.commit = execFileSync("git", ["-C", repo, "rev-parse", "HEAD"], { encoding: "utf8" }).trim();
fs.writeFileSync(path.join(outDir, "meta.json"), JSON.stringify(meta, null, 2) + "\n", "utf8");
console.log(JSON.stringify({
  implementation: label,
  tests: meta.tests,
  matched: meta.matchedGitBlobs,
  mismatches: meta.mismatches,
  commit: meta.commit,
}));
