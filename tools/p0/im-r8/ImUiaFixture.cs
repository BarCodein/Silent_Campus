// Round-eight D synthetic, process-local UI Automation experiment.
//
// The observer starts its own child process, receives only that child's window
// handle and PID, verifies both, and queries or subscribes only below that
// handle. It never enumerates the desktop, opens QQ/WeChat, reads real
// notifications, touches the clipboard, sends input, uses a network, or writes
// any client data. The child shows only synthetic text.
//
// The synthetic client explicitly raises accessibility events after its own
// in-memory mutations (WinForms AccessibleObject helpers plus WinEvent
// notifications). This is provider behaviour of the fixture, not a claim that
// real QQ/WeChat clients raise UI Automation events. Only callback counts and
// booleans are recorded; callback payload values are never logged.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Automation;
using System.Windows.Forms;

internal static class ImUiaFixture
{
    private const string DirectKind = "DIRECT";
    private const string GroupKind = "GROUP";
    private const string SenderText = "合成发送者";
    private const string TimeText = "合成时间 10:00";
    private const string ShellText = "QuietCampus 合成接收窗口（仅本地合成内容）";
    private const string BodyAutomationId = "synthetic-body";
    private const string BodyNamePrefix = "synthetic-body-";
    private const int ObjIdClient = -4;
    private const int EventObjectCreate = 0x8000;
    private const int EventObjectDestroy = 0x8001;
    private const int EventObjectShow = 0x8002;
    private const int EventObjectHide = 0x8003;
    private const int EventObjectNameChange = 0x800C;
    private const int EventObjectValueChange = 0x800E;

    [DllImport("user32.dll")]
    private static extern void NotifyWinEvent(int eventId, IntPtr hwnd, int idObject, int idChild);

    private static void NotifyAccessibility(int eventId, IntPtr handle)
    {
        if (handle == IntPtr.Zero) return;
        NotifyWinEvent(eventId, handle, ObjIdClient, 0);
    }

