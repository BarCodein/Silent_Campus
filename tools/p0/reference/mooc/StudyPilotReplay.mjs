// 只在固定版本的公开源码副本内运行，外部服务、会话和写回均为内存替身。
import assert from 'node:assert/strict';
import { registerHooks } from 'node:module';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

assert.equal(process.argv.length, 2);
assert.equal(process.permission.has('net'), false);
assert.equal(process.permission.has('child'), false);
assert.equal(process.permission.has('fs.write', process.cwd()), false);
const file = relative => pathToFileURL(resolve(relative)).href;
const pkg = name => file('packages/' + name + '/src/index.ts');
const src = name => file('packages/platform-mooc/src/' + name + '.ts');
const cli = file('apps/cli/src/main.ts');
const shim = source => ({ url: 'data:text/javascript,' + encodeURIComponent(source), shortCircuit: true });
const local = new Set(['application', 'core', 'transport', 'platform-mooc', 'platform-zhs', 'adapters-node']);
let networkAttempts = 0;
globalThis.fetch = async () => { networkAttempts++; throw Error('offline'); };
registerHooks({
    resolve(name, context, next) {
        const parent = context.parentURL;
        if (parent === src('policy/execute/work') && name === '../../quiz.ts') {
            return shim('export const answerAndSubmitQuiz = (...args) => globalThis.fakeResult(...args)');
        }
        if (parent === src('policy/tasks') && name === './session.ts') {
            return shim('export * from "' + src('policy/session') + '";' +
                'export const ensureSession = async () => ({ loggedIn: true, userId: 1 })');
        }
        if (parent === cli + '?synthetic' && name === '@study-pilot/platform-mooc') {
            return shim('export * from "' + pkg('platform-mooc') + '";' +
                'export const createMoocRuntime = () => ({ tasks: () => globalThis.testTasks })');
        }
        if (parent === cli + '?synthetic' && name === '@study-pilot/adapters-node') {
            return shim('export * from "' + pkg('adapters-node') + '";' +
                'export const readSessions = () => ({mooc:{cookies:{}},zhihuishu:{cookies:{}}})');
        }
        if (name.startsWith('@study-pilot/')) {
            const code = name.slice('@study-pilot/'.length);
            assert.ok(local.has(code));
            return { url: pkg(code), shortCircuit: true };
        }
        return next(name, context);
    },
});

