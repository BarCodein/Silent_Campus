"""Run only the reviewed upstream subset. No package installation, web app, browser or live service."""

import contextlib
import copy
import hashlib
import io
import json
import logging
import os
from pathlib import Path
import runpy
import sys
import tempfile
import threading
from types import ModuleType, SimpleNamespace
import zipfile


REVISION = "25602183dadffa1bc5fe3b42f5780c562ed994b2"
SOURCE_DIGEST = "20d65778650c793e59fb3d2d0275730732c7c84a96934f393f3183675ee99cdc"
BASE = Path(__file__).resolve().parents[4] / ".local" / "research" / "ykt-helper"
MODULES = "ai_provider auth config event_log lesson monitor pushdeer state".split()
FILES = [f"backend/{name}.py" for name in MODULES] + [
    "backend/requirements.txt", "tests/test_reliability.py",
    "frontend/src/locales/en.json", "frontend/src/locales/zh.json",
]


def require(condition, stage):
    if not condition:
        raise AssertionError(stage)


def unpack(directory):
    # Extract neither executables nor startup scripts. A changed file requires a new manual review.
    selected = {}
    with zipfile.ZipFile(BASE / "reference.zip") as archive:
        for name in FILES:
            info = archive.getinfo(f"Yuketang-Helper-Web-{REVISION}/{name}")
            require(info.file_size < 100_000, "size")
            selected[name] = archive.read(info)
    digest = hashlib.sha256()
    for name, data in selected.items():
        digest.update(name.encode() + b"\0" + hashlib.sha256(data).digest())
    require(digest.hexdigest() == SOURCE_DIGEST, "reviewed-source-digest")
    for name, data in selected.items():
        output = directory / name
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_bytes(data)


def isolate(directory, violations):
    # This guard covers the reviewed paths in these Python modules. It is not a sandbox for arbitrary code.
    # Windows' asyncio loader needs SystemRoot to load the built-in _overlapped extension.
    system_root = os.environ.get("SystemRoot")
    os.environ.clear()
    if system_root:
        os.environ["SystemRoot"] = system_root
    os.environ["YUKETANG_STORE_DIR"] = str(directory / "synthetic-store")
    tempfile.tempdir = str(directory)
    sys.path.insert(0, str(directory / "backend"))
    logging.disable(logging.CRITICAL)
    threading.excepthook = lambda args: violations.append("worker")
    stdlib = Path(sys.base_prefix).resolve()

    def deny(*args, **kwargs):
        violations.append("external")
        raise PermissionError("offline check")

    def ensure_local(path):
        if not isinstance(path, int) and not Path(os.fsdecode(path)).resolve().is_relative_to(directory):
            deny()

    def guard(event, args):
        if event.startswith(("socket.", "subprocess.", "os.startfile", "os.spawn", "os.exec")) or event in {
            "os.system", "os.posix_spawn", "webbrowser.open"
        }:
            deny()
        if event == "open" and not isinstance(args[0], int):
            if args[2] & (os.O_WRONLY | os.O_RDWR | os.O_CREAT | os.O_TRUNC):
                ensure_local(args[0])
            elif not Path(os.fsdecode(args[0])).resolve().is_relative_to(stdlib):
                ensure_local(args[0])
        if event in {"os.remove", "os.mkdir", "os.rmdir", "os.rename"}:
            ensure_local(args[0])
        if event == "os.rename":
            ensure_local(args[1])

    sys.addaudithook(guard)

    def substitute(name, **definitions):
        module = ModuleType(name)
        vars(module).update(definitions)
        sys.modules[name] = module

    # Refuse accidental network-library use even before the independent socket guard.
    substitute("requests", Response=object, RequestException=OSError, Session=deny)
    substitute("websocket", WebSocketApp=deny)
    substitute("platformdirs", user_data_dir=deny)

    # Respect upstream field defaults in well-formed synthetic dictionaries only. No schema validation.
    class Shape:
        def __init__(self, **fields):
            self.fields = fields

        @classmethod
        def model_validate(cls, raw):
            return cls(**raw)

        def model_dump(self):
            defaults = {}
            for cls in reversed(type(self).__mro__):
                for field in vars(cls).get("__annotations__", {}):
                    if hasattr(cls, field):
                        value = getattr(cls, field)
                        defaults[field] = value.model_dump() if isinstance(value, Shape) else copy.deepcopy(value)
            return defaults | copy.deepcopy(self.fields)

    def field(default=None, default_factory=None, **unused):
        return default_factory() if default_factory else default

    substitute("pydantic", BaseModel=Shape, Field=field, PositiveInt=int, ValidationError=ValueError,
               field_validator=lambda *fields: lambda method: method)