    private static void RaiseSyntheticStructure(AccessibleObject accessible, int changeType)
    {
        try
        {
            MethodInfo method = typeof(AccessibleObject).GetMethod(
                "RaiseStructureChangedEvent",
                BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
            if (method == null) return;
            Type enumType = method.GetParameters()[0].ParameterType;
            method.Invoke(accessible, new object[] { Enum.ToObject(enumType, changeType), null });
        }
        catch (Exception)
        {
            // Observed callbacks remain authoritative; a missing helper leaves
            // only passive-query evidence and is not counted as a callback.
        }
    }

    private static void RaiseSyntheticProperty(
        AccessibleObject accessible, int propertyId, object oldValue, object newValue)
    {
        try
        {
            MethodInfo method = typeof(AccessibleObject).GetMethod(
                "RaiseAutomationPropertyChangedEvent",
                BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
            if (method == null) return;
            method.Invoke(accessible, new object[] { propertyId, oldValue, newValue });
        }
        catch (Exception)
        {
            // See RaiseSyntheticStructure.
        }
    }

    private static readonly object OutputLock = new object();

    private static void Write(string text)
    {
        lock (OutputLock)
        {
            Console.WriteLine(text);
            Console.Out.Flush();
        }
    }

    private static string BoolText(bool value)
    {
        return value ? "true" : "false";
    }

    private static string BodyText(string id, string variant)
    {
        return "合成消息 " + id + "：" + variant;
    }

    private sealed class RowVisual
    {
        public Panel Panel;
        public Label IdLabel;
        public Label SenderLabel;
        public Label TimeLabel;
        public TextBox Body;
        public string Id;
    }

    private sealed class CardForm : Form
    {
        private readonly string kind;
        private readonly Panel preview;
        private readonly Panel rowsPanel;
        private readonly Label kindLabel;
        private readonly Label shellLabel;
        private readonly List<RowVisual> rows = new List<RowVisual>();
        private Label warmupLabel;
        private const int RowHeight = 96;

        public CardForm(string kind, string nonce)
        {
            this.kind = kind;
            Text = "QuietCampus synthetic UIA " + nonce;
            ShowInTaskbar = false;
            StartPosition = FormStartPosition.Manual;
            Location = new Point(40, 40);
            FormBorderStyle = FormBorderStyle.FixedToolWindow;
            ClientSize = new Size(540, 360);
            MaximizeBox = false;
            MinimizeBox = false;
            ControlBox = false;

            shellLabel = new Label
            {
                Name = "synthetic-shell",
                Text = ShellText,
                AutoSize = true,
                Location = new Point(12, 10)
            };
            preview = new Panel
            {
                Name = "synthetic-preview",
                AccessibleName = "synthetic-preview",
                Location = new Point(12, 40),
                Size = new Size(516, 300),
                BorderStyle = BorderStyle.FixedSingle,
                TabStop = false
            };
            kindLabel = new Label
            {
                Name = "synthetic-kind",
                Text = kind,
                AutoSize = true,
                Location = new Point(10, 8)
            };
            rowsPanel = new Panel
            {
                Name = "synthetic-rows",
                AccessibleName = "synthetic-rows",
                Location = new Point(10, 36),
                Size = new Size(494, 254),
                TabStop = false
            };
            preview.Controls.Add(kindLabel);
            preview.Controls.Add(rowsPanel);
            Controls.Add(shellLabel);
            Controls.Add(preview);

            AddRow(CreateRow("e1", BodyText("e1", "初始快照")));
        }

        protected override bool ShowWithoutActivation
        {
            get { return true; }
        }

        protected override CreateParams CreateParams
        {
            get
            {
                CreateParams parameters = base.CreateParams;
                parameters.ExStyle |= 0x08000000; // WS_EX_NOACTIVATE
                parameters.ExStyle |= 0x00000080; // WS_EX_TOOLWINDOW
                return parameters;
            }
        }

        private RowVisual CreateRow(string id, string text)
        {
            var panel = new Panel
            {
                Name = "synthetic-row-" + id,
                AccessibleName = "synthetic-row-" + id,
                Size = new Size(480, 88),
                TabStop = false
            };
            var idLabel = new Label
            {
                Name = "synthetic-message-id",
                Text = id,
                AutoSize = true,
                Location = new Point(4, 4)
            };
            var sender = new Label
            {
                Name = "synthetic-sender",
                Text = SenderText,
                AutoSize = true,
                Location = new Point(60, 4)
            };
            var time = new Label
            {
                Name = "synthetic-time",
                Text = TimeText,
                AutoSize = true,
                Location = new Point(180, 4)
            };
            var body = new TextBox
            {
                Name = BodyAutomationId,
                AccessibleName = BodyNamePrefix + id,
                Text = text,
                ReadOnly = true,
                Multiline = true,
                TabStop = false,
                ShortcutsEnabled = false,
                Location = new Point(4, 28),
                Size = new Size(470, 50),
                BorderStyle = BorderStyle.FixedSingle
            };
            panel.Controls.Add(idLabel);
            panel.Controls.Add(sender);
            panel.Controls.Add(time);
            panel.Controls.Add(body);
            return new RowVisual
            {
                Panel = panel,
                IdLabel = idLabel,
                SenderLabel = sender,
                TimeLabel = time,
                Body = body,
                Id = id
            };
        }

        private void LayoutRows()
        {
            for (int index = 0; index < rows.Count; index++)
            {
                rows[index].Panel.Location = new Point(0, index * RowHeight);
            }
            rowsPanel.PerformLayout();
        }

        private void AddRow(RowVisual row)
        {
            row.Panel.Location = new Point(0, rows.Count * RowHeight);
            rowsPanel.Controls.Add(row.Panel);
            rows.Add(row);
            LayoutRows();
            IntPtr handle = row.Panel.Handle;
            NotifyAccessibility(EventObjectCreate, handle);
            NotifyAccessibility(EventObjectShow, handle);
            RaiseSyntheticStructure(rowsPanel.AccessibilityObject, 0);
        }

        private RowVisual FindRow(string id)
        {
            foreach (RowVisual row in rows)
            {
                if (row.Id == id) return row;
            }
            throw new InvalidOperationException("unknown synthetic message");
        }

        public void Arrive(string id)
        {
            AddRow(CreateRow(id, BodyText(id, "到达")));
        }

        public void UpdateBody(string id, string variant)
        {
            RowVisual row = FindRow(id);
            string oldText = row.Body.Text;
            row.Body.AccessibleName = BodyNamePrefix + id;
            row.Body.Text = BodyText(id, variant);
            row.Body.Refresh();
            NotifyAccessibility(EventObjectValueChange, row.Body.Handle);
            NotifyAccessibility(EventObjectNameChange, row.Body.Handle);
            RaiseSyntheticProperty(
                row.Body.AccessibilityObject, 30045, oldText, row.Body.Text);
        }

        public void Reuse(string oldId, string newId)
        {
            RowVisual row = FindRow(oldId);
            string oldText = row.Body.Text;
            row.Id = newId;
            row.IdLabel.Text = newId;
            row.IdLabel.Refresh();
            row.Panel.Name = "synthetic-row-" + newId;
            row.Panel.AccessibleName = "synthetic-row-" + newId;
            row.Body.AccessibleName = BodyNamePrefix + newId;
            row.Body.Text = BodyText(newId, "旧节点复用");
            row.Body.Refresh();
            NotifyAccessibility(EventObjectNameChange, row.IdLabel.Handle);
            NotifyAccessibility(EventObjectNameChange, row.Body.Handle);
            NotifyAccessibility(EventObjectValueChange, row.Body.Handle);
            RaiseSyntheticProperty(
                row.Body.AccessibilityObject, 30045, oldText, row.Body.Text);
            RaiseSyntheticProperty(
                row.IdLabel.AccessibilityObject, 30005, oldId, newId);
        }

        public void Remove(string id)
        {
            RowVisual row = FindRow(id);
            IntPtr handle = row.Panel.Handle;
            rowsPanel.Controls.Remove(row.Panel);
            row.Panel.Dispose();
            rows.Remove(row);
            LayoutRows();
            NotifyAccessibility(EventObjectDestroy, handle);
            RaiseSyntheticStructure(AccessibilityObject, 1);
        }

        public void SetPreviewVisible(bool visible)
        {
            preview.Visible = visible;
            if (visible) preview.Refresh();
            NotifyAccessibility(visible ? EventObjectShow : EventObjectHide, preview.Handle);
        }

        public void PingEvents()
        {
            // Synthetic event-channel readiness probe. No content is carried or
            // logged; the observer only uses it to confirm its subscription is
            // receiving events before measured phases begin.
            if (warmupLabel == null)
            {
                warmupLabel = new Label
                {
                    Name = "synthetic-channel-probe",
                    Text = "",
                    AutoSize = true,
                    Location = new Point(0, 0),
                    TabStop = false
                };
                Controls.Add(warmupLabel);
            }
            else
            {
                Controls.Remove(warmupLabel);
                Controls.Add(warmupLabel);
            }
            RaiseSyntheticStructure(rowsPanel.AccessibilityObject, 0);
            RaiseSyntheticStructure(AccessibilityObject, 0);
        }
    }

    private static void CommandLoop(CardForm form)
    {
        try
        {
            string line;
            while ((line = Console.In.ReadLine()) != null)
            {
                line = line.Trim();
                string[] parts = line.Split(new char[] { ' ' }, StringSplitOptions.RemoveEmptyEntries);
                if (parts.Length == 0)
                {
                    Write("ERR empty");
                    continue;
                }
                string command = parts[0];
                if (command == "quit")
                {
                    Write("OK quit");
                    form.Invoke((Action)(delegate { form.Close(); }));
                    return;
                }
                try
                {
                    if (command == "arrive" && parts.Length == 2)
                    {
                        string id = parts[1];
                        form.Invoke((Action)(delegate { form.Arrive(id); }));
                    }
                    else if (command == "update" && parts.Length == 2)
                    {
                        string id = parts[1];
                        form.Invoke((Action)(delegate { form.UpdateBody(id, "更新"); }));
                    }
                    else if (command == "final" && parts.Length == 2)
                    {
                        string id = parts[1];
                        form.Invoke((Action)(delegate { form.UpdateBody(id, "隐藏后最终版"); }));
                    }
                    else if (command == "reuse" && parts.Length == 3)
                    {
                        string oldId = parts[1];
                        string newId = parts[2];
                        form.Invoke((Action)(delegate { form.Reuse(oldId, newId); }));
                    }
                    else if (command == "remove" && parts.Length == 2)
                    {
                        string id = parts[1];
                        form.Invoke((Action)(delegate { form.Remove(id); }));
                    }
                    else if (command == "hide" && parts.Length == 1)
                    {
                        form.Invoke((Action)(delegate { form.SetPreviewVisible(false); }));
                    }
                    else if (command == "show" && parts.Length == 1)
                    {
                        form.Invoke((Action)(delegate { form.SetPreviewVisible(true); }));
                    }
                    else if (command == "ping" && parts.Length == 1)
                    {
                        form.Invoke((Action)(delegate { form.PingEvents(); }));
                    }
                    else
                    {
                        Write("ERR unknown");
                        continue;
                    }
                }
                catch (Exception error)
                {
                    Write("ERR " + error.GetType().Name);
                    continue;
                }
                Write("OK " + command);
            }
        }
        catch (Exception error)
        {
            Write("ERR " + error.GetType().Name);
        }
    }

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);

    [DllImport("user32.dll")]
    private static extern bool IsWindow(IntPtr hwnd);

    [DllImport("user32.dll")]
    private static extern IntPtr GetForegroundWindow();

    private sealed class Child
    {
        public Process Process;
        public IntPtr Window;
        public int Pid;

        public void Command(string text)
        {
            Process.StandardInput.WriteLine(text);
            Process.StandardInput.Flush();
            string reply = ReadLineWithTimeout(Process.StandardOutput, 5000);
            string expected = "OK " + text.Split(' ')[0];
            if (reply == null || reply != expected)
            {
                throw new InvalidOperationException("unexpected synthetic target reply: " + reply);
            }
        }

        public void Dispose()
        {
            if (Process == null) return;
            try
            {
                if (!Process.HasExited)
                {
                    try { Command("quit"); } catch { }
                    if (!Process.WaitForExit(2000))
                    {
                        Process.Kill();
                        Process.WaitForExit(2000);
                    }
                }
            }
            finally
            {
                Process.Dispose();
            }
        }
    }

    private static string ReadLineWithTimeout(StreamReader reader, int milliseconds)
    {
        Task<string> read = Task.Run(new Func<string>(reader.ReadLine));
        if (!read.Wait(milliseconds)) return null;
        return read.Result;
    }

    private static Child StartTarget(string kind, string nonce)
    {
        var info = new ProcessStartInfo
        {
            FileName = Application.ExecutablePath,
            Arguments = "target " + kind + " " + nonce,
            UseShellExecute = false,
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            CreateNoWindow = true
        };
        var process = Process.Start(info);
        string ready = ReadLineWithTimeout(process.StandardOutput, 10000);
        if (ready == null)
        {
            try { process.Kill(); } catch { }
            process.Dispose();
            throw new TimeoutException("synthetic target did not report READY");
        }
        string[] parts = ready.Split(' ');
        if (parts.Length != 3 || parts[0] != "READY" || !parts[1].StartsWith("hwnd=")
                || !parts[2].StartsWith("pid="))
        {
            try { process.Kill(); } catch { }
            process.Dispose();
            throw new InvalidOperationException("malformed synthetic READY line");
        }
        return new Child
        {
            Process = process,
            Window = new IntPtr(long.Parse(parts[1].Substring(5), CultureInfo.InvariantCulture)),
            Pid = int.Parse(parts[2].Substring(4), CultureInfo.InvariantCulture)
        };
    }

    private sealed class BodyInfo
    {
        public string Id = "";
        public string Text = "";
        public string Runtime = "";
        public bool Offscreen;
        public bool NameIsBody;
        public string Pattern = "none";
        public AutomationElement Element;
    }

    private sealed class Snapshot
    {
        public bool RootAccessible;
        public bool KindPresent;
        public string Kind = "";
        public bool SenderPresent;
        public bool TimePresent;
        public bool ShellPresent;
        public readonly List<string> IdLabels = new List<string>();
        public readonly List<BodyInfo> Bodies = new List<BodyInfo>();

        public BodyInfo Body(string id)
        {
            foreach (BodyInfo body in Bodies)
            {
                if (body.Id == id) return body;
            }
            return null;
        }

        public bool HasIdLabel(string id)
        {
            return IdLabels.Contains(id);
        }
    }

    private static void ReadBodyText(AutomationElement element, BodyInfo info)
    {
        object pattern;
        if (element.TryGetCurrentPattern(ValuePattern.Pattern, out pattern))
        {
            info.Text = ((ValuePattern)pattern).Current.Value;
            info.Pattern = "ValuePattern";
        }
        else if (element.TryGetCurrentPattern(TextPattern.Pattern, out pattern))
        {
            info.Text = ((TextPattern)pattern).DocumentRange.GetText(-1).TrimEnd('\r', '\n');
            info.Pattern = "TextPattern";
        }
        else
        {
            info.Text = element.Current.Name ?? "";
            info.Pattern = "Name";
        }
    }

    private static Snapshot ReadOwnWindow(Child child)
    {
        uint ownerPid;
        if (child.Window == IntPtr.Zero || GetWindowThreadProcessId(child.Window, out ownerPid) == 0
                || ownerPid != (uint)child.Pid)
        {
            throw new InvalidOperationException("target handle does not belong to the started child");
        }
        AutomationElement root = AutomationElement.FromHandle(child.Window);
        if (root == null || root.Current.ProcessId != child.Pid)
        {
            throw new InvalidOperationException("UIA provider did not confirm the target process");
        }
        var snapshot = new Snapshot();
        snapshot.RootAccessible = true;
        AutomationElementCollection all = root.FindAll(TreeScope.Descendants, Condition.TrueCondition);
        foreach (AutomationElement element in all)
        {
            string name = "";
            string automationId = "";
            ControlType controlType = null;
            try
            {
                name = element.Current.Name ?? "";
                automationId = element.Current.AutomationId ?? "";
                controlType = element.Current.ControlType;
            }
            catch (Exception)
            {
                continue;
            }
            if (automationId == "synthetic-kind" || name == DirectKind || name == GroupKind)
            {
                if (name == DirectKind || name == GroupKind)
                {
                    snapshot.KindPresent = true;
                    snapshot.Kind = name;
                }
            }
            if (name == SenderText || automationId.StartsWith("synthetic-sender"))
            {
                snapshot.SenderPresent = true;
            }
            if (name == TimeText || automationId.StartsWith("synthetic-time"))
            {
                snapshot.TimePresent = true;
            }
            if (name == ShellText)
            {
                snapshot.ShellPresent = true;
            }
            if (name.Length >= 2 && name[0] == 'e' && IsDigits(name.Substring(1)))
            {
                snapshot.IdLabels.Add(name);
            }
            bool looksBody = automationId == BodyAutomationId
                    || automationId.StartsWith(BodyNamePrefix)
                    || controlType == ControlType.Edit;
            if (!looksBody) continue;
            var body = new BodyInfo();
            body.Element = element;
            if (automationId.StartsWith(BodyNamePrefix))
            {
                body.Id = automationId.Substring(BodyNamePrefix.Length);
            }
            else if (name.StartsWith(BodyNamePrefix))
            {
                body.Id = name.Substring(BodyNamePrefix.Length);
            }
            try
            {
                ReadBodyText(element, body);
                int[] runtimeId = element.GetRuntimeId();
                if (runtimeId != null && runtimeId.Length > 0)
                {
                    string[] pieces = new string[runtimeId.Length];
                    for (int index = 0; index < runtimeId.Length; index++)
                    {
                        pieces[index] = runtimeId[index].ToString(CultureInfo.InvariantCulture);
                    }
                    body.Runtime = string.Join(".", pieces);
                }
                body.Offscreen = element.Current.IsOffscreen;
                body.NameIsBody = element.Current.Name == body.Text;
            }
            catch (Exception)
            {
                continue;
            }
            snapshot.Bodies.Add(body);
        }
        return snapshot;
    }

    private static bool IsDigits(string text)
    {
        if (string.IsNullOrEmpty(text)) return false;
        for (int index = 0; index < text.Length; index++)
        {
            char c = text[index];
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private sealed class EventCounters
    {
        public int Structure;
        public int PropertyName;
        public int PropertyValue;
        public int PropertyOther;

        public int PropertyTotal
        {
            get { return PropertyName + PropertyValue + PropertyOther; }
        }

        public void Reset()
        {
            Interlocked.Exchange(ref Structure, 0);
            Interlocked.Exchange(ref PropertyName, 0);
            Interlocked.Exchange(ref PropertyValue, 0);
            Interlocked.Exchange(ref PropertyOther, 0);
        }
    }

    private sealed class Totals
    {
        public int Checks;
        public int FocusChecks;
        public int StructureCallbacks;
        public int PropertyCallbacks;
        public int ArrivalCallbacks;
        public int UpdateCallbacks;
        public int RemoveCallbacks;
        public int ReopenCallbacks;
    }

    private sealed class FocusTracker
    {
        public readonly IntPtr Initial;
        public bool Stable = true;
        public bool ChildForeground;
        public int Checks;
        public int ForegroundChanges;
        private IntPtr previous;

        public FocusTracker(IntPtr initial)
        {
            Initial = initial;
            previous = initial;
        }

        public void Check(StreamWriter log, string kind, string phase, IntPtr childWindow)
        {
            IntPtr current = GetForegroundWindow();
            bool stable = current == Initial;
            bool stableSincePrevious = current == previous;
            bool childIsForeground = current == childWindow;
            Checks++;
            if (!stable) Stable = false;
            if (!stableSincePrevious) ForegroundChanges++;
            if (childIsForeground) ChildForeground = true;
            log.WriteLine(kind + "\t" + phase + "\tforegroundUnchanged\t" + BoolText(stable));
            log.WriteLine(kind + "\t" + phase + "\tforegroundStableSincePrevious\t" + BoolText(stableSincePrevious));
            log.WriteLine(kind + "\t" + phase + "\tchildForeground\t" + BoolText(childIsForeground));
            previous = current;
        }
    }

    private static void Require(ref int checks, bool condition, string label)
    {
        if (!condition) throw new InvalidOperationException("check failed: " + label);
        checks++;
    }

    private static void Metric(StreamWriter log, string kind, string phase, string metric, string value)
    {
        log.WriteLine(kind + "\t" + phase + "\t" + metric + "\t" + value);
    }

    private static void Metric(StreamWriter log, string kind, string phase, string metric, int value)
    {
        Metric(log, kind, phase, metric, value.ToString(CultureInfo.InvariantCulture));
    }

    private static void Pump(int milliseconds)
    {
        Stopwatch watch = Stopwatch.StartNew();
        while (watch.ElapsedMilliseconds < milliseconds)
        {
            Application.DoEvents();
            Thread.Sleep(10);
        }
    }

    private static int StructureCount(EventCounters counters)
    {
        return Interlocked.CompareExchange(ref counters.Structure, 0, 0);
    }

    private static int PropertyCount(EventCounters counters)
    {
        return Volatile.Read(ref counters.PropertyName)
                + Volatile.Read(ref counters.PropertyValue)
                + Volatile.Read(ref counters.PropertyOther);
    }

    private static bool WaitForCallbacks(
        EventCounters counters, int beforeStructure, int beforeProperty, int timeoutMs)
    {
        Stopwatch watch = Stopwatch.StartNew();
        while (watch.ElapsedMilliseconds < timeoutMs)
        {
            Application.DoEvents();
            if (StructureCount(counters) > beforeStructure
                    || PropertyCount(counters) > beforeProperty)
            {
                return true;
            }
            Thread.Sleep(10);
        }
        Application.DoEvents();
        return StructureCount(counters) > beforeStructure
                || PropertyCount(counters) > beforeProperty;
    }

    private static bool WindowUnavailable(IntPtr handle)
    {
        if (IsWindow(handle)) return false;
        try
        {
            AutomationElement stale = AutomationElement.FromHandle(handle);
            return stale == null;
        }
        catch (ElementNotAvailableException) { return true; }
        catch (InvalidOperationException) { return true; }
        catch (COMException) { return true; }
    }

    private static bool StaleElementUnavailable(AutomationElement element)
    {
        if (element == null) return false;
        try
        {
            string ignored = element.Current.Name;
            return ignored == null;
        }
        catch (ElementNotAvailableException) { return true; }
        catch (InvalidOperationException) { return true; }
        catch (COMException) { return true; }
    }

    private static bool SameRuntime(string left, string right)
    {
        return !string.IsNullOrEmpty(left) && left == right;
    }

    private static void ObserveKind(string kind, StreamWriter log, Totals totals)
    {
        int checks = 0;
        string nonce = Guid.NewGuid().ToString("N");
        var focus = new FocusTracker(GetForegroundWindow());
        Child first = null;
        Child second = null;
        EventCounters counters = new EventCounters();
        StructureChangedEventHandler structureHandler = null;
        AutomationPropertyChangedEventHandler propertyHandler = null;
        AutomationElement subscribedRoot = null;
        try
        {
            first = StartTarget(kind, nonce);
            Require(ref checks, IsWindow(first.Window), "target window exists");
            Snapshot baseline = ReadOwnWindow(first);
            Require(ref checks, baseline.RootAccessible, "baseline root accessible");
            Require(ref checks, baseline.KindPresent && baseline.Kind == kind, "baseline kind");
            Require(ref checks, baseline.SenderPresent && baseline.TimePresent, "baseline sender and time");
            Require(ref checks, baseline.Bodies.Count == 1, "baseline one body");
            Require(ref checks, baseline.HasIdLabel("e1") && baseline.Body("e1") != null, "baseline e1");
            BodyInfo initialBody = baseline.Body("e1");
            Require(ref checks, initialBody != null && initialBody.Id == "e1", "baseline body id extracted");
            Require(ref checks, initialBody.Text == BodyText("e1", "初始快照"), "baseline body text");
            Require(ref checks, !initialBody.NameIsBody, "body name is not body text");
            Metric(log, kind, "baseline", "rootAccessible", "true");
            Metric(log, kind, "baseline", "kindMatches", BoolText(baseline.Kind == kind));
            Metric(log, kind, "baseline", "sender", BoolText(baseline.SenderPresent));
            Metric(log, kind, "baseline", "time", BoolText(baseline.TimePresent));
            Metric(log, kind, "baseline", "idLabelCount", baseline.IdLabels.Count);
            Metric(log, kind, "baseline", "bodyCount", baseline.Bodies.Count);
            Metric(log, kind, "baseline", "bodyIdExtracted", BoolText(initialBody.Id.Length > 0));
            Metric(log, kind, "baseline", "bodyTextMatches", BoolText(initialBody.Text == BodyText("e1", "初始快照")));
            Metric(log, kind, "baseline", "bodyPattern", initialBody.Pattern);
            Metric(log, kind, "baseline", "runtimeIdPresent", BoolText(initialBody.Runtime.Length > 0));
            Metric(log, kind, "baseline", "offscreen", BoolText(initialBody.Offscreen));
            Metric(log, kind, "baseline", "nameIsBody", BoolText(initialBody.NameIsBody));
            focus.Check(log, kind, "baseline", first.Window);

            subscribedRoot = AutomationElement.FromHandle(first.Window);
            if (subscribedRoot == null || subscribedRoot.Current.ProcessId != first.Pid)
            {
                throw new InvalidOperationException("subscription root verification failed");
            }
            structureHandler = new StructureChangedEventHandler(
                delegate(object sender, StructureChangedEventArgs args)
                {
                    Interlocked.Increment(ref counters.Structure);
                });
            propertyHandler = new AutomationPropertyChangedEventHandler(
                delegate(object sender, AutomationPropertyChangedEventArgs args)
                {
                    if (args.Property == AutomationElement.NameProperty)
                        Interlocked.Increment(ref counters.PropertyName);
                    else if (args.Property == ValuePattern.ValueProperty)
                        Interlocked.Increment(ref counters.PropertyValue);
                    else
                        Interlocked.Increment(ref counters.PropertyOther);
                });
            Automation.AddStructureChangedEventHandler(
                subscribedRoot, TreeScope.Descendants, structureHandler);
            Automation.AddAutomationPropertyChangedEventHandler(
                subscribedRoot, TreeScope.Descendants, propertyHandler,
                AutomationElement.NameProperty, ValuePattern.ValueProperty, AutomationElement.IsOffscreenProperty);
            Pump(1000);
            Metric(log, kind, "subscribe", "subscribed", "true");
            int pingStructure = StructureCount(counters);
            int pingProperty = PropertyCount(counters);
            bool channelReady = false;
            for (int attempt = 0; attempt < 20 && !channelReady; attempt++)
            {
                first.Command("ping");
                channelReady = WaitForCallbacks(counters, pingStructure, pingProperty, 1200);
            }
            if (channelReady) Pump(400);
            Require(ref checks, channelReady, "synthetic event channel ready");
            counters.Reset();
            Pump(150);
            if (StructureCount(counters) + PropertyCount(counters) > 0) counters.Reset();
            Metric(log, kind, "subscribe", "channelReady", BoolText(channelReady));

            int beforeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0);
            int beforeProperty = PropertyCount(counters);
            first.Command("arrive e2");
            bool arrivalCallbackSeen = WaitForCallbacks(
                counters, beforeStructure, beforeProperty, 5000);
            Pump(120);
            int arriveStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0) - beforeStructure;
            int arriveProperty = PropertyCount(counters) - beforeProperty;
            Metric(log, kind, "arrive", "structureCallbacks", arriveStructure);
            Metric(log, kind, "arrive", "propertyCallbacks", arriveProperty);
            Snapshot arrived = ReadOwnWindow(first);
            Require(ref checks, arrived.Bodies.Count == 2, "arrival two bodies");
            Require(ref checks, arrived.HasIdLabel("e1") && arrived.HasIdLabel("e2"), "arrival id labels");
            BodyInfo e2 = arrived.Body("e2");
            Require(ref checks, e2 != null && e2.Text == BodyText("e2", "到达"), "arrival e2 text");
            Require(ref checks, arrived.Body("e1") != null
                    && arrived.Body("e1").Text == BodyText("e1", "初始快照"), "arrival keeps e1");
            Require(ref checks, arrivalCallbackSeen && arriveStructure + arriveProperty > 0,
                    "arrival event callback observed");
            Metric(log, kind, "arrive", "bodyCount", arrived.Bodies.Count);
            Metric(log, kind, "arrive", "hasE1", BoolText(arrived.Body("e1") != null));
            Metric(log, kind, "arrive", "hasE2", BoolText(e2 != null));
            Metric(log, kind, "arrive", "bodyTextMatches", BoolText(e2 != null && e2.Text == BodyText("e2", "到达")));
            Metric(log, kind, "arrive", "callbackObserved", "true");
            String e2Runtime = e2 == null ? "" : e2.Runtime;
            focus.Check(log, kind, "arrive", first.Window);
            totals.ArrivalCallbacks += arriveStructure + arriveProperty;

            beforeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0);
            beforeProperty = PropertyCount(counters);
            first.Command("update e2");
            Pump(500);
            int updateStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0) - beforeStructure;
            int updateProperty = PropertyCount(counters) - beforeProperty;
            Metric(log, kind, "update", "structureCallbacks", updateStructure);
            Metric(log, kind, "update", "propertyCallbacks", updateProperty);
            Snapshot updated = ReadOwnWindow(first);
            BodyInfo e2Updated = updated.Body("e2");
            Require(ref checks, e2Updated != null && e2Updated.Text == BodyText("e2", "更新"), "same node update");
            Require(ref checks, SameRuntime(e2Runtime, e2Updated == null ? "" : e2Updated.Runtime),
                    "same node runtime id stable");
            Metric(log, kind, "update", "bodyTextMatches", BoolText(e2Updated != null
                    && e2Updated.Text == BodyText("e2", "更新")));
            Metric(log, kind, "update", "runtimeIdStable", BoolText(e2Updated != null
                    && SameRuntime(e2Runtime, e2Updated.Runtime)));
            Metric(log, kind, "update", "callbackObserved", BoolText(updateStructure + updateProperty > 0));
            focus.Check(log, kind, "update", first.Window);
            totals.UpdateCallbacks += updateStructure + updateProperty;

            beforeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0);
            beforeProperty = PropertyCount(counters);
            first.Command("reuse e2 e3");
            Pump(500);
            int reuseStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0) - beforeStructure;
            int reuseProperty = PropertyCount(counters) - beforeProperty;
            Metric(log, kind, "reuse", "structureCallbacks", reuseStructure);
            Metric(log, kind, "reuse", "propertyCallbacks", reuseProperty);
            Snapshot reused = ReadOwnWindow(first);
            BodyInfo e3 = reused.Body("e3");
            Require(ref checks, e3 != null && reused.Body("e2") == null, "reused node changes id");
            Require(ref checks, e3.Text == BodyText("e3", "旧节点复用"), "reused node text");
            Require(ref checks, reused.HasIdLabel("e3") && !reused.HasIdLabel("e2"), "reused id label");
            Require(ref checks, SameRuntime(e2Runtime, e3.Runtime), "reused node keeps runtime id");
            Metric(log, kind, "reuse", "hasE3", "true");
            Metric(log, kind, "reuse", "oldIdAbsent", "true");
            Metric(log, kind, "reuse", "runtimeIdStable", "true");
            focus.Check(log, kind, "reuse", first.Window);
            AutomationElement removedElement = e3.Element;

            beforeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0);
            beforeProperty = PropertyCount(counters);
            first.Command("remove e3");
            bool removeCallbackSeen = WaitForCallbacks(counters, beforeStructure, beforeProperty, 5000);
            Pump(120);
            int removeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0) - beforeStructure;
            int removeProperty = PropertyCount(counters) - beforeProperty;
            Metric(log, kind, "remove", "structureCallbacks", removeStructure);
            Metric(log, kind, "remove", "propertyCallbacks", removeProperty);
            Snapshot removed = ReadOwnWindow(first);
            Require(ref checks, removed.Body("e3") == null && removed.Body("e1") != null, "control disappears");
            Require(ref checks, !removed.HasIdLabel("e3"), "removed id label absent");
            bool staleUnavailable = StaleElementUnavailable(removedElement);
            Require(ref checks, removeCallbackSeen && removeStructure + removeProperty > 0,
                    "remove event callback observed");
            Metric(log, kind, "remove", "bodyCount", removed.Bodies.Count);
            Metric(log, kind, "remove", "staleElementUnavailable", BoolText(staleUnavailable));
            Metric(log, kind, "remove", "callbackObserved", "true");
            focus.Check(log, kind, "remove", first.Window);
            totals.RemoveCallbacks += removeStructure + removeProperty;

            beforeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0);
            beforeProperty = PropertyCount(counters);
            first.Command("hide");
            Pump(500);
            int hideStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0) - beforeStructure;
            int hideProperty = PropertyCount(counters) - beforeProperty;
            Metric(log, kind, "hide", "structureCallbacks", hideStructure);
            Metric(log, kind, "hide", "propertyCallbacks", hideProperty);
            Snapshot hidden = ReadOwnWindow(first);
            Require(ref checks, hidden.RootAccessible && hidden.ShellPresent, "hidden shell still accessible");
            Require(ref checks, !hidden.KindPresent && !hidden.SenderPresent && !hidden.TimePresent,
                    "hidden preview fields absent");
            Require(ref checks, hidden.Bodies.Count == 0 && hidden.IdLabels.Count == 0,
                    "hidden preview messages absent");
            Metric(log, kind, "hide", "shellAccessible", "true");
            Metric(log, kind, "hide", "previewVisible", "false");
            Metric(log, kind, "hide", "bodyCount", hidden.Bodies.Count);
            Metric(log, kind, "hide", "idLabelCount", hidden.IdLabels.Count);
            String e1RuntimeBeforeHide = removed.Body("e1").Runtime;

            beforeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0);
            beforeProperty = PropertyCount(counters);
            first.Command("update e1");
            Pump(300);
            Snapshot hiddenUpdate = ReadOwnWindow(first);
            Require(ref checks, hiddenUpdate.Bodies.Count == 0 && hiddenUpdate.IdLabels.Count == 0,
                    "hidden intermediate not observable");
            first.Command("final e1");
            Pump(500);
            int hiddenStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0) - beforeStructure;
            int hiddenProperty = PropertyCount(counters) - beforeProperty;
            Snapshot hiddenFinal = ReadOwnWindow(first);
            Require(ref checks, hiddenFinal.Bodies.Count == 0 && hiddenFinal.IdLabels.Count == 0,
                    "hidden final not observable");
            Metric(log, kind, "hidden-update", "structureCallbacks", hiddenStructure);
            Metric(log, kind, "hidden-update", "propertyCallbacks", hiddenProperty);
            Metric(log, kind, "hidden-update", "intermediateObservable", "false");
            Metric(log, kind, "hidden-update", "finalObservable", "false");
            focus.Check(log, kind, "hidden-update", first.Window);

            beforeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0);
            beforeProperty = PropertyCount(counters);
            first.Command("show");
            Pump(500);
            int showStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0) - beforeStructure;
            int showProperty = PropertyCount(counters) - beforeProperty;
            Metric(log, kind, "show", "structureCallbacks", showStructure);
            Metric(log, kind, "show", "propertyCallbacks", showProperty);
            Snapshot shown = ReadOwnWindow(first);
            Require(ref checks, shown.RootAccessible && shown.ShellPresent, "shown shell accessible");
            Require(ref checks, shown.KindPresent && shown.Kind == kind && shown.SenderPresent
                    && shown.TimePresent, "shown preview fields");
            Require(ref checks, shown.Bodies.Count == 1 && shown.Body("e1") != null, "shown one message");
            BodyInfo e1Shown = shown.Body("e1");
            Require(ref checks, e1Shown.Text == BodyText("e1", "隐藏后最终版"), "shown latest text");
            Require(ref checks, e1Shown.Text != BodyText("e1", "隐藏中更新"), "shown intermediate absent");
            Require(ref checks, SameRuntime(e1RuntimeBeforeHide, e1Shown.Runtime), "runtime id stable after hide");
            Metric(log, kind, "show", "previewVisible", "true");
            Metric(log, kind, "show", "bodyCount", shown.Bodies.Count);
            Metric(log, kind, "show", "latestText", "true");
            Metric(log, kind, "show", "intermediateAbsent", "true");
            Metric(log, kind, "show", "runtimeIdStable", "true");
            focus.Check(log, kind, "show", first.Window);
            String oldRuntime = e1Shown.Runtime;

            int countBeforeRemove = Interlocked.CompareExchange(ref counters.Structure, 0, 0);
            int propertyBeforeRemove = PropertyCount(counters);
            bool removedStructureHandler = false;
            bool removedPropertyHandler = false;
            try
            {
                Automation.RemoveStructureChangedEventHandler(subscribedRoot, structureHandler);
                removedStructureHandler = true;
            }
            catch (Exception) { }
            try
            {
                Automation.RemoveAutomationPropertyChangedEventHandler(subscribedRoot, propertyHandler);
                removedPropertyHandler = true;
            }
            catch (Exception) { }
            Pump(250);
            int postUnsubscribeStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0)
                    - countBeforeRemove;
            int postUnsubscribeProperty = PropertyCount(counters) - propertyBeforeRemove;
            Metric(log, kind, "unsubscribe", "structureHandlerRemoved", BoolText(removedStructureHandler));
            Metric(log, kind, "unsubscribe", "propertyHandlerRemoved", BoolText(removedPropertyHandler));
            Metric(log, kind, "unsubscribe", "postUnsubscribeCallbacks",
                    postUnsubscribeStructure + postUnsubscribeProperty);
            Require(ref checks, removedStructureHandler && removedPropertyHandler, "unsubscribe handlers");
            Require(ref checks, postUnsubscribeStructure + postUnsubscribeProperty == 0,
                    "no callback after unsubscribe");

            IntPtr oldHandle = first.Window;
            int oldPid = first.Pid;
            first.Command("quit");
            if (!first.Process.WaitForExit(3000)) throw new TimeoutException("first synthetic target did not exit");
            Require(ref checks, WindowUnavailable(oldHandle), "old handle unavailable after exit");
            Pump(300);
            int postQuitStructure = Interlocked.CompareExchange(ref counters.Structure, 0, 0)
                    - countBeforeRemove;
            int postQuitProperty = PropertyCount(counters) - propertyBeforeRemove;
            Metric(log, kind, "close", "oldHandleUnavailable", "true");
            Metric(log, kind, "close", "postQuitCallbacks", postQuitStructure + postQuitProperty);
            Require(ref checks, postQuitStructure + postQuitProperty == 0, "no callback after quit");
            first.Dispose();
            first = null;

            second = StartTarget(kind, Guid.NewGuid().ToString("N"));
            Require(ref checks, second.Pid != oldPid, "reopened new pid");
            Require(ref checks, second.Window != oldHandle, "reopened new handle");
            Snapshot reopened = ReadOwnWindow(second);
            Require(ref checks, reopened.RootAccessible && reopened.KindPresent
                    && reopened.Kind == kind, "reopened root and kind");
            Require(ref checks, reopened.SenderPresent && reopened.TimePresent
                    && reopened.Bodies.Count == 1 && reopened.Body("e1") != null,
                    "reopened baseline fields");
            BodyInfo reopenedBody = reopened.Body("e1");
            Require(ref checks, reopenedBody.Text == BodyText("e1", "初始快照"), "reopened baseline text");
            Require(ref checks, !SameRuntime(oldRuntime, reopenedBody.Runtime), "reopened runtime id changed");
            Metric(log, kind, "reopen", "newPid", "true");
            Metric(log, kind, "reopen", "newHandle", "true");
            Metric(log, kind, "reopen", "oldHandleUnavailable", BoolText(WindowUnavailable(oldHandle)));
            Metric(log, kind, "reopen", "bodyCount", reopened.Bodies.Count);
            Metric(log, kind, "reopen", "runtimeIdChanged", "true");
            focus.Check(log, kind, "reopen", second.Window);

            var reopenCounters = new EventCounters();
            StructureChangedEventHandler reopenStructure = null;
            AutomationPropertyChangedEventHandler reopenProperty = null;
            AutomationElement reopenRoot = AutomationElement.FromHandle(second.Window);
            if (reopenRoot == null || reopenRoot.Current.ProcessId != second.Pid)
            {
                throw new InvalidOperationException("reopened subscription root verification failed");
            }
            reopenStructure = new StructureChangedEventHandler(
                delegate(object sender, StructureChangedEventArgs args)
                {
                    Interlocked.Increment(ref reopenCounters.Structure);
                });
            reopenProperty = new AutomationPropertyChangedEventHandler(
                delegate(object sender, AutomationPropertyChangedEventArgs args)
                {
                    if (args.Property == AutomationElement.NameProperty)
                        Interlocked.Increment(ref reopenCounters.PropertyName);
                    else if (args.Property == ValuePattern.ValueProperty)
                        Interlocked.Increment(ref reopenCounters.PropertyValue);
                    else
                        Interlocked.Increment(ref reopenCounters.PropertyOther);
                });
            Automation.AddStructureChangedEventHandler(reopenRoot, TreeScope.Descendants, reopenStructure);
            Automation.AddAutomationPropertyChangedEventHandler(reopenRoot, TreeScope.Descendants,
                reopenProperty, AutomationElement.NameProperty, ValuePattern.ValueProperty,
                AutomationElement.IsOffscreenProperty);
            Pump(1000);
            int reopenPingStructure = StructureCount(reopenCounters);
            int reopenPingProperty = PropertyCount(reopenCounters);
            bool reopenChannelReady = false;
            for (int attempt = 0; attempt < 20 && !reopenChannelReady; attempt++)
            {
                second.Command("ping");
                reopenChannelReady = WaitForCallbacks(
                    reopenCounters, reopenPingStructure, reopenPingProperty, 1200);
            }
            if (reopenChannelReady) Pump(400);
            Require(ref checks, reopenChannelReady, "reopened synthetic event channel ready");
            reopenCounters.Reset();
            Pump(150);
            if (StructureCount(reopenCounters) + PropertyCount(reopenCounters) > 0)
            {
                reopenCounters.Reset();
            }
            Metric(log, kind, "reopen-subscribe", "channelReady", BoolText(reopenChannelReady));
            int reopenBeforeStructure = Interlocked.CompareExchange(ref reopenCounters.Structure, 0, 0);
            int reopenBeforeProperty = PropertyCount(reopenCounters);
            second.Command("arrive e2");
            bool reopenCallbackSeen = WaitForCallbacks(
                reopenCounters, reopenBeforeStructure, reopenBeforeProperty, 5000);
            Pump(120);
            int reopenStructureCount = Interlocked.CompareExchange(ref reopenCounters.Structure, 0, 0);
            int reopenPropertyCount = PropertyCount(reopenCounters);
            Snapshot reopenedArrived = ReadOwnWindow(second);
            Require(ref checks, reopenedArrived.Body("e2") != null
                    && reopenedArrived.Body("e1") != null, "reopened receives new message");
            Require(ref checks, reopenCallbackSeen
                    && reopenStructureCount + reopenPropertyCount > 0,
                    "reopened event callback observed");
            Metric(log, kind, "reopen-arrive", "structureCallbacks", reopenStructureCount);
            Metric(log, kind, "reopen-arrive", "propertyCallbacks", reopenPropertyCount);
            Metric(log, kind, "reopen-arrive", "bodyCount", reopenedArrived.Bodies.Count);
            Metric(log, kind, "reopen-arrive", "callbackObserved", "true");
            focus.Check(log, kind, "reopen-arrive", second.Window);
            totals.ReopenCallbacks += reopenStructureCount + reopenPropertyCount;

            int reopenBeforeRemove = Interlocked.CompareExchange(ref reopenCounters.Structure, 0, 0);
            int reopenPropertyBeforeRemove = PropertyCount(reopenCounters);
            bool reopenRemovedStructure = false;
            bool reopenRemovedProperty = false;
            try
            {
                Automation.RemoveStructureChangedEventHandler(reopenRoot, reopenStructure);
                reopenRemovedStructure = true;
            }
            catch (Exception) { }
            try
            {
                Automation.RemoveAutomationPropertyChangedEventHandler(reopenRoot, reopenProperty);
                reopenRemovedProperty = true;
            }
            catch (Exception) { }
            Pump(250);
            int reopenPost = Interlocked.CompareExchange(ref reopenCounters.Structure, 0, 0)
                    - reopenBeforeRemove + PropertyCount(reopenCounters) - reopenPropertyBeforeRemove;
            Metric(log, kind, "reopen-unsubscribe", "handlersRemoved",
                    BoolText(reopenRemovedStructure && reopenRemovedProperty));
            Metric(log, kind, "reopen-unsubscribe", "postUnsubscribeCallbacks", reopenPost);
            Require(ref checks, reopenRemovedStructure && reopenRemovedProperty, "reopen unsubscribe handlers");
            Require(ref checks, reopenPost == 0, "reopen no callback after unsubscribe");
            second.Command("quit");
            if (!second.Process.WaitForExit(3000)) throw new TimeoutException("second synthetic target did not exit");
            second.Dispose();
            second = null;

            Require(ref checks, !focus.ChildForeground,
                    "synthetic window never foreground");
            Metric(log, kind, "focus", "foregroundUnchangedAtAllChecks", BoolText(focus.Stable));
            Metric(log, kind, "focus", "childNeverForeground", BoolText(!focus.ChildForeground));
            Metric(log, kind, "focus", "foregroundChanges", focus.ForegroundChanges);
            Metric(log, kind, "focus", "focusChecks", focus.Checks);
            Metric(log, kind, "summary", "checks", checks);
            totals.Checks += checks;
            totals.FocusChecks += focus.Checks;
            totals.StructureCallbacks += Interlocked.CompareExchange(ref counters.Structure, 0, 0)
                    + reopenStructureCount;
            totals.PropertyCallbacks += PropertyCount(counters) + reopenPropertyCount;
        }
        finally
        {
            if (first != null) first.Dispose();
            if (second != null) second.Dispose();
        }
    }

    private static int Observe(string outputDirectory)
    {
        if (string.IsNullOrEmpty(outputDirectory)) throw new ArgumentException("output directory required");
        Directory.CreateDirectory(outputDirectory);
        string observationsPath = Path.Combine(outputDirectory, "uia-observations.tsv");
        string summaryPath = Path.Combine(outputDirectory, "uia-summary.txt");
        Totals totals = new Totals();
        using (var log = new StreamWriter(observationsPath, false, new UTF8Encoding(false)))
        {
            log.NewLine = "\n";
            log.WriteLine("kind\tphase\tmetric\tvalue");
            log.WriteLine("FIXTURE\tmode\tsyntheticWindows\ttrue");
            log.WriteLine("FIXTURE\tprovider\taccessibilityEvents\texplicit-synthetic-raise");
            ObserveKind(DirectKind, log, totals);
            ObserveKind(GroupKind, log, totals);
            log.Flush();
        }
        string summary = "UIA_OK kinds=2 checks=" + totals.Checks.ToString(CultureInfo.InvariantCulture)
                + " focusChecks=" + totals.FocusChecks.ToString(CultureInfo.InvariantCulture)
                + " structureCallbacks=" + totals.StructureCallbacks.ToString(CultureInfo.InvariantCulture)
                + " propertyCallbacks=" + totals.PropertyCallbacks.ToString(CultureInfo.InvariantCulture)
                + " arrivalCallbacks=" + totals.ArrivalCallbacks.ToString(CultureInfo.InvariantCulture)
                + " updateCallbacks=" + totals.UpdateCallbacks.ToString(CultureInfo.InvariantCulture)
                + " removeCallbacks=" + totals.RemoveCallbacks.ToString(CultureInfo.InvariantCulture)
                + " reopenCallbacks=" + totals.ReopenCallbacks.ToString(CultureInfo.InvariantCulture);
        File.WriteAllText(summaryPath, summary + "\n", new UTF8Encoding(false));
        Write(summary);
        return 0;
    }

    private static int Target(string kind, string nonce)
    {
        var form = new CardForm(kind, nonce);
        form.Shown += delegate
        {
            Write("READY hwnd=" + form.Handle.ToInt64().ToString(CultureInfo.InvariantCulture)
                    + " pid=" + Process.GetCurrentProcess().Id.ToString(CultureInfo.InvariantCulture));
            var worker = new Thread(delegate() { CommandLoop(form); });
            worker.IsBackground = true;
            worker.Start();
        };
        Application.Run(form);
        return 0;
    }

    private static int ObserveOnSta(string outputDirectory)
    {
        int result = 1;
        var worker = new Thread(delegate()
        {
            var timer = new System.Windows.Forms.Timer();
            timer.Interval = 50;
            timer.Tick += delegate
            {
                timer.Stop();
                try
                {
                    result = Observe(outputDirectory);
                }
                catch (Exception error)
                {
                    Write("uia_fixture_error=" + error.GetType().Name + " detail="
                            + (error.Message ?? "").Replace('\r', ' ').Replace('\n', ' '));
                    result = 1;
                }
                finally
                {
                    timer.Dispose();
                    Application.ExitThread();
                }
            };
            timer.Start();
            Application.Run();
        });
        worker.SetApartmentState(ApartmentState.STA);
        worker.IsBackground = true;
        worker.Start();
        if (!worker.Join(90000))
        {
            Write("uia_fixture_timeout=true");
            return 2;
        }
        return result;
    }

    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length == 3 && args[0] == "target"
                && (args[1] == DirectKind || args[1] == GroupKind))
        {
            return Target(args[1], args[2]);
        }
        if (args.Length == 2 && args[0] == "observe")
        {
            return ObserveOnSta(args[1]);
        }
        Console.Error.WriteLine("usage: ImUiaFixture.exe observe <outputDirectory> | target <DIRECT|GROUP> <nonce>");
        return 64;
    }
}
