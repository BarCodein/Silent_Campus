using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Automation;
using System.Windows.Forms;

// Round-nine D observer. It starts its own synthetic target process, verifies
// the child window PID/handle, and reads only that window's subtree. It never
// reads the independent mutation plan or the target's truth log.
internal static class ImPassiveObserver
{
    private const int RevokeAfterMs = 9200;
    private const int MaxObserveMs = 14000;
    private const int PollMs = 100;
    private const int NodeLimit = 64;
    private const int SnapshotTimeMs = 250;
    private static readonly DateTimeFormatInfo Inv = DateTimeFormatInfo.InvariantInfo;
    private static readonly Regex ItemPattern = new Regex(
        @"^(e[0-9]+) \| (DIRECT|GROUP)( \| .*)?$", RegexOptions.CultureInvariant);

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);

    [DllImport("user32.dll")]
    private static extern bool IsWindow(IntPtr hwnd);

    [DllImport("user32.dll")]
    private static extern IntPtr GetForegroundWindow();

    private static string Utc(DateTime value)
    {
        return value.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'", Inv);
    }

    private static void PumpOnce()
    {
        Application.DoEvents();
        Thread.Sleep(15);
    }

    private static void PumpFor(int milliseconds)
    {
        Stopwatch watch = Stopwatch.StartNew();
        while (watch.ElapsedMilliseconds < milliseconds)
        {
            Application.DoEvents();
            Thread.Sleep(15);
        }
    }

    private static string QuoteArg(string value)
    {
        return "\"" + value.Replace("\"", "\\\"") + "\"";
    }

    private static string ReadLineWithTimeout(StreamReader reader, int milliseconds)
    {
        Task<string> read = Task.Run(new Func<string>(reader.ReadLine));
        return read.Wait(milliseconds) ? read.Result : null;
    }

    private sealed class ControlLine
    {
        public string Type;
        public IntPtr Hwnd;
        public int Pid;
        public DateTime Utc;
    }

    private sealed class ChildProcess
    {
        public Process Process;
        public IntPtr InitialHwnd;
        public int Pid;
        private readonly List<ControlLine> lines = new List<ControlLine>();

        public static ChildProcess Start(
            string targetExe, string platform, string planPath, string truthPath)
        {
            var info = new ProcessStartInfo
            {
                FileName = targetExe,
                Arguments = "target " + platform + " " + QuoteArg(planPath) + " " + QuoteArg(truthPath),
                UseShellExecute = false,
                RedirectStandardInput = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                CreateNoWindow = true
            };
            Process process = Process.Start(info);
            string ready = ReadLineWithTimeout(process.StandardOutput, 10000);
            if (ready == null)
            {
                try { process.Kill(); } catch { }
                process.Dispose();
                throw new InvalidOperationException("no READY control line");
            }
            ControlLine first = ParseLine(ready, DateTime.UtcNow);
            if (first == null || first.Type != "READY")
            {
                try { process.Kill(); } catch { }
                process.Dispose();
                throw new InvalidOperationException("bad READY control line");
            }
            var child = new ChildProcess
            {
                Process = process,
                InitialHwnd = first.Hwnd,
                Pid = first.Pid
            };
            var reader = new Thread(delegate()
            {
                try
                {
                    string line;
                    while ((line = process.StandardOutput.ReadLine()) != null)
                    {
                        ControlLine parsed = ParseLine(line, DateTime.UtcNow);
                        if (parsed == null) continue;
                        lock (child.lines) child.lines.Add(parsed);
                    }
                }
                catch (Exception)
                {
                }
            });
            reader.IsBackground = true;
            reader.Start();
            var errors = new Thread(delegate()
            {
                try { while (process.StandardError.ReadLine() != null) { } }
                catch (Exception) { }
            });
            errors.IsBackground = true;
            errors.Start();
            return child;
        }

        private static ControlLine ParseLine(string line, DateTime utc)
        {
            string[] parts = line.Trim().Split(new char[] { ' ' }, StringSplitOptions.RemoveEmptyEntries);
            if (parts.Length != 3) return null;
            if (parts[0] != "READY" && parts[0] != "REBUILT") return null;
            if (!parts[1].StartsWith("hwnd=") || !parts[2].StartsWith("pid=")) return null;
            long hwnd;
            int pid;
            if (!long.TryParse(parts[1].Substring(5), NumberStyles.Integer, Inv, out hwnd)) return null;
            if (!int.TryParse(parts[2].Substring(4), NumberStyles.Integer, Inv, out pid)) return null;
            return new ControlLine { Type = parts[0], Hwnd = new IntPtr(hwnd), Pid = pid, Utc = utc };
        }

        public void Send(string text)
        {
            Process.StandardInput.WriteLine(text);
            Process.StandardInput.Flush();
        }

        public List<ControlLine> TakeLines()
        {
            lock (lines)
            {
                var copy = new List<ControlLine>(lines);
                lines.Clear();
                return copy;
            }
        }

        public bool HasExited
        {
            get { return Process.HasExited; }
        }

        public bool WaitForExit(int milliseconds)
        {
            try { return Process.WaitForExit(milliseconds); }
            catch (Exception) { return true; }
        }

        public void Dispose()
        {
            if (Process == null) return;
            try
            {
                if (!Process.HasExited)
                {
                    try { Send("quit"); } catch (Exception) { }
                    if (!Process.WaitForExit(1500))
                    {
                        try { Process.Kill(); } catch (Exception) { }
                        Process.WaitForExit(1500);
                    }
                }
            }
            finally
            {
                Process.Dispose();
                Process = null;
            }
        }
    }

    private static bool VerifyWindow(IntPtr hwnd, int expectedPid, out string reason)
    {
        reason = "";
        if (hwnd == IntPtr.Zero || !IsWindow(hwnd))
        {
            reason = "WINDOW_INVALID";
            return false;
        }
        uint owner;
        if (GetWindowThreadProcessId(hwnd, out owner) == 0 || owner != (uint)expectedPid)
        {
            reason = "PID_MISMATCH";
            return false;
        }
        try
        {
            AutomationElement root = AutomationElement.FromHandle(hwnd);
            if (root == null)
            {
                reason = "UIA_NULL";
                return false;
            }
            if (root.Current.ProcessId != expectedPid)
            {
                reason = "UIA_PID_MISMATCH";
                return false;
            }
        }
        catch (Exception)
        {
            reason = "UIA_UNAVAILABLE";
            return false;
        }
        return true;
    }

    private sealed class FocusTracker
    {
        public readonly IntPtr Initial;
        public bool ChildForeground;
        public int Checks;
        public int Changes;
        public int ChildForegroundCount;
        private IntPtr currentWindow;
        private IntPtr previous;

        public FocusTracker(IntPtr initial)
        {
            Initial = initial;
            previous = initial;
        }

        public void SetWindow(IntPtr hwnd)
        {
            currentWindow = hwnd;
        }

        public void Check()
        {
            IntPtr current = GetForegroundWindow();
            Checks++;
            if (current != previous) Changes++;
            if (currentWindow != IntPtr.Zero && current == currentWindow)
            {
                ChildForeground = true;
                ChildForegroundCount++;
            }
            previous = current;
        }
    }

    private sealed class CallbackEvent
    {
        public string Kind;
        public string Detail;
        public DateTime Utc;
    }

    private sealed class CallbackSink
    {
        private readonly object gate = new object();
        private readonly List<CallbackEvent> events = new List<CallbackEvent>();
        public volatile bool Accepting = true;
        public int LateCallbacks;

        public void Add(string kind, string detail)
        {
            DateTime utc = DateTime.UtcNow;
            lock (gate)
            {
                if (!Accepting)
                {
                    LateCallbacks++;
                    return;
                }
                events.Add(new CallbackEvent { Kind = kind, Detail = detail, Utc = utc });
            }
        }

        public List<CallbackEvent> Take()
        {
            lock (gate)
            {
                var copy = new List<CallbackEvent>(events);
                copy.Sort(delegate(CallbackEvent left, CallbackEvent right)
                {
                    return left.Utc.CompareTo(right.Utc);
                });
                return copy;
            }
        }
    }

    private static void Subscribe(
        AutomationElement root, StructureChangedEventHandler structure,
        AutomationPropertyChangedEventHandler property)
    {
        Automation.AddStructureChangedEventHandler(root, TreeScope.Descendants, structure);
        Automation.AddAutomationPropertyChangedEventHandler(root, TreeScope.Descendants, property,
            AutomationElement.NameProperty, ValuePattern.ValueProperty,
            AutomationElement.IsOffscreenProperty);
    }

    private static bool TryUnsubscribe(
        AutomationElement root, StructureChangedEventHandler structure,
        AutomationPropertyChangedEventHandler property)
    {
        if (root == null) return false;
        bool ok = true;
        try { Automation.RemoveStructureChangedEventHandler(root, structure); }
        catch (Exception) { ok = false; }
        try { Automation.RemoveAutomationPropertyChangedEventHandler(root, property); }
        catch (Exception) { ok = false; }
        return ok;
    }

    private static void WriteLines(string path, string text)
    {
        File.WriteAllText(path, text, new UTF8Encoding(false));
    }

    private static void WriteSummary(string path, List<KeyValuePair<string, string>> rows)
    {
        var text = new StringBuilder();
        text.Append("metric\tvalue\n");
        foreach (KeyValuePair<string, string> row in rows)
        {
            text.Append(row.Key).Append('\t').Append(row.Value).Append('\n');
        }
        WriteLines(path, text.ToString());
    }

    private static string Bool(bool value)
    {
        return value ? "true" : "false";
    }

    private static int ObserveCallbacks(
        bool closeMode, string targetExe, string planPath, string truthPath,
        string platform, string prefix)
    {
        string eventsPath = prefix + "-events.tsv";
        string summaryPath = prefix + "-summary.tsv";
        var sink = new CallbackSink();
        FocusTracker focus = new FocusTracker(GetForegroundWindow());
        ChildProcess child = null;
        bool halted = false;
        string haltReason = "";
        bool rebuildObserved = false;
        bool rebuildVerified = false;
        bool oldHandleUnavailable = false;
        bool revoked = closeMode ? false : false;
        bool unsubscribedAtRevoke = false;
        bool unsubscribedAtExit = false;
        DateTime goUtc = default(DateTime);
        DateTime revokedUtc = default(DateTime);
        DateTime exitUtc = default(DateTime);
        DateTime rebuildUtc = default(DateTime);
        int windowGenerations = 1;
        try
        {
            child = ChildProcess.Start(targetExe, platform, planPath, truthPath);
            string reason;
            if (!VerifyWindow(child.InitialHwnd, child.Pid, out reason))
            {
                throw new InvalidOperationException("initial " + reason);
            }
            IntPtr currentHwnd = child.InitialHwnd;
            AutomationElement root = AutomationElement.FromHandle(currentHwnd);
            StructureChangedEventHandler structure = null;
            AutomationPropertyChangedEventHandler property = null;
            structure = new StructureChangedEventHandler(delegate(object sender, StructureChangedEventArgs args)
            {
                sink.Add("structure", args.StructureChangeType.ToString());
            });
            property = new AutomationPropertyChangedEventHandler(delegate(object sender, AutomationPropertyChangedEventArgs args)
            {
                string detail = args.Property == AutomationElement.NameProperty ? "name"
                    : args.Property == ValuePattern.ValueProperty ? "value"
                    : args.Property == AutomationElement.IsOffscreenProperty ? "offscreen" : "other";
                sink.Add("property", detail);
            });
            Subscribe(root, structure, property);
            focus.SetWindow(currentHwnd);
            goUtc = DateTime.UtcNow;
            child.Send("go");
            Stopwatch clock = Stopwatch.StartNew();
            int lastFocusMs = 0;
            while (true)
            {
                PumpOnce();
                foreach (ControlLine line in child.TakeLines())
                {
                    if (line.Type != "REBUILT") continue;
                    rebuildObserved = true;
                    if (line.Pid != child.Pid)
                    {
                        halted = true;
                        haltReason = "REBUILT_PID_MISMATCH";
                        break;
                    }
                    if (!VerifyWindow(line.Hwnd, child.Pid, out reason))
                    {
                        halted = true;
                        haltReason = "REBUILT_" + reason;
                        break;
                    }
                    IntPtr oldHwnd = currentHwnd;
                    oldHandleUnavailable = oldHwnd != IntPtr.Zero && !IsWindow(oldHwnd);
                    TryUnsubscribe(root, structure, property);
                    currentHwnd = line.Hwnd;
                    windowGenerations++;
                    root = AutomationElement.FromHandle(currentHwnd);
                    Subscribe(root, structure, property);
                    rebuildVerified = true;
                    rebuildUtc = line.Utc;
                    focus.SetWindow(currentHwnd);
                }
                if (halted) break;
                if (clock.ElapsedMilliseconds - lastFocusMs >= 100)
                {
                    focus.Check();
                    lastFocusMs = (int)clock.ElapsedMilliseconds;
                }
                if (!closeMode && !revoked && clock.ElapsedMilliseconds >= RevokeAfterMs)
                {
                    revoked = true;
                    revokedUtc = DateTime.UtcNow;
                    sink.Accepting = false;
                    unsubscribedAtRevoke = TryUnsubscribe(root, structure, property);
                }
                if (child.HasExited)
                {
                    exitUtc = DateTime.UtcNow;
                    break;
                }
                if (clock.ElapsedMilliseconds > MaxObserveMs)
                {
                    halted = true;
                    haltReason = "TIMEOUT";
                    break;
                }
            }
            if (closeMode && !halted)
            {
                PumpFor(500);
                unsubscribedAtExit = TryUnsubscribe(root, structure, property);
                sink.Accepting = false;
                PumpFor(300);
            }
            else if (!closeMode)
            {
                PumpFor(300);
            }
            if (!closeMode && !revoked)
            {
                TryUnsubscribe(root, structure, property);
                sink.Accepting = false;
                PumpFor(200);
            }
            List<CallbackEvent> events = sink.Take();
            var eventText = new StringBuilder("kind\tutc\tdetail\n");
            int structureCount = 0;
            int propertyName = 0;
            int propertyValue = 0;
            int propertyOther = 0;
            int afterExit = 0;
            foreach (CallbackEvent item in events)
            {
                eventText.Append(item.Kind).Append('\t').Append(Utc(item.Utc)).Append('\t').Append(item.Detail).Append('\n');
                if (item.Kind == "structure") structureCount++;
                else if (item.Detail == "name") propertyName++;
                else if (item.Detail == "value") propertyValue++;
                else propertyOther++;
                if (exitUtc != default(DateTime) && item.Utc > exitUtc) afterExit++;
            }
            WriteLines(eventsPath, eventText.ToString());
            var rows = new List<KeyValuePair<string, string>>();
            rows.Add(new KeyValuePair<string, string>("mode", closeMode ? "callbacks-close" : "callbacks"));
            rows.Add(new KeyValuePair<string, string>("platform", platform));
            rows.Add(new KeyValuePair<string, string>("initialWindowVerified", "true"));
            rows.Add(new KeyValuePair<string, string>("targetPidVerified", "true"));
            rows.Add(new KeyValuePair<string, string>("goUtc", Utc(goUtc)));
            rows.Add(new KeyValuePair<string, string>("revoked", Bool(revoked)));
            rows.Add(new KeyValuePair<string, string>("revokedUtc", revoked ? Utc(revokedUtc) : ""));
            rows.Add(new KeyValuePair<string, string>("exitUtc", exitUtc == default(DateTime) ? "" : Utc(exitUtc)));
            rows.Add(new KeyValuePair<string, string>("halted", Bool(halted)));
            rows.Add(new KeyValuePair<string, string>("haltReason", haltReason));
            rows.Add(new KeyValuePair<string, string>("rebuildObserved", Bool(rebuildObserved)));
            rows.Add(new KeyValuePair<string, string>("rebuildVerified", Bool(rebuildVerified)));
            rows.Add(new KeyValuePair<string, string>("oldHandleUnavailable", Bool(oldHandleUnavailable)));
            rows.Add(new KeyValuePair<string, string>("windowGenerations", windowGenerations.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("callbacksTotal", events.Count.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("callbacksStructure", structureCount.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("callbacksPropertyName", propertyName.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("callbacksPropertyValue", propertyValue.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("callbacksPropertyOther", propertyOther.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("callbacksAfterExit", afterExit.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("lateCallbacksAfterRevoke", sink.LateCallbacks.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("callbacksAfterUnsubscribe", closeMode ? sink.LateCallbacks.ToString(Inv) : "0"));
            rows.Add(new KeyValuePair<string, string>("unsubscribedAtRevoke", Bool(unsubscribedAtRevoke)));
            rows.Add(new KeyValuePair<string, string>("unsubscribedAtExit", Bool(unsubscribedAtExit)));
            rows.Add(new KeyValuePair<string, string>("focusChecks", focus.Checks.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("foregroundChanges", focus.Changes.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("childForeground", Bool(focus.ChildForeground)));
            rows.Add(new KeyValuePair<string, string>("childForegroundCount", focus.ChildForegroundCount.ToString(Inv)));
            WriteSummary(summaryPath, rows);
            Console.WriteLine("OBSERVER_OK mode=" + (closeMode ? "callbacks-close" : "callbacks")
                + " platform=" + platform + " callbacks=" + events.Count.ToString(Inv)
                + " lateCallbacks=" + sink.LateCallbacks.ToString(Inv)
                + " afterExit=" + afterExit.ToString(Inv));
            return halted ? 3 : 0;
        }
        catch (Exception error)
        {
            Console.Error.WriteLine("OBSERVER_FAILED reason=" + error.GetType().Name);
            try
            {
                var rows = new List<KeyValuePair<string, string>>();
                rows.Add(new KeyValuePair<string, string>("mode", closeMode ? "callbacks-close" : "callbacks"));
                rows.Add(new KeyValuePair<string, string>("platform", platform));
                rows.Add(new KeyValuePair<string, string>("halted", "true"));
                rows.Add(new KeyValuePair<string, string>("haltReason", error.GetType().Name));
                WriteSummary(summaryPath, rows);
            }
            catch (Exception) { }
            return 1;
        }
        finally
        {
            if (child != null) child.Dispose();
        }
    }

    private sealed class ItemInfo
    {
        public string Id;
        public string Kind;
        public string Runtime;
    }

    private sealed class SnapshotInfo
    {
        public readonly List<ItemInfo> Items = new List<ItemInfo>();
        public int Nodes;
        public long ElapsedMs;
        public bool BudgetHit;
    }

    private static SnapshotInfo ReadBoundedSnapshot(AutomationElement root)
    {
        Stopwatch watch = Stopwatch.StartNew();
        var info = new SnapshotInfo();
        AutomationElementCollection all = root.FindAll(TreeScope.Descendants, Condition.TrueCondition);
        int nodes = 0;
        foreach (AutomationElement element in all)
        {
            if (nodes >= NodeLimit || watch.ElapsedMilliseconds > SnapshotTimeMs)
            {
                info.BudgetHit = true;
                break;
            }
            nodes++;
            try
            {
                if (element.Current.ControlType != ControlType.ListItem) continue;
                string name = element.Current.Name ?? "";
                Match match = ItemPattern.Match(name);
                if (!match.Success) continue;
                int[] runtime = element.GetRuntimeId();
                if (runtime == null || runtime.Length == 0) continue;
                string[] pieces = new string[runtime.Length];
                for (int i = 0; i < runtime.Length; i++) pieces[i] = runtime[i].ToString(Inv);
                info.Items.Add(new ItemInfo
                {
                    Id = match.Groups[1].Value,
                    Kind = match.Groups[2].Value,
                    Runtime = string.Join(".", pieces)
                });
            }
            catch (Exception)
            {
            }
        }
        info.Nodes = nodes;
        info.ElapsedMs = watch.ElapsedMilliseconds;
        return info;
    }

    private static int ObserveSnapshots(
        string targetExe, string planPath, string truthPath, string platform, string prefix)
    {
        string eventsPath = prefix + "-events.tsv";
        string summaryPath = prefix + "-summary.tsv";
        FocusTracker focus = new FocusTracker(GetForegroundWindow());
        ChildProcess child = null;
        var events = new List<string[]>();
        bool halted = false;
        string haltReason = "";
        bool rebuildObserved = false;
        bool rebuildVerified = false;
        bool oldHandleUnavailable = false;
        bool revoked = false;
        bool accepting = true;
        bool awaitingRebuild = false;
        bool blind = false;
        bool baselinePending = false;
        DateTime goUtc = default(DateTime);
        DateTime revokedUtc = default(DateTime);
        DateTime exitUtc = default(DateTime);
        DateTime rebuildUtc = default(DateTime);
        int windowGenerations = 1;
        int gaps = 0;
        int baselines = 0;
        int alerts = 0;
        int suppressedReuse = 0;
        int snapshotCount = 0;
        int maxNodes = 0;
        long maxSnapshotMs = 0;
        int budgetExceeded = 0;
        int snapshotErrors = 0;
        try
        {
            child = ChildProcess.Start(targetExe, platform, planPath, truthPath);
            string reason;
            if (!VerifyWindow(child.InitialHwnd, child.Pid, out reason))
            {
                throw new InvalidOperationException("initial " + reason);
            }
            IntPtr currentHwnd = child.InitialHwnd;
            AutomationElement root = AutomationElement.FromHandle(currentHwnd);
            focus.SetWindow(currentHwnd);
            var knownIds = new HashSet<string>();
            var runtimeToId = new Dictionary<string, string>();
            SnapshotInfo initial = ReadBoundedSnapshot(root);
            snapshotCount++;
            maxNodes = Math.Max(maxNodes, initial.Nodes);
            maxSnapshotMs = Math.Max(maxSnapshotMs, initial.ElapsedMs);
            if (initial.BudgetHit) budgetExceeded++;
            var initialIds = new List<string>();
            foreach (ItemInfo item in initial.Items)
            {
                knownIds.Add(item.Id);
                runtimeToId[item.Runtime] = item.Id;
                initialIds.Add(item.Id);
            }
            baselines++;
            events.Add(new string[] { "BASELINE", Utc(DateTime.UtcNow), string.Join(",", initialIds), "initial", "1" });
            goUtc = DateTime.UtcNow;
            child.Send("go");
            Stopwatch clock = Stopwatch.StartNew();
            int lastFocusMs = 0;
            long nextPoll = 0;
            while (true)
            {
                PumpOnce();
                foreach (ControlLine line in child.TakeLines())
                {
                    if (line.Type != "REBUILT") continue;
                    rebuildObserved = true;
                    if (line.Pid != child.Pid)
                    {
                        halted = true;
                        haltReason = "REBUILT_PID_MISMATCH";
                        break;
                    }
                    if (!VerifyWindow(line.Hwnd, child.Pid, out reason))
                    {
                        halted = true;
                        haltReason = "REBUILT_" + reason;
                        break;
                    }
                    IntPtr oldHwnd = currentHwnd;
                    oldHandleUnavailable = oldHwnd != IntPtr.Zero && !IsWindow(oldHwnd);
                    if (!awaitingRebuild)
                    {
                        gaps++;
                        events.Add(new string[] { "GAP", Utc(DateTime.UtcNow), "window_rebuilt", "", windowGenerations.ToString(Inv) });
                    }
                    currentHwnd = line.Hwnd;
                    windowGenerations++;
                    root = AutomationElement.FromHandle(currentHwnd);
                    baselinePending = true;
                    awaitingRebuild = false;
                    blind = false;
                    rebuildVerified = true;
                    rebuildUtc = line.Utc;
                    focus.SetWindow(currentHwnd);
                }
                if (halted) break;
                if (clock.ElapsedMilliseconds - lastFocusMs >= 100)
                {
                    focus.Check();
                    lastFocusMs = (int)clock.ElapsedMilliseconds;
                }
                if (!revoked && clock.ElapsedMilliseconds >= RevokeAfterMs)
                {
                    revoked = true;
                    accepting = false;
                    revokedUtc = DateTime.UtcNow;
                    events.Add(new string[] { "REVOKED", Utc(revokedUtc), "", "", windowGenerations.ToString(Inv) });
                }
                if (child.HasExited)
                {
                    exitUtc = DateTime.UtcNow;
                    events.Add(new string[] { "EXIT", Utc(exitUtc), "", "", windowGenerations.ToString(Inv) });
                    break;
                }
                if (clock.ElapsedMilliseconds > MaxObserveMs)
                {
                    halted = true;
                    haltReason = "TIMEOUT";
                    break;
                }
                if (!accepting) { Thread.Sleep(15); continue; }
                if (awaitingRebuild) { Thread.Sleep(15); continue; }
                if (clock.ElapsedMilliseconds < nextPoll) { Thread.Sleep(15); continue; }
                nextPoll = clock.ElapsedMilliseconds + PollMs;
                if (!IsWindow(currentHwnd))
                {
                    if (!awaitingRebuild)
                    {
                        awaitingRebuild = true;
                        baselinePending = true;
                        blind = true;
                        gaps++;
                        events.Add(new string[] { "GAP", Utc(DateTime.UtcNow), "window_lost", "", windowGenerations.ToString(Inv) });
                    }
                    continue;
                }
                if (!VerifyWindow(currentHwnd, child.Pid, out reason))
                {
                    halted = true;
                    haltReason = reason;
                    events.Add(new string[] { "HALT", Utc(DateTime.UtcNow), reason, "", windowGenerations.ToString(Inv) });
                    break;
                }
                SnapshotInfo snapshot;
                try
                {
                    snapshot = ReadBoundedSnapshot(root);
                }
                catch (Exception)
                {
                    snapshotErrors++;
                    if (!IsWindow(currentHwnd))
                    {
                        awaitingRebuild = true;
                        baselinePending = true;
                        blind = true;
                        gaps++;
                        events.Add(new string[] { "GAP", Utc(DateTime.UtcNow), "window_lost", "", windowGenerations.ToString(Inv) });
                    }
                    continue;
                }
                snapshotCount++;
                maxNodes = Math.Max(maxNodes, snapshot.Nodes);
                maxSnapshotMs = Math.Max(maxSnapshotMs, snapshot.ElapsedMs);
                if (snapshot.BudgetHit) budgetExceeded++;
                if (snapshot.Items.Count == 0)
                {
                    if (!blind)
                    {
                        blind = true;
                        baselinePending = true;
                        gaps++;
                        events.Add(new string[] { "GAP", Utc(DateTime.UtcNow), "no_visible_items", "", windowGenerations.ToString(Inv) });
                    }
                    continue;
                }
                if (baselinePending)
                {
                    var ids = new List<string>();
                    foreach (ItemInfo item in snapshot.Items)
                    {
                        knownIds.Add(item.Id);
                        runtimeToId[item.Runtime] = item.Id;
                        ids.Add(item.Id);
                    }
                    baselinePending = false;
                    blind = false;
                    baselines++;
                    events.Add(new string[] { "BASELINE", Utc(DateTime.UtcNow), string.Join(",", ids), "restored", windowGenerations.ToString(Inv) });
                    continue;
                }
                DateTime seenUtc = DateTime.UtcNow;
                foreach (ItemInfo item in snapshot.Items)
                {
                    if (knownIds.Contains(item.Id))
                    {
                        runtimeToId[item.Runtime] = item.Id;
                        continue;
                    }
                    string prior;
                    if (runtimeToId.TryGetValue(item.Runtime, out prior))
                    {
                        knownIds.Add(item.Id);
                        runtimeToId[item.Runtime] = item.Id;
                        suppressedReuse++;
                        events.Add(new string[] { "SUPPRESSED", Utc(seenUtc), "reused", item.Id, windowGenerations.ToString(Inv) });
                        continue;
                    }
                    knownIds.Add(item.Id);
                    runtimeToId[item.Runtime] = item.Id;
                    alerts++;
                    events.Add(new string[] { "DETECTION", Utc(seenUtc), item.Id, item.Kind, windowGenerations.ToString(Inv) });
                }
                blind = false;
            }
            events.Sort(delegate(string[] left, string[] right)
            {
                return String.CompareOrdinal(left[1], right[1]);
            });
            var eventText = new StringBuilder("event\tutc\targ1\targ2\targ3\n");
            foreach (string[] row in events)
            {
                eventText.Append(row[0]).Append('\t').Append(row[1]).Append('\t').Append(row[2]).Append('\t')
                    .Append(row[3]).Append('\t').Append(row[4]).Append('\n');
            }
            WriteLines(eventsPath, eventText.ToString());
            var rows = new List<KeyValuePair<string, string>>();
            rows.Add(new KeyValuePair<string, string>("mode", "snapshots"));
            rows.Add(new KeyValuePair<string, string>("platform", platform));
            rows.Add(new KeyValuePair<string, string>("initialWindowVerified", "true"));
            rows.Add(new KeyValuePair<string, string>("targetPidVerified", "true"));
            rows.Add(new KeyValuePair<string, string>("goUtc", Utc(goUtc)));
            rows.Add(new KeyValuePair<string, string>("revoked", Bool(revoked)));
            rows.Add(new KeyValuePair<string, string>("revokedUtc", revoked ? Utc(revokedUtc) : ""));
            rows.Add(new KeyValuePair<string, string>("exitUtc", exitUtc == default(DateTime) ? "" : Utc(exitUtc)));
            rows.Add(new KeyValuePair<string, string>("halted", Bool(halted)));
            rows.Add(new KeyValuePair<string, string>("haltReason", haltReason));
            rows.Add(new KeyValuePair<string, string>("rebuildObserved", Bool(rebuildObserved)));
            rows.Add(new KeyValuePair<string, string>("rebuildVerified", Bool(rebuildVerified)));
            rows.Add(new KeyValuePair<string, string>("oldHandleUnavailable", Bool(oldHandleUnavailable)));
            rows.Add(new KeyValuePair<string, string>("windowGenerations", windowGenerations.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("snapshots", snapshotCount.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("alerts", alerts.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("baselines", baselines.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("gaps", gaps.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("suppressedReuse", suppressedReuse.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("snapshotErrors", snapshotErrors.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("maxNodesScanned", maxNodes.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("maxSnapshotMs", maxSnapshotMs.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("nodeLimit", NodeLimit.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("timeLimitMs", SnapshotTimeMs.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("pollMs", PollMs.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("budgetExceededCount", budgetExceeded.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("focusChecks", focus.Checks.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("foregroundChanges", focus.Changes.ToString(Inv)));
            rows.Add(new KeyValuePair<string, string>("childForeground", Bool(focus.ChildForeground)));
            rows.Add(new KeyValuePair<string, string>("childForegroundCount", focus.ChildForegroundCount.ToString(Inv)));
            WriteSummary(summaryPath, rows);
            Console.WriteLine("OBSERVER_OK mode=snapshots platform=" + platform + " alerts=" + alerts.ToString(Inv)
                + " snapshots=" + snapshotCount.ToString(Inv) + " gaps=" + gaps.ToString(Inv));
            return halted ? 3 : 0;
        }
        catch (Exception error)
        {
            Console.Error.WriteLine("OBSERVER_FAILED reason=" + error.GetType().Name);
            try
            {
                var rows = new List<KeyValuePair<string, string>>();
                rows.Add(new KeyValuePair<string, string>("mode", "snapshots"));
                rows.Add(new KeyValuePair<string, string>("platform", platform));
                rows.Add(new KeyValuePair<string, string>("halted", "true"));
                rows.Add(new KeyValuePair<string, string>("haltReason", error.GetType().Name));
                WriteSummary(summaryPath, rows);
            }
            catch (Exception) { }
            return 1;
        }
        finally
        {
            if (child != null) child.Dispose();
        }
    }

    private static int GuardCheck(string targetExe, string planPath, string truthPath, string outputPath)
    {
        ChildProcess child = null;
        var rows = new List<string>();
        bool ok = false;
        try
        {
            child = ChildProcess.Start(targetExe, "QQ", planPath, truthPath);
            string reason;
            bool valid = VerifyWindow(child.InitialHwnd, child.Pid, out reason);
            string validReason = reason;
            bool wrongPid = VerifyWindow(child.InitialHwnd, child.Pid + 1, out reason);
            string wrongReason = reason;
            bool zero = VerifyWindow(IntPtr.Zero, child.Pid, out reason);
            string zeroReason = reason;
            rows.Add("case\tresult\treason");
            rows.Add("valid_handle\t" + Bool(valid) + "\t" + validReason);
            rows.Add("wrong_expected_pid\t" + Bool(wrongPid) + "\t" + wrongReason);
            rows.Add("zero_handle\t" + Bool(zero) + "\t" + zeroReason);
            ok = valid && !wrongPid && !zero;
            child.Send("quit");
            child.WaitForExit(3000);
        }
        catch (Exception error)
        {
            rows.Add("error\t" + error.GetType().Name);
            ok = false;
        }
        finally
        {
            if (child != null) child.Dispose();
        }
        WriteLines(outputPath, string.Join("\n", rows.ToArray()) + "\n");
        Console.WriteLine("GUARD_OK checks=3 accepted=" + (ok ? "1" : "0") + " rejected=" + (ok ? "2" : "0"));
        return ok ? 0 : 1;
    }

    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length == 5 && args[0] == "guard-check")
        {
            return GuardCheck(args[1], args[2], args[3], args[4]);
        }
        if (args.Length != 6)
        {
            Console.Error.WriteLine("usage: ImPassiveObserver.exe callbacks|callbacks-close|snapshots <targetExe> <plan> <truth> <platform> <outputPrefix>");
            return 64;
        }
        string mode = args[0];
        try
        {
            if (mode == "callbacks") return ObserveCallbacks(false, args[1], args[2], args[3], args[4], args[5]);
            if (mode == "callbacks-close") return ObserveCallbacks(true, args[1], args[2], args[3], args[4], args[5]);
            if (mode == "snapshots") return ObserveSnapshots(args[1], args[2], args[3], args[4], args[5]);
        }
        catch (Exception error)
        {
            Console.Error.WriteLine("OBSERVER_FAILED reason=" + error.GetType().Name);
            return 1;
        }
        Console.Error.WriteLine("unknown mode");
        return 64;
    }
}