const { inspect } = await import(src('policy/read/inspect'));
const { resolveContentTermId } = await import(src('spoc-sync'));
const { derivePlan } = await import(src('policy/plan/index'));
const { executeActions } = await import(src('policy/execute/index'));
const { createMoocTasks } = await import(src('policy/tasks'));
const { deriveStatus } = await import(src('work-status'));
const { submitQuiz } = await import(src('quiz'));
const { ENDPOINTS } = await import(src('endpoints'));
const { DEFAULT_SETTINGS } = await import(pkg('application'));
const now = Date.UTC(2040, 0, 1);
const owner = { termId: 11, courseId: 1, name: '合成源课', mode: 0, schoolShortName: 'EXAMPLE' };
const shell = { ...owner, termId: 22, courseId: 2, name: '合成同步课', mode: 10 };
const ordinary = { ...shell, mode: 0 };
const outline = '<script>window.moocTermDto = { id:11 };</script>';
const ok = value => ({ok: true, value});
const denied = () => ({ok: false, error: {kind: 'api', message: 'synthetic failure'}});
function chapters(termId) {
    return Array.from({ length: 6 }, (_, week) => {
        const node = (kind, offset) => ({
            test: { id: termId * 100 + 2 * week + offset, name: kind + (week + 1),
                deadline: now + 100000 * (week + 1) + offset, usedTryCount: 0 },
        });
        return { name: '合成章' + week, quizs: [node('测试', 1)], homeworks: [node('作业', 2)] };
    });
}
function fixture({ html = outline, badExam = false, missing = false, exams = [], rows = chapters } = {}) {
    const calls = [];
    return {
        calls,
        send: async () => { calls.push('html'); return new Response(html); },
        rpc: { call: async (bean, method, {termId}) => {
            if (method === ENDPOINTS.courseStructure.method && bean === ENDPOINTS.courseStructure.bean) {
                calls.push('structure-' + termId);
                return ok({mocTermDto: missing ? null : {id: termId, chapters: rows(termId), exams: []}});
            }
            if (method === ENDPOINTS.newExamList.method && bean === ENDPOINTS.newExamList.bean) {
                calls.push('exam-' + termId);
                return badExam ? denied() : ok(exams);
            }
            throw Error('Unexpected request');
        }},
    };
}
const read = (client, courses) => inspect(client, courses, 1, now);
const flat = data => data.courses.flatMap(course => course.works);
const a = await read(fixture(), [owner]);
const b = await read(fixture(), [shell]);
const key = work => work.name + '/' + work.deadline;
assert.deepEqual(flat(a).map(key), flat(b).map(key));
assert.equal(new Set(flat(a).map(key)).size, 12);
assert.deepEqual(flat(a).map(w => w.tid), flat(b).map(w => w.tid));
assert.equal(b.courses[0].termId, shell.termId);
for (const pair of [[owner, shell], [shell, owner]]) {
    const client = fixture();
    const result = await read(client, pair);
    assert.deepEqual(client.calls, ['html', 'structure-11', 'exam-11']);
    assert.equal(result.courses.find(c => c.termId === owner.termId).works.length, 12);
    assert.equal(result.courses.find(c => c.termId === shell.termId).works.length, 0);
}
const independent = await read(fixture(), [owner, ordinary]);
assert.equal(flat(independent).length, 24);
assert.equal(new Set(flat(independent).map(key)).size, 12);
assert.equal(new Set(flat(independent).map(w => w.tid)).size, 24);
const unresolved = await read(fixture({html: 'missing'}), [owner, shell]);
assert.equal(unresolved.courses.length, 1);
assert.equal('failures' in unresolved, false);
await assert.rejects(read(fixture({html: 'missing'}), [shell]));
await assert.rejects(read(fixture({badExam: true}), [shell, owner]));
await assert.rejects(read(fixture({missing: true}), [owner]));
const ambiguous = await resolveContentTermId(fixture({html: outline + outline.replace('11', '33')}), shell);
assert.deepEqual(ambiguous, ok(11));
const partialNumber = await resolveContentTermId(fixture({html: outline.replace('11', '11bad')}), shell);
assert.deepEqual(partialNumber, ok(11));
const noShell = await read(fixture(), [owner, {...shell, mode: null}]);
assert.equal(flat(noShell).length, 24);
const repeated = term => chapters(term).flatMap(row => [row, row]);
assert.equal(flat(await read(fixture({rows: repeated}), [owner])).length, 24);
const noId = term => chapters(term).map(row => ({...row, quizs: [{test: {name: 'no key'}}]}));
assert.equal(flat(await read(fixture({rows: noId}), [owner])).length, 6);
console.log('PAIR_OK count=12 sharedReads=1 independent=24 partialCourses=1 ambiguity=first malformed=prefix');

const defaultPlan = derivePlan(a, DEFAULT_SETTINGS, now);
assert.equal(defaultPlan.auto.length, 0);
assert.equal(defaultPlan.manual.filter(x => x.reason === 'quiz-login-required').length, 6);
assert.equal(defaultPlan.manual.filter(x => x.reason === 'homework-unsubmitted').length, 6);
const ready = structuredClone(DEFAULT_SETTINGS);
// 只触发两个非空配置字段的规划分支。不会调用登录或对外服务。
ready.mooc.mobileAccount = ready.mooc.mobilePassword = 'synthetic-only';
const planned = derivePlan(a, ready, now);
assert.equal(planned.auto.length, 6);
assert.equal(planned.manual.length, 6);
const planOne = patch => derivePlan({courses: [{...a.courses[0], works: [{...flat(a)[0], ...patch}]}]}, ready, now);
assert.equal(deriveStatus({test: {userScore: 0}}, now).submitted, true);
assert.equal(deriveStatus({test: {usedTryCount: 1}}, now).submitted, true);
assert.equal(deriveStatus({test: {deadline: now}}, now).overdue, false);
assert.equal(planOne({deadline: now}).manual[0].reason, 'quiz-overdue');
assert.equal(planOne({deadline: null}).auto.length, 1);
const again = {submitted: true, usedTryCount: 1, totalTryCount: 2, score: 1, totalScore: 2};
assert.equal(planOne(again).auto.length, 1);
assert.equal(planOne({...again, totalTryCount: 1}).auto.length, 0);
assert.equal(planOne({...again, deadline: now - 1}).manual.length, 0);
assert.equal(planOne({...again, deadline: now - 1}).auto.length, 0);
const review = {type: 'homework', submitted: true, reviewable: true, evaluateStart: now - 1,
    evaluateEnd: now + 1, evaluateDone: 1, evaluateTotal: 3, selfDone: false};
