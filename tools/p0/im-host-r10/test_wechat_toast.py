"""Offline contract tests for the reviewed watcher. No network or Windows bindings."""
import asyncio
import hashlib
from pathlib import Path
import sys
from types import ModuleType, SimpleNamespace as Obj
from unittest import TestCase, main
from unittest.mock import patch


DIGEST = "9e1d633d40a621c34a780fafae168b64e94a671810af8d22d2fb48e6f5db7062"


def load_reviewed(path):
    data = path.read_bytes().replace(b"\r\n", b"\n")
    if hashlib.sha256(data).hexdigest() != DIGEST:
        raise ValueError("Expected the reviewed d9b9ae2 watcher.py")
    modules = {name: ModuleType(name) for name in (
        "winrt", "winrt.windows", "winrt.windows.ui", "winrt.windows.ui.notifications",
        "winrt.windows.ui.notifications.management")}
    modules["winrt.windows.ui.notifications"].NotificationKinds = Obj(TOAST=1)
    api = modules["winrt.windows.ui.notifications.management"]
    api.UserNotificationListener = Obj(current=None)
    api.UserNotificationListenerAccessStatus = Obj(ALLOWED=1)
    unit = ModuleType("offline_watcher")
    modules[unit.__name__] = unit
    with patch.dict(sys.modules, modules):
        exec(compile(data, "watcher.py", "exec"), unit.__dict__)
    return unit


def toast(key, body="提醒", label="微信", source="合成甲", package="synthetic.wx"):
    lines = [Obj(text=text) for text in (label, source, body)]
    binding = Obj(get_text_elements=lambda: lines)
    visual = Obj(get_binding=lambda _: binding)
    return Obj(id=key, app_info=Obj(app_user_model_id=package), notification=Obj(visual=visual))


class TestUpstream(TestCase):
    """These assertions pin observed behavior, including known limitations."""

    def run_poll(self, *frames, access=1):
        sent, states, reads, prompts, checks = [], [], [], [], []
        watcher = upstream.WeChatWatcher(sent.append, states.append, poll_interval=0)
        frames = iter(frames)

        async def read(kind):
            self.assertEqual(kind, 1)
            reads.append(kind)
            frame = next(frames, None)
            if frame is None:
                watcher.stop()
                return []
            if isinstance(frame, Exception):
                raise frame
            return frame

        async def request():
            prompts.append(1)
            return access

        endpoint = Obj(get_access_status=lambda: checks.append(1) or access, request_access_async=request,
                       get_notifications_async=read)
        with patch.object(upstream.UserNotificationListener, "current", endpoint):
            asyncio.run(asyncio.wait_for(watcher._run(), timeout=2))
        self.checks = len(checks)
        self.last = states, len(reads), len(prompts)
        return sent

    def test_bootstrap_and_new(self):
        a, b = toast(1), toast(2, "新增")
        self.assertEqual([x.notif_id for x in self.run_poll([a], [a, b], [a, b])], [2])

    def test_restart_suppresses_still_present(self):
        self.assertEqual(self.run_poll([toast(2)], [toast(2)]), [])

    def test_gap_between_polls_has_no_evidence(self):
        self.assertEqual(self.run_poll([], [], []), [])

    def test_same_content_new_ids_collapsed(self):
        self.assertEqual(len(self.run_poll([], [toast(1), toast(2)])), 1)

    def test_updated_slot_emits_again(self):
        self.assertEqual(len(self.run_poll([], [toast(7)], [toast(7, "修改")])), 2)

    def test_failed_baseline_replays_old(self):
        self.assertEqual(len(self.run_poll(OSError(), [toast(9)])), 1)
        self.assertEqual(self.last[0], ["watching"])

    def test_wrong_app_with_wechat_prefix_is_accepted(self):
        fake = toast(3, label="微信模拟器", package="synthetic.other")
        self.assertEqual(len(self.run_poll([], [fake])), 1)

    def test_qq_not_supported(self):
        self.assertEqual(self.run_poll([], [toast(9, label="QQ", package="synthetic.qq")]), [])

    def test_private_time_misread_as_sender(self):
        result = self.run_poll([], [toast(3, "08:30上课")])
        self.assertEqual(result[0].sender, "08")

    def test_hidden_body_still_emits(self):
        self.assertEqual(self.run_poll([], [toast(1, "")])[0].content, "")

    def test_denial_requests_once_then_no_read(self):
        self.assertEqual(self.run_poll(access=0), [])
        self.assertEqual(self.last, (["requesting_access", "access_denied"], 0, 1))

    def test_unavailable_notification_scope_not_checked_each_poll(self):
        self.run_poll([], [], [])
        self.assertEqual(self.checks, 1)
        self.assertEqual(self.last[0], ["watching"])


if __name__ == "__main__":
    if not sys.flags.isolated or not sys.flags.no_site or len(sys.argv) != 2:
        raise SystemExit("python -I -B -S test_wechat_toast.py PATH_TO_REVIEWED_WATCHER")
    upstream = load_reviewed(Path(sys.argv.pop()))
    main(verbosity=2)
