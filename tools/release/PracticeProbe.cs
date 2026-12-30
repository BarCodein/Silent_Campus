using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Automation;

// Only windows of this test's newly launched executable are eligible. No desktop-wide input.
internal static class PracticeProbe
{
    private const string Offline = "QuietCampus · 离线体验";
    private const string Study = "QuietCampus · 作业与小测";
    private delegate bool WindowCallback(IntPtr window, IntPtr data);
    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr window, out uint process);
    [DllImport("user32.dll")]
    private static extern bool EnumThreadWindows(uint thread, WindowCallback callback, IntPtr data);
    [DllImport("user32.dll")]
    private static extern bool IsWindowVisible(IntPtr window);
    [DllImport("user32.dll", EntryPoint = "GetWindowTextW", ExactSpelling = true, CharSet = CharSet.Unicode)]
    private static extern int GetWindowText(IntPtr window, StringBuilder text, int length);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern bool PostMessage(IntPtr window, uint message, IntPtr wParam, IntPtr lParam);

    private static bool Matches(IntPtr window, int process, string title)
    {
        uint pid;
        if (window == IntPtr.Zero || GetWindowThreadProcessId(window, out pid) == 0 ||
            pid != process || !IsWindowVisible(window)) return false;
        var caption = new StringBuilder(128);
        return GetWindowText(window, caption, caption.Capacity) > 0 && caption.ToString() == title;
    }

    // A modal JavaFX Stage is owned by the offline window, not its process's MainWindowHandle.
    private static IntPtr StudyWindow(uint thread, int process)
    {
        IntPtr found = IntPtr.Zero;
        bool duplicate = false;
        EnumThreadWindows(thread, delegate(IntPtr window, IntPtr unused) {
            if (Matches(window, process, Study)) {
                if (found != IntPtr.Zero) duplicate = true;
                found = window;
            }
            return true;
        }, IntPtr.Zero);
        if (duplicate) throw new InvalidOperationException();
        return found;
    }

    private sealed class View
    {
        private readonly List<string> labels = new List<string>();
        private readonly List<AutomationElement> buttons = new List<AutomationElement>();

        internal View(IntPtr window, int process)
        {
            var root = AutomationElement.FromHandle(window);
            if (root.Current.ProcessId != process) throw new InvalidOperationException();
            foreach (AutomationElement item in root.FindAll(TreeScope.Descendants, Condition.TrueCondition))
            {
                var state = item.Current;
                if (state.ProcessId != process || state.IsOffscreen) continue;
                if (state.ControlType == ControlType.Button)
                {
                    if (state.IsEnabled) buttons.Add(item);
                }
                else if (state.ControlType != ControlType.Edit && state.ControlType != ControlType.Document)
                {
                    labels.Add(state.Name ?? "");
                }
            }
        }

        internal bool Has(string text)
        {
            return labels.Exists(delegate(string label) { return label.Contains(text); });
        }

        internal AutomationElement Button(string caption, string accessibleName, AutomationElement exclude)
        {
            AutomationElement selected = null;
            foreach (var button in buttons)
            {
                string name = button.Current.Name;
                if (name != caption && name != accessibleName) continue;
                if (exclude != null && Automation.Compare(button, exclude)) continue;
                if (selected != null) throw new InvalidOperationException();
                selected = button;
            }
            return selected;
        }
    }

    private static int CheckStudy(Process owner, IntPtr offline)
    {
        uint pid;
        uint thread = GetWindowThreadProcessId(offline, out pid);
        if (thread == 0 || pid != owner.Id) return 10;
        if (!Matches(offline, owner.Id, Offline)) return 15;
        if (StudyWindow(thread, owner.Id) != IntPtr.Zero) return 11;
        var timer = Stopwatch.StartNew();
        int stage = 0;
        IntPtr modal = IntPtr.Zero;
        AutomationElement import = null;
        while (timer.Elapsed.TotalSeconds < 55)
        {
            Thread.Sleep(200);
            if (owner.HasExited || !Matches(offline, owner.Id, Offline)) return 12;
            var window = stage == 0 ? offline : StudyWindow(thread, owner.Id);
            if (stage == 8)
            {
                if (!IsWindowVisible(modal) && window == IntPtr.Zero) return 0;
                continue;
            }
            if (window == IntPtr.Zero) continue;
            if (stage > 0)
            {
                if (modal == IntPtr.Zero) modal = window;
                if (modal != window) return 13;
            }
            AutomationElement button;
            try
            {
                var view = new View(window, owner.Id);
                switch (stage)
                {
                    case 0:
                        button = view.Button("作业与小测", "打开离线作业与小测工作台，Ctrl + 8", null);
                        break;
                    case 1:
                        if (!view.Has("新草稿") && !view.Has("已载入示例")) continue;
                        button = view.Button("小测助手", "解析题目与核对候选，Ctrl + 2", null);
                        break;
                    case 2:
                        button = view.Button("读取样卷", "从离线示例插件读取有题号的练习卷", null);
                        import = button;
                        break;
                    case 3:
                        if (!view.Has("用插件样卷替换当前小测和答案")) continue;
                        button = view.Button("读取样卷", "读取样卷", import);
                        break;
                    case 4:
                        if (!view.Has("已通过离线插件读入 5 题") || !view.Has("可核算 4 题")) continue;
                        button = view.Button("填入空题", "仅给未填写且可核算的题目填入建议", null);
                        break;
                    case 5:
                        if (!view.Has("已填 4 题") || !view.Has("待填 1 题")) continue;
                        button = view.Button("核对题号", "通过离线插件重新读取样卷，比对批次、题号和选项顺序", null);
                        break;
                    case 6:
                        if (!view.Has("批次、题号与选项一致") || !view.Has("已核对 4 / 5 题的答案归属")
                            || !view.Has("未判分，未提交")) continue;
                        // WM_CLOSE only to the verified modal. Discard the isolated draft through its prompt.
                        if (!Matches(window, owner.Id, Study)
                            || !PostMessage(window, 0x0010, IntPtr.Zero, IntPtr.Zero)) return 14;
                        stage++;
                        continue;
                    default:
                        if (!view.Has("保留这次修改")) continue;
                        button = view.Button("放弃修改", "不保留未保存的修改并关闭", null);
                        break;
                }
            }
            catch (ElementNotAvailableException) { continue; } // Scene still changing; no invocation has occurred.
            if (button == null) continue;
            object pattern;
            if (!Matches(window, owner.Id, stage == 0 ? Offline : Study) || button.Current.ProcessId != owner.Id
                || !button.TryGetCurrentPattern(InvokePattern.Pattern, out pattern)) return 30 + stage;
            ((InvokePattern)pattern).Invoke();
            stage++;
        }
        return 20 + stage;
    }

    public static int Main(string[] args)
    {
        bool study = args.Length == 4 && args[2] == "study";
        if (!study && (args.Length != 3 || (args[2] != "offline" && args[2] != "warning"))) return 2;
        var owner = Process.GetProcessById(Int32.Parse(args[0]));
        if (!String.Equals(owner.MainModule.FileName, args[1], StringComparison.OrdinalIgnoreCase)
            || Path.GetFileName(args[1]) != "QuietCampus.exe") return 3;
        if (study)
        {
            try { return CheckStudy(owner, new IntPtr(Int64.Parse(args[3]))); }
            catch (InvalidOperationException) { return 40; }
            catch (COMException) { return 41; }
        }
        var timer = Stopwatch.StartNew();
        bool sawButton = false;
        while (timer.Elapsed.TotalSeconds < 16)
        {
            owner.Refresh();
            if (owner.HasExited || owner.MainWindowTitle != "QuietCampus · 选择工作区") return 4;
            var root = AutomationElement.FromHandle(owner.MainWindowHandle);
            if (root.Current.ProcessId != owner.Id) return 5;
            var elements = root.FindAll(TreeScope.Descendants, Condition.TrueCondition);
            AutomationElement offline = null;
            bool failure = false;
            foreach (AutomationElement item in elements)
            {
                if (item.Current.IsOffscreen || item.Current.ProcessId != owner.Id) continue;
                var name = item.Current.Name ?? "";
                if (name.Contains("无法加载离线样本") && name.Contains("重试")) failure = true;
                if (item.Current.ControlType == ControlType.Button && item.Current.IsEnabled &&
                    (name == "离线体验，使用合成数据" || name == "离线体验"))
                {
                    if (offline != null) return 6;
                    offline = item;
                    sawButton = true;
                }
            }
            if (offline != null)
            {
                if (args[2] == "warning" && failure) return 0;
                if (args[2] == "offline")
                {
                    object pattern;
                    if (!offline.TryGetCurrentPattern(InvokePattern.Pattern, out pattern)) return 7;
                    ((InvokePattern)pattern).Invoke();
                    return 0;
                }
            }
            Thread.Sleep(250);
        }
        return sawButton ? 8 : 9;
    }
}