assert.deepEqual(planOne(review).auto.map(x => x.kind).sort(), ['review','self']);
assert.deepEqual(planOne({...review, evaluateTotal: null, selfDone: null}), {manual: [], auto: []});
const exam = await read(fixture({exams: [{id: 10, tryTime: 2, usedTryCount: 1},
    {id: 20, tryTime: 2, usedTryCount: 2}, {id: 30, usedTryCount: 1}]}), [owner]);
assert.deepEqual(flat(exam).filter(x => x.type === 'exam-new').map(x => x.submitted), [false, true, false]);
console.log('PLAN_OK plain=0+12 configured=6+6 unknownDeadline=auto unknownReview=absent retry=eligible');

let writes = 0;
const outcomes = ['submitted', 'stopped', 'no-objective', 'failed', 'throw', 'submitted'];
globalThis.fakeResult = async (_client, tid, termId, options) => {
    assert.equal(termId, owner.termId);
    assert.equal(tid, planned.auto[writes % 6].work.tid);
    assert.equal(options.beforeSubmit(), true);
    const status = outcomes[writes++ % 6];
    if (status === 'throw') throw Error('lost response');
    return {status, matched: 1, message: 'synthetic failure'};
};
const notify = [];
const stopped = await executeActions({}, planned.auto, 1, '', undefined, {}, {stopped: () => true});
assert.equal(writes, 0);
assert.ok(stopped.length === 6 && stopped.every(x => x.status === 'skipped'));
const receipts = await executeActions({}, planned.auto, 1, '', async x => notify.push(x));
assert.deepEqual(receipts.map(x => x.status), ['done', 'skipped', 'skipped', 'failed', 'failed', 'done']);
assert.deepEqual(notify, receipts);
assert.equal(writes, 6);
await executeActions({}, [planned.auto[0]], 1, '');
assert.equal(writes, 7);
// 只选同步入口时对照实际传给执行器的学期，不能把分组键当成执行键。
let target;
globalThis.fakeResult = async (_client, tid, termId) => {
    target = {tid, termId};
    return {status: 'stopped'};
};
const shellPlan = derivePlan(b, ready, now);
await executeActions({}, [shellPlan.auto[0]], 1, '');
assert.deepEqual(target, {tid: planned.auto[0].work.tid, termId: shell.termId});
// 使用空的合成表单和固定的内存返回值，确认成功判据并统计额外回读。
let rpcCalls = 0;
const paperStub = {rpc: {call: async () => {rpcCalls++; return ok(null);}}};
assert.equal((await submitQuiz(paperStub, {})).ok, true);
assert.equal(rpcCalls, 1);
// 状态通知失败时，不能据此断定实际动作没有发生。
let progressCalls = 0;
globalThis.fakeResult = async () => { progressCalls++; return {status: 'submitted', matched: 1}; };
await assert.rejects(executeActions({}, planned.auto.slice(0, 2), 1, '', async () => {
    throw Error('lost progress');
}), /lost progress/);
assert.equal(progressCalls, 1);
console.log('RECEIPTS_OK done=2 skipped=2 failed=2 progress=6 stoppedCalls=0 replayCalls=1');
console.log('BOUNDARY_OK sourceAndTargetDiffer=true emptySuccessReadback=0 progressLostAfter=1');

globalThis.testTasks = createMoocTasks({
    host: {}, client: {}, config: {read: async () => ready}, selectedCourses: () => [owner, shell],
    refreshCourses: async () => ({ok: true, courses: []}),
    loadSnapshot: courses => read(fixture(), courses),
    renew: async () => false, textAvailable: () => false,
});
// 首次保留 CLI 本来的无会话处理。再次只在内存中替换加载器和任务端口。
process.argv = [process.execPath, 'main.ts', 'run', '--platform', 'mooc',
    '--cookies', '.qc/absent.json', '--config', '.qc/no-config.json', '--state', '.qc/no-state.json'];
const output = [];
const print = console.log;
const warn = console.error;
try {
    console.log = console.error = (...args) => output.push(args.join(' '));
    await import(cli + '?missing');
    assert.equal(process.exitCode, 2);
    output.length = 0;
    await import(cli + '?synthetic');
    assert.equal(process.exitCode, 0);
} finally {
    console.log = print;
    console.error = warn;
}
assert.equal(output.filter(line => line.includes('[将做]')).length, 6);
assert.equal(output.filter(line => line.includes('[需人工]')).length, 6);
assert.equal(writes, 7);
assert.equal(progressCalls, 1);
assert.equal(networkAttempts, 0);
console.log('CLI_OK missing=2 preview=0 auto=6 manual=6 extraCalls=0 fetch=0');
