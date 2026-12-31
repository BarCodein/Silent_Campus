// Local, synthetic dispatch only. No QQ client, login, sockets or SDK bootstrap.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { createHash } from "node:crypto";
import { stripTypeScriptTypes } from "node:module";

const files = {
    "codec.ts": "a23e4a2ce025cedaee432fb6a9eed67c9f9bbdb3dcb8ab8ed2691829f1e054bf",
    "constants.ts": "d0dd8b4e202017db1e123ef3714f4fc6cacc39f9e2eedba852aefb81b0c89753",
    "event-dispatcher.ts": "bbdbfd4e0e6df186978a6f212d5c6141584f3dbb9d4c60d863c628e175c5fdd3",
    "mention-gate.ts": "1012ed0da82533211d87bae3a6ec6021b895eb1eff4a6783040d07dbdea1d2ef",
    "types.ts": "85bdb9e6b998ecd16cb173d1bfec3e9336650de599efd0cd8a54ae4d009400d1",
};
const compiled = new Map();
for (const [file, expected] of Object.entries(files)) {
    const source = readFileSync(join(process.argv[2], file), "utf8").replaceAll("\r\n", "\n");
    assert.equal(createHash("sha256").update(source).digest("hex"), expected, file);
    compiled.set(file, stripTypeScriptTypes(source));
}

function url(file) {
    const source = compiled.get(file).replace(/"\.\/([\w-]+)\.js"/g, (_, stem) =>
        JSON.stringify(url(stem + ".ts")));
    return "data:text/javascript;base64," + Buffer.from(source).toString("base64");
}

const { dispatchEvent } = await import(url("event-dispatcher.ts"));
const { mentionGate } = await import(url("mention-gate.ts"));
const { createMiddlewareContext, runMiddlewareChain } = await import(url("types.ts"));
const sample = {id: "fixture", timestamp: "2020-01-01T00:00:00Z", content: "合成通知",
    author: {user_openid: "direct-actor", member_openid: "group-actor"}, group_openid: "group"};
const direct = dispatchEvent("C2C_MESSAGE_CREATE", sample, "bot");
const plain = dispatchEvent("GROUP_MESSAGE_CREATE", sample, "bot");
const at = dispatchEvent("GROUP_AT_MESSAGE_CREATE", sample, "bot");
assert.equal(direct.msg.kind, "c2c");
assert.equal(direct.msg.senderId, "direct-actor");
assert.equal(plain.msg.groupOpenid, "group");
assert.equal(plain.msg.senderId, "group-actor");
async function check(event, opts, proceed, shouldAnswer) {
    const ctx = createMiddlewareContext({bot: {appId: "mock"}, message: event.msg, log: {}});
    assert.equal(await runMiddlewareChain([mentionGate(opts)], ctx), proceed);
    assert.equal(ctx.state.mention.shouldAnswer, shouldAnswer);
}
await check(direct, {}, true, true);
await check(plain, {}, false, false);
await check(at, {}, true, true);
await check(plain, {passthrough: true}, true, false);
await check(plain, {requireMentionInGroup: false}, true, true);
assert.equal(dispatchEvent("RESUMED", {}, "bot").action, "resumed");
console.log("QQ_DISPATCH_OK eventTypes=3 gateChecks=5 resumeSignal=1 transport=false sends=0");