def upstream(directory):
    # Run the upstream entry point in its own interpreter. It replaces several transport callbacks globally.
    output = io.StringIO()
    with contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
        try:
            runpy.run_path(str(directory / "tests/test_reliability.py"), run_name="__main__")
        except SystemExit as result:
            require(result.code == 0, "upstream-exit")
    lines = output.getvalue().splitlines()
    require(lines and lines[-1] == "ALL PASS" and not any(s.startswith("FAIL") for s in lines), "upstream")
    passed = sum(s.startswith("PASS") for s in lines)
    require(passed == 39, "upstream-count")
    return {"checks": passed}


def events(directory):
    import auth
    import config
    import event_log
    import lesson
    import monitor

    checks = []

    def check(condition):
        require(condition, "synthetic")
        checks.append(1)

    domain = config.DEFAULT_DOMAIN
    marker = "local-fixture-only"
    courses = [
        {"classroom_id": cid, "course": {"name": "Lab"}, "name": group}
        for cid, group in ((10, "Group A"), (20, "Group B"))
    ]
    active = [
        {"classroomId": c["classroom_id"], "lessonId": 100 + i, "courseName": "Lab"}
        for i, c in enumerate(courses)
    ]
    calls = []

    def response(data, code=0):
        return SimpleNamespace(headers={}, json=lambda: {"code": code, "data": data})

    def read_only(method, url, **kwargs):
        require(method == "GET", "unexpected-method")
        if url == config.api_url(domain, auth.URL_USER_INFO):
            calls.append("user")
            return response({"id": 1, "name": "Fixture"})
        if url == config.api_url(domain, auth.URL_COURSE_LIST):
            calls.append("courses")
            return response({"list": courses})
        if url == config.api_url(domain, monitor.URL_ON_LESSON):
            calls.append("poll")
            return response({"onLessonClassrooms": active})
        raise AssertionError("unexpected-read")

    auth.http_request = monitor.http_request = read_only
    account = auth._persist_login("pending", domain, marker)
    check(account == "1" and calls == ["user", "courses"])
    cache = config.get_account(account)["course_list"]
    check([c["classroom_id"] for c in cache] == ["10", "20"])
    check(cache[0]["name"] == cache[1]["name"] and cache[0]["classroom_name"] != cache[1]["classroom_name"])
    check(config.STORE_DIR == directory / "synthetic-store")
    check(json.loads(config._CONFIG_PATH.read_text(encoding="utf-8"))["accounts"][account]["sessionid"] == marker)
    check("sessionid" not in config.list_accounts_summary()[0])
    config.update_ai_config(account, {"keys": [{"name": "fixture", "provider": "google", "key": "fake-ai-only"}]})
    config.update_pushdeer_config(account, {"keys": [{
        "name": "fixture", "endpoint": "https://offline.invalid", "push_key": "fake-push-only"
    }]})
    stored = config._CONFIG_PATH.read_text(encoding="utf-8")
    check("fake-ai-only" in stored and "fake-push-only" in stored)
    check(config.get_ai_config(account)["active_key"] == config.get_pushdeer_config(account)["active_key"] == -1)

    def unavailable(*args, **kwargs):
        raise TimeoutError("offline fixture")

    auth.http_request = unavailable
    auth.refresh_local_cache(account)
    check(config.get_account(account)["course_list"] == cache)
    auth.http_request = read_only
    check(config.get_poll_interval(account) == 30)
    defaults = config.get_course_config(account, "never-configured")
    check(defaults["course_enabled"] and defaults["auto_danmu"] and defaults["auto_redpacket"])
    check([defaults[f"type{i}"] for i in range(1, 6)] == ["ai", "ai", "ai", "off", "ai"])

    # No client is present. These two callbacks count local trigger attempts without running the HTTP actions.
    echoes, bonuses = threading.Event(), threading.Event()
    lesson.Lesson.send_danmu = lambda *unused: echoes.set()
    lesson.Lesson._grab_red_packet = lambda *unused: bonuses.set()

    def make(settings, emitted):
        return lesson.Lesson(account, {"lessonid": 101, "lessonname": "Lab", "classroomid": 20},
                             marker, domain, settings, lambda kind, data: emitted.append((kind, data["status"])))

    default_lesson = make(defaults, [])
    for _ in range(2):
        default_lesson._dispatch({"op": "newdanmu", "danmu": "fixture"})
    check(not echoes.is_set())
    default_lesson._dispatch({"op": "newdanmu", "danmu": "fixture"})
    default_lesson._dispatch({"op": "gainbonus", "redEnvelopeId": 1})
    check(echoes.wait(2) and bonuses.wait(2))
    echoes.clear()
    bonuses.clear()

    # Check what upstream calls success, independently from whether attendance was ever confirmed.
    for code, token, expected in ((0, None, False), (1, None, False), (1, "fixture-token", True)):
        emitted = []
        instance = make(defaults, emitted)
        lesson.http_request = lambda *a, **kw: response({"lessonToken": token}, code)
        try:
            instance._checkin()
        except RuntimeError:
            check(not expected)
        check(bool(instance.auth) == expected)
        check(emitted == [("signin", "success" if expected else "error")])

    config.update_course_config(account, "10", {"course_enabled": False})
    safe = {"auto_danmu": False, "auto_redpacket": False, **{f"type{i}": "off" for i in range(1, 6)}}
    config.update_course_config(account, "20", safe)
    check(not config.get_course_config(account, "10")["course_enabled"])
    check(config.get_course_config(account, "20")["course_enabled"])

    def synthetic_response(method, url, **kwargs):
        # Only the simulated classroom handshake is allowed; all answer and message routes fail.
        calls.append("handshake")
        require(url == config.api_url(domain, lesson.URL_CHECKIN) and method == "POST"
                and kwargs["json"]["lessonId"] == 101, "unexpected-action")
        return response({"lessonToken": "fixture-token"})

    lesson.http_request = synthetic_response
    ready, release = threading.Event(), threading.Event()
    seen, workers = [], []

    class Frames:
        def __init__(self, *, on_open, on_message, **ignored):
            self.open = on_open
            self.receive = on_message

        def send(self, payload):
            frame = json.loads(payload)
            seen.append(frame["op"] == "hello" and frame["lessonid"] == 101 and frame["userid"] == 1)

        def close(self):
            release.set()

        def run_forever(self, **unused):
            workers.append(threading.current_thread())
            self.open(self)
            self.receive(self, '{"op":"hello"}')
            self.receive(self, '{"op":"callpaused","name":"Other"}')
            self.receive(self, '{"op":"callpaused","name":"Fixture"}')
            # No answer processing beyond the upstream disabled-type guard.
            self.receive.__self__._problems[9] = {"problemId": 9, "problemType": 1}
            for _ in range(2):
                self.receive(self, '{"op":"unlockproblem","problem":{"prob":9}}')
            for _ in range(3):
                self.receive(self, '{"op":"newdanmu","danmu":"fixture"}')
            self.receive(self, '{"op":"gainbonus","redEnvelopeId":1}')
            ready.set()
            require(release.wait(5), "fixture-timeout")
            self.receive(self, '{"op":"lessonfinished"}')

    lesson.websocket.WebSocketApp = Frames
    watcher = monitor.Monitor(account, None)
    watcher._running = True
    # Perform a single real iteration of Monitor._run without sleeping for a production interval.
    watcher._wake_event = SimpleNamespace(clear=lambda: None, wait=lambda **kw: setattr(watcher, "_running", False))
    try:
        watcher._run()
        check(ready.wait(3))
        check(calls == ["user", "courses", "poll", "handshake"])
        check(seen == [True])
        check(watcher.get_active_lessons() == [{"lessonid": 101, "lessonname": "Lab", "classroomid": 20}])
        watcher._running = True
        watcher._sync_lessons(active, domain, marker)
        check(calls.count("handshake") == 1 and len(watcher.get_active_lessons()) == 1)
        # Reusing the active lesson ID with a different classroom does not force a fresh binding.
        watcher._sync_lessons([active[1] | {"classroomId": 99}], domain, marker)
        check(watcher.get_active_lessons()[0]["classroomid"] == 20 and calls.count("handshake") == 1)
        check(not echoes.is_set() and not bonuses.is_set())
    finally:
        release.set()
        for thread in workers:
            thread.join(3)
    check(len(workers) == 1 and not workers[0].is_alive() and not watcher.get_active_lessons())
    rows = event_log.load_recent(account)
    kinds = [row["type"] for row in rows]
    check(kinds == ["lesson_start", "signin", "call", "problem_received", "problem", "problem_received", "lesson_end"])
    check(rows[1]["status"] == "success" and rows[4]["status"] == "skipped" and rows[4]["message"] == "off")
    check(all(r["account_id"] == account and r["lessonid"] == 101 for r in rows))
    check(not event_log.load_recent("other"))
    check(marker not in json.dumps(rows) and "fixture-token" not in json.dumps(rows))
    # The reference uses the numeric user ID alone as the local account key.
    domain = next(item["key"] for item in config.DOMAIN_OPTIONS if item["key"] != domain)
    check(auth._persist_login("second", domain, marker) == account)
    check(config.get_domain(account) == domain and len(config.list_accounts_summary()) == 1)
    check(not config.get_course_config(account, "10")["course_enabled"])
    auth.handle_session_expired(account)
    check(not config.get_sessionid(account) and not config.get_account(account)["course_list"])
    check(len(event_log.load_recent(account)) == len(rows))
    check("fake-ai-only" in config._CONFIG_PATH.read_text(encoding="utf-8"))
    return {"checks": len(checks), "courses": len(cache), "active": len(active),
            "simulatedHandshakes": calls.count("handshake"), "events": len(rows), "independentReceipts": 0}


def main():
    require(sys.flags.isolated and sys.flags.no_site and sys.dont_write_bytecode, "use-python-I-S-B")
    require(len(sys.argv) == 2 and sys.argv[1] in {"upstream", "events"}, "mode")
    mode = sys.argv[1]
    violations = []
    with tempfile.TemporaryDirectory(dir=BASE, prefix="synthetic-") as isolated:
        directory = Path(isolated).resolve()
        unpack(directory)
        with contextlib.chdir(directory):
            isolate(directory, violations)
            summary = upstream(directory) if mode == "upstream" else events(directory)
    require(not violations, "blocked-side-effect")
    counts = " ".join(f"{k}={v}" for k, v in summary.items())
    print(f"YKT_HELPER_{mode.upper()}_OK {counts} socketAttempts=0")


if __name__ == "__main__":
    try:
        main()
    except Exception as failure:
        # Do not leak exception messages, fake session strings, paths, or event bodies.
        where = failure.__traceback__
        while where.tb_next:
            where = where.tb_next
        module = Path(where.tb_frame.f_code.co_filename).name
        print(f"YKT_HELPER_FAILED type={type(failure).__name__} module={module} line={where.tb_lineno}", file=sys.stderr)
        sys.exit(1)
