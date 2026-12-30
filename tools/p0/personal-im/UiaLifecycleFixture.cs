// Synthetic, process-local UI Automation lifecycle experiment.
// Only a child process created by this program is queried. It never enumerates
// the desktop, opens QQ/WeChat, reads notifications, touches the clipboard,
// uses a network, or writes a chat database.
using System;
using System.Diagnostics;
using System.Drawing;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Automation;
using System.Windows.Forms;

internal static class UiaLifecycleFixture
{
    private const string SenderText = "发送者：合成老师A";
    private const string TimeText = "合成时间：2026-01-02 10:00";
    private const string InitialBody = "合成消息：初始版本（待核对）";
    private const string InterimBody = "SYNTHETIC_INTERIM_SHOULD_NOT_BE_OBSERVED_7391";
    private const string FinalBody = "SYNTHETIC_FINAL_VERSION_7391";
    private const string ReopenedBody = "重新打开后的合成消息（新进程）";

    private static readonly object OutputLock = new object();

    private sealed class CardForm : Form
    {
        private readonly TextBox bodyField;

        public CardForm(string nonce, string initialBody)
        {
            Text = "QuietCampus synthetic UIA " + nonce;
            ShowInTaskbar = false;
            StartPosition = FormStartPosition.Manual;
            Location = new Point(40, 40);
            FormBorderStyle = FormBorderStyle.FixedToolWindow;
            ClientSize = new Size(420, 190);

            var sender = new Label
            {
                Name = "synthetic-sender",
                Text = SenderText,
                AutoSize = true,
                Location = new Point(12, 12)
            };
            var timestamp = new Label
            {
                Name = "synthetic-time",
                Text = TimeText,
                AutoSize = true,
                Location = new Point(12, 38)
            };
            bodyField = new TextBox
            {
                Name = "synthetic-body",
                Text = initialBody,
                ReadOnly = true,
                Multiline = true,
                TabStop = false,
                Location = new Point(12, 68),
                Size = new Size(390, 100)
            };
            Controls.Add(sender);
            Controls.Add(timestamp);
            Controls.Add(bodyField);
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

        public void ReplaceBody(string value)
        {
            bodyField.Text = value;
            bodyField.Refresh();
        }
    }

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
            if (reply == null || reply != "OK " + text.Split(' ')[0])
            {
                throw new InvalidOperationException("unexpected target reply: " + reply);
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

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);

    [DllImport("user32.dll")]
    private static extern bool IsWindow(IntPtr hwnd);

    private static void Write(string text)
    {
        lock (OutputLock)
        {
            Console.WriteLine(text);
            Console.Out.Flush();
        }
    }

    private static string ReadLineWithTimeout(System.IO.StreamReader reader, int milliseconds)
    {
        Task<string> read = Task.Run(new Func<string>(reader.ReadLine));
        if (!read.Wait(milliseconds)) return null;
        return read.Result;
    }

    private static Child StartTarget(string nonce, bool reopened)
    {
        var info = new ProcessStartInfo
        {
            FileName = Application.ExecutablePath,
            Arguments = "target " + nonce + (reopened ? " reopened" : ""),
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
            throw new TimeoutException("target did not report READY");
        }
        string[] parts = ready.Split(' ');
        if (parts.Length != 3 || parts[0] != "READY" || !parts[1].StartsWith("hwnd=")
                || !parts[2].StartsWith("pid="))
        {
            try { process.Kill(); } catch { }
            process.Dispose();
            throw new InvalidOperationException("malformed READY line");
        }
        var child = new Child
        {
            Process = process,
            Window = new IntPtr(long.Parse(parts[1].Substring(5))),
            Pid = int.Parse(parts[2].Substring(4))
        };
        return child;
    }

    private static FieldSnapshot ReadOwnWindow(Child child)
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

        FieldSnapshot snapshot = new FieldSnapshot();
        AutomationElement body = null;
        AutomationElementCollection all = root.FindAll(TreeScope.Descendants, Condition.TrueCondition);
        foreach (AutomationElement element in all)
        {
            string name = "";
            string automationId = "";
            try
            {
                name = element.Current.Name;
                automationId = element.Current.AutomationId;
            }
            catch (Exception)
            {
                continue;
            }
            if (name == SenderText) snapshot.Sender = true;
            if (name == TimeText) snapshot.Timestamp = true;
            if (automationId == "synthetic-body" ||
                    (body == null && element.Current.ControlType == ControlType.Edit))
            {
                body = element;
            }
        }

