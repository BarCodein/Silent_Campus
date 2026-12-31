// Built with the Windows .NET Framework compiler. No event hooks, text, screen captures or desktop scans.
using System;
using System.Diagnostics;
using System.Drawing;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Automation;
using System.Windows.Forms;

internal sealed class WindowProbe {
    [DllImport("user32.dll")] static extern IntPtr WindowFromPoint(Point point);
    [DllImport("user32.dll")] static extern IntPtr GetAncestor(IntPtr hwnd, uint flag);
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);
    [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr hwnd);
    [DllImport("user32.dll")] static extern bool IsIconic(IntPtr hwnd);
    [DllImport("user32.dll")] static extern bool SetProcessDPIAware();

    internal sealed class Target {
        readonly IntPtr handle;
        readonly uint process, thread;
        readonly Process owner;
        readonly Func<bool> allowed;
        internal Target(IntPtr hwnd, bool live, Func<bool> allowed) {
            this.allowed = allowed;
            handle = hwnd;
            thread = GetWindowThreadProcessId(hwnd, out process);
            if (hwnd == IntPtr.Zero || process == 0 || thread == 0 || !IsWindowVisible(hwnd) || IsIconic(hwnd) ||
                GetAncestor(hwnd, 2) != hwnd) throw new InvalidOperationException();
            owner = Process.GetProcessById((int)process);
            if (live) {
                string name = owner.ProcessName;
                if (!String.Equals(name, "Weixin", StringComparison.OrdinalIgnoreCase) &&
                    !String.Equals(name, "WeChat", StringComparison.OrdinalIgnoreCase))
                    throw new InvalidOperationException("PLATFORM");
            } else if ((int)process != Process.GetCurrentProcess().Id) throw new InvalidOperationException();
        }
        internal bool Current() {
            uint pid;
            return allowed() && !owner.HasExited && IsWindowVisible(handle) && !IsIconic(handle) &&
                GetAncestor(handle, 2) == handle &&
                GetWindowThreadProcessId(handle, out pid) == thread && pid == process;
        }
        internal Stats Snapshot() {
            if (!Current()) throw new InvalidOperationException();
            var stats = new Stats();
            var root = AutomationElement.FromHandle(handle);
            if (root.Current.NativeWindowHandle != handle.ToInt32()) throw new InvalidOperationException();
            Visit(root, stats, 0, false);
            if (!Current()) throw new InvalidOperationException();
            return stats;
        }
        void Visit(AutomationElement node, Stats s, int depth, bool list) {
            if (!Current() || ++s.Controls > 512 || depth > 20 || node.Current.ProcessId != process)
                throw new InvalidOperationException();
            int native = node.Current.NativeWindowHandle;
            if (native != 0 && GetAncestor(new IntPtr(native), 2) != handle) throw new InvalidOperationException();
            ControlType type = node.Current.ControlType;
            if (type == ControlType.List) {
                s.Lists++;
                list = true;
            }
            if (type == ControlType.ListItem && list) {
                s.Rows++;
                return;
            }
            if (type == ControlType.Edit || type == ControlType.Document || type == ControlType.Text)
                return;
            var walker = TreeWalker.RawViewWalker;
            for (var child = walker.GetFirstChild(node); child != null; child = walker.GetNextSibling(child))
                Visit(child, s, depth + 1, list);
        }
    }

    internal sealed class Stats {
        internal int Controls, Lists, Rows;
        internal bool Same(Stats other) {
            return other != null && Controls == other.Controls && Lists == other.Lists && Rows == other.Rows;
        }
    }

    // A count change alone cannot identify an actual message.
    internal sealed class Changes {
        Stats pending, baseline;
        internal int Variations, SingleGrowth;
        internal bool Observe(Stats value) {
            if (value.Lists > 1) throw new InvalidOperationException();
            if (!value.Same(pending)) {
                pending = value;
                return false;
            }
            if (baseline == null) {
                baseline = value;
                return true;
            }
            if (!baseline.Same(value)) {
                Variations++;
                if (baseline.Lists == 1 && value.Lists == 1 && value.Rows == baseline.Rows + 1) SingleGrowth++;
                baseline = value;
            }
            return false;
        }
    }

    readonly Form view = new Form();
    readonly Label info = new Label();
    readonly Button pick = new Button();
    readonly Button stop = new Button();
    readonly Stopwatch elapsed = new Stopwatch();
    readonly Changes changes = new Changes();
    volatile bool stopped;
    bool active;
    int samples;
    internal static bool Expired(long ms) { return ms >= 178000; }
    readonly object output = new object();
    void Finish(string code) {
        lock (output) {
            if (stopped) return;
            stopped = true;
            Console.WriteLine("SCOPE_END result={0} samples={1} variations={2} growth={3}", code,
                              samples, changes.Variations, changes.SingleGrowth);
        }
    }
    void Observe(Target target) {
        try {
            while (!stopped && !Expired(elapsed.ElapsedMilliseconds)) {
                Stats stats = target.Snapshot();
                string status;
                lock (output) {
                    if (stopped || Expired(elapsed.ElapsedMilliseconds) || !target.Current()) break;
                    samples++;
                    int before = changes.Variations;
                    bool first = changes.Observe(stats);
                    if (first) Console.WriteLine("SCOPE_READY controls={0} lists={1} rows={2}", stats.Controls, stats.Lists, stats.Rows);
                    if (before != changes.Variations)
                        Console.WriteLine("SCOPE_CHANGE variations={0} growth={1} seconds={2}",
                            changes.Variations, changes.SingleGrowth, elapsed.ElapsedMilliseconds / 1000);
                    status = (samples < 2 ? "正在建立基线" : "只读观察中") + "   ·   剩余 " +
                        (178 - elapsed.ElapsedMilliseconds / 1000) + " 秒\n稳定变化 " + changes.Variations +
                        " 次，列表单项增长 " + changes.SingleGrowth + " 次。\n仅表示控件变化，无法确认消息内容。";
                }
                view.BeginInvoke((Action)delegate { if (!stopped) info.Text = status; });
                Thread.Sleep(850);
            }
            Finish("LIMIT");
        } catch (Exception) { Finish("SCOPE_LOST"); }
        try { view.BeginInvoke((Action)delegate { view.Close(); }); } catch (InvalidOperationException) {}
    }
    void Choose() {
        if (active || stopped) return;
        Target target;
        string stage = "POINT";
        try {
            var child = WindowFromPoint(Cursor.Position);
            if (child == IntPtr.Zero) throw new InvalidOperationException();
            stage = "ROOT";
            var root = GetAncestor(child, 2);
            if (root == IntPtr.Zero) throw new InvalidOperationException();
            stage = "SELF";
            if (root == view.Handle) throw new InvalidOperationException();
            stage = "OWNER";
            target = new Target(root, true, () => !stopped && !Expired(elapsed.ElapsedMilliseconds));
        } catch (Exception ex) {
            if (ex.Message == "PLATFORM") stage = "PLATFORM";
            Console.WriteLine("PICK_REJECT stage=" + stage);
            info.Text = "未选中微信窗口，尚未读取控件。原因 " + stage +
                "\n请确保鼠标指向微信独立测试窗口，且没有遮挡。";
            return;
        }
        if (MessageBox.Show(view, "请确认刚才指向的是微信独立测试聊天窗口。\n不能有会话列表或其他聊天。是否开始这一次观察？",
            "核对范围", MessageBoxButtons.YesNo, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) != DialogResult.Yes)
            return;
        active = true;
        pick.Enabled = false;
        elapsed.Start();
        info.Text = "正在核对所选窗口的控件结构…";
        var worker = new Thread(delegate() { Observe(target); });
        worker.IsBackground = true;
        worker.SetApartmentState(ApartmentState.MTA);
        worker.Start();
    }
    void Run() {
        view.Text = "QuietCampus · 微信单窗口测试";
        view.AutoScaleMode = AutoScaleMode.Dpi;
        view.Font = new Font("Microsoft YaHei UI", 10);
        view.ClientSize = new Size(480,180);
        view.StartPosition = FormStartPosition.CenterScreen;
        view.FormBorderStyle = FormBorderStyle.FixedDialog;
        view.MaximizeBox = false;
        info.SetBounds(18,16,448,100);
        info.Text = "把微信独立测试窗口和此框并排放好。\n点击下方按钮后，在 5 秒内将鼠标移至微信聊天区域，\n停住不动。不读聊天文字，关闭此框即可停止。";
        pick.Text = "开始 5 秒倒计时";
        pick.BackColor = Color.Teal;
        pick.ForeColor = Color.White;
        pick.SetBounds(18,118,260,44);
        var countdown = new System.Windows.Forms.Timer { Interval = 1000 };
        int remaining = 0;
        pick.Click += delegate {
            pick.Enabled = false;
            remaining = 5;
            info.Text = "请将鼠标移至微信独立测试聊天区域，停住 5 秒。";
            countdown.Start();
        };
        countdown.Tick += delegate {
            if (--remaining > 0) {
                info.Text = "请让鼠标停在微信测试聊天区域，还剩 " + remaining + " 秒。";
                return;
            }
            countdown.Stop();
            Choose();
            if (!active && !stopped) {
                pick.Enabled = true;
                if (info.Text.StartsWith("请让鼠标")) info.Text = "尚未授权观察。可重新选择。";
            }
        };
        stop.Text = "停止并关闭";
        stop.SetBounds(307,118,151,44);
        stop.Click += delegate { view.Close(); };
        view.Controls.AddRange(new Control[]{ info, pick, stop });
        view.FormClosing += delegate { Finish(active ? "USER_STOP" : "CANCEL"); };
        var timer = new System.Windows.Forms.Timer { Interval = 200 };
        timer.Tick += delegate {
            if (active && elapsed.ElapsedMilliseconds >= 179000) { Finish("TIMEOUT"); view.Close(); }
        };
        timer.Start();
        view.Shown += delegate { Console.WriteLine("PICKER_READY"); };
        Application.Run(view);
    }

    [STAThread]
    static int Main(string[] args) {
        SetProcessDPIAware();
        if (args.Length == 1 && args[0] == "fixture") return OwnWindow.Run();
        if (args.Length != 1 || args[0] != "weixin-once") return 2;
        new WindowProbe().Run();
        return 0;
    }
}
