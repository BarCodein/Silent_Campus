using System;
using System.Diagnostics;
using System.IO;
using System.Threading;
using System.Windows.Automation;

// Only the selector in this test's newly launched executable is eligible. No desktop-wide input.
internal static class PracticeProbe
{
    public static int Main(string[] args)
    {
        if (args.Length != 3 || (args[2] != "offline" && args[2] != "warning")) return 2;
        var owner = Process.GetProcessById(Int32.Parse(args[0]));
        if (!String.Equals(owner.MainModule.FileName, args[1], StringComparison.OrdinalIgnoreCase)
            || Path.GetFileName(args[1]) != "QuietCampus.exe") return 3;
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