        if (body != null)
        {
            snapshot.Body = true;
            snapshot.AutomationId = !string.IsNullOrEmpty(body.Current.AutomationId);
            object valuePattern;
            if (body.TryGetCurrentPattern(ValuePattern.Pattern, out valuePattern))
            {
                snapshot.Text = ((ValuePattern)valuePattern).Current.Value;
                snapshot.Pattern = "ValuePattern";
            }
            else if (body.TryGetCurrentPattern(TextPattern.Pattern, out valuePattern))
            {
                snapshot.Text = ((TextPattern)valuePattern).DocumentRange
                        .GetText(-1).TrimEnd('\r', '\n');
                snapshot.Pattern = "TextPattern";
            }
            else
            {
                snapshot.Text = body.Current.Name;
                snapshot.Pattern = "Name";
            }
            snapshot.NameIsBody = body.Current.Name == snapshot.Text;
            int[] runtimeId = body.GetRuntimeId();
            if (runtimeId != null && runtimeId.Length > 0)
            {
                snapshot.RuntimeId = true;
                snapshot.Runtime = string.Join(".", Array.ConvertAll(runtimeId, x => x.ToString()));
            }
            snapshot.Offscreen = body.Current.IsOffscreen;
        }
        return snapshot;
    }

    private sealed class FieldSnapshot
    {
        public bool Body;
        public bool Sender;
        public bool Timestamp;
        public bool AutomationId;
        public bool RuntimeId;
        public bool Offscreen;
        public bool NameIsBody;
        public string Text = "";
        public string Runtime = "";
        public string Pattern = "none";
    }

    private static void Require(bool condition, string name)
    {
        if (!condition) throw new AssertionError("failed: " + name);
    }

    private sealed class AssertionError : Exception
    {
        public AssertionError(string message) : base(message) { }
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

    private static int Observe()
    {
        Child first = null;
        Child second = null;
        try
        {
            string nonce = Guid.NewGuid().ToString("N");
            first = StartTarget(nonce, false);
            FieldSnapshot visible = ReadOwnWindow(first);
            Require(visible.Body && visible.Sender && visible.Timestamp,
                    "visible fields");
            Require(visible.AutomationId && visible.RuntimeId,
                    "visible control identity fields");
            Require(visible.Text == InitialBody, "visible synthetic body");
            int[] runtimeBefore = visible.RuntimeIdList();
            Write("target_process_verified=True");
            Write("visible_fields body=" + visible.Body + " sender=" + visible.Sender
                    + " timestamp=" + visible.Timestamp + " automation_id=" + visible.AutomationId
                    + " runtime_id=" + visible.RuntimeId + " body_pattern=" + visible.Pattern
                    + " name_is_body=" + visible.NameIsBody + " offscreen=" + visible.Offscreen);

            first.Command("hide");
            FieldSnapshot hidden = ReadOwnWindow(first);
            Require(!hidden.Body && !hidden.Sender && !hidden.Timestamp,
                    "hidden child fields are not exposed");
            Write("hidden_fields body=" + hidden.Body + " sender=" + hidden.Sender
                    + " timestamp=" + hidden.Timestamp + " window_shell_accessible=True");

            first.Command("replace");
            FieldSnapshot hiddenReplaced = ReadOwnWindow(first);
            Require(!hiddenReplaced.Body, "replacement not observable while hidden");
            Write("hidden_replacement latest_observable=" + hiddenReplaced.Body
                    + " intermediate_observable=False");

            first.Command("show");
            FieldSnapshot shown = ReadOwnWindow(first);
            Require(shown.Body && shown.Sender && shown.Timestamp, "shown fields");
            Require(shown.Text == FinalBody, "shown replacement latest value");
            Require(shown.Text != InterimBody, "shown replacement intermediate absent");
            bool runtimeStable = Same(runtimeBefore, shown.RuntimeIdList());
            Write("shown_after_hidden body=" + shown.Body + " sender=" + shown.Sender
                    + " timestamp=" + shown.Timestamp + " intermediate_absent="
                    + (shown.Text != InterimBody) + " runtime_id_stable=" + runtimeStable);

            first.Command("minimize");
            FieldSnapshot minimized = ReadOwnWindow(first);
            Write("minimized_fields body=" + minimized.Body + " sender=" + minimized.Sender
                    + " timestamp=" + minimized.Timestamp + " offscreen=" + minimized.Offscreen);

            IntPtr oldHandle = first.Window;
            int oldPid = first.Pid;
            string oldRuntime = string.Join(".", shown.RuntimeIdList());
            first.Command("quit");
            if (!first.Process.WaitForExit(3000)) throw new TimeoutException("first target did not exit");
            Require(WindowUnavailable(oldHandle), "old handle unavailable after exit");
            first.Dispose();
            first = null;

            string secondNonce = Guid.NewGuid().ToString("N");
            second = StartTarget(secondNonce, true);
            FieldSnapshot reopened = ReadOwnWindow(second);
            Require(reopened.Body && reopened.Sender && reopened.Timestamp, "reopened fields");
            Require(reopened.Text == ReopenedBody, "reopened synthetic body");
            Require(second.Pid != oldPid && second.Window != oldHandle,
                    "new process and window handle");
            bool runtimeChanged = reopened.Runtime != oldRuntime;
            Require(runtimeChanged, "runtime id changed after reopen");
            Write("reopened_fields new_process=" + (second.Pid != oldPid)
                    + " old_handle_unavailable=" + WindowUnavailable(oldHandle)
                    + " body=" + reopened.Body + " sender=" + reopened.Sender
                    + " timestamp=" + reopened.Timestamp + " runtime_id_changed=" + runtimeChanged);

            second.Command("quit");
            if (!second.Process.WaitForExit(3000)) throw new TimeoutException("second target did not exit");
            second.Dispose();
            second = null;
            return 0;
        }
        finally
        {
            if (first != null) first.Dispose();
            if (second != null) second.Dispose();
        }
    }

    private static bool Same(int[] left, int[] right)
    {
        if (left == null || right == null || left.Length != right.Length) return false;
        for (int i = 0; i < left.Length; i++)
        {
            if (left[i] != right[i]) return false;
        }
        return true;
    }

    private static int[] RuntimeIdList(this FieldSnapshot fields)
    {
        if (string.IsNullOrEmpty(fields.Runtime)) return null;
        string[] pieces = fields.Runtime.Split('.');
        int[] result = new int[pieces.Length];
        for (int i = 0; i < pieces.Length; i++) result[i] = int.Parse(pieces[i]);
        return result;
    }

    private static void CommandLoop(CardForm form)
    {
        try
        {
            string line;
            while ((line = Console.In.ReadLine()) != null)
            {
                line = line.Trim();
                if (line == "quit")
                {
                    Write("OK quit");
                    form.Invoke((Action)(delegate { form.Close(); }));
                    return;
                }
                if (line == "hide")
                {
                    form.Invoke((Action)(delegate { form.Hide(); }));
                }
                else if (line == "show")
                {
                    form.Invoke((Action)(delegate { form.Show(); }));
                }
                else if (line == "minimize")
                {
                    form.Invoke((Action)(delegate { form.WindowState = FormWindowState.Minimized; }));
                }
                else if (line == "restore")
                {
                    form.Invoke((Action)(delegate { form.WindowState = FormWindowState.Normal; }));
                }
                else if (line == "replace")
                {
                    form.Invoke((Action)delegate
                    {
                        form.ReplaceBody(InterimBody);
                        form.ReplaceBody(FinalBody);
                    });
                }
                else
                {
                    Write("ERR unknown");
                    continue;
                }
                Write("OK " + line);
            }
        }
        catch (Exception error)
        {
            Write("ERR " + error.GetType().Name);
        }
    }

    [STAThread]
    private static int Target(string nonce, string initialBody)
    {
        var form = new CardForm(nonce, initialBody);
        form.Shown += delegate
        {
            Write("READY hwnd=" + form.Handle.ToInt64() + " pid="
                    + Process.GetCurrentProcess().Id);
            var worker = new Thread(delegate() { CommandLoop(form); });
            worker.IsBackground = true;
            worker.Start();
        };
        Application.Run(form);
        return 0;
    }

    private static int ObserveOnMta()
    {
        int result = 1;
        var worker = new Thread(delegate()
        {
            try
            {
                result = Observe();
            }
            catch (Exception error)
            {
                Write("uia_lifecycle_error=" + error.GetType().Name + " detail="
                        + error.Message.Replace('\r', ' ').Replace('\n', ' '));
                result = 1;
            }
        });
        worker.SetApartmentState(ApartmentState.MTA);
        worker.IsBackground = true;
        worker.Start();
        if (!worker.Join(45000))
        {
            Write("uia_lifecycle_timeout");
            return 2;
        }
        return result;
    }

    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length >= 2 && args[0] == "target")
        {
            return Target(args[1], args.Length >= 3 && args[2] == "reopened"
                    ? ReopenedBody : InitialBody);
        }
        if (args.Length == 1 && args[0] == "observe")
        {
            return ObserveOnMta();
        }
        Console.Error.WriteLine("usage: UiaLifecycleFixture.exe observe|target <nonce>");
        return 64;
    }
}
