using System;
using System.Diagnostics;
using System.Drawing;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;

internal sealed class Run {
    [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
    readonly Form form = new Form();
    readonly Label help = new Label();
    readonly Button[] choose = { new Button(), new Button() };
    readonly Button begin = new Button();
    readonly Measure.Target[] targets = new Measure.Target[2];
    readonly string[] names = { "微信", "QQ" };
    readonly Stopwatch time = new Stopwatch();
    readonly Measure.Cost probe = new Measure.Cost(Process.GetCurrentProcess());
    volatile bool closed;
    readonly object output = new object();
    bool Active() { return !closed && time.IsRunning && time.ElapsedMilliseconds < 177000; }

    void Pick(int index) {
        begin.Enabled = choose[0].Enabled = choose[1].Enabled = false;
        int left = 4;
        Action update = delegate {
            help.Text = "请将鼠标移到 " + names[index] + " 主窗口内部，停留 " + left + " 秒。\n不需要点击，避免指向本提示框。";
        };
        update();
        var timer = new System.Windows.Forms.Timer { Interval = 1000 };
        timer.Tick += delegate {
            if (--left > 0) { update(); return; }
            timer.Stop();
            timer.Dispose();
            try {
                var child = Measure.WindowFromPoint(Cursor.Position);
                if (child == IntPtr.Zero) throw new InvalidOperationException();
                var root = Measure.GetAncestor(child, 2);
                if (root == form.Handle) throw new InvalidOperationException();
                targets[index] = new Measure.Target(root, index == 0 ? "WEIXIN" : "QQ");
                choose[index].Text = names[index] + " 已选中";
                Console.WriteLine("PICKED " + targets[index].Platform);
                help.Text = targets[1 - index] == null ? "已选中 " + names[index] + "。请继续选择另一个主窗口。" :
                    "两个主窗口已选中。点击开始，看到提示后收至托盘。\n暂时不用发消息。";
            } catch (Exception) {
                targets[index] = null;
                choose[index].Text = "选择 " + names[index];
                help.Text = "未选中 " + names[index] + " 主窗口。请确认窗口已显示，重新选择。";
                Console.WriteLine("PICK_REJECT index=" + index);
            }
            choose[0].Enabled = choose[1].Enabled = true;
            begin.Enabled = targets[0] != null && targets[1] != null;
        };
        timer.Start();
    }

    void Sample(Measure.Target t) {
        if (!Active() || t.Ended) return;
        if (!t.Valid()) {
            lock (output) {
                if (closed) return;
                t.Ended = true;
                Console.WriteLine("SCOPE_LOST " + t.Platform);
            }
            return;
        }
        string mode = t.Mode();
        string counts = null;
        try {
            t.Usage.Add();
            counts = t.Read(Active).Key;
        } catch (Exception) { counts = null; }
        lock (output) {
            if (!Active() || !t.Valid()) return;
            if (t.Mode() != mode) { t.Stable.Gap(); return; }
            var stamp = t.Platform + " t=" + time.ElapsedMilliseconds / 1000 + " mode=" + mode;
            if (mode != t.LastMode) Console.WriteLine("MODE " + stamp);
            t.LastMode = mode;
            if (counts == null) {
                if (t.Gaps++ == 0) Console.WriteLine("UNAVAILABLE " + stamp);
                t.Stable.Gap();
                return;
            }
            t.Good++;
            var signal = t.Stable.Push(mode, counts);
            if (signal != "") Console.WriteLine(signal + " " + stamp + " types=" + counts);
        }
    }

    void Watch() {
        try {
            while (Active()) {
                probe.Add();
                foreach (var t in targets) Sample(t);
                if (targets[0].Ended && targets[1].Ended) break;
                Thread.Sleep(1250);
            }
        } catch (Exception) { Console.WriteLine("OBSERVER_STOP"); }
        if (!closed) { try { form.BeginInvoke((Action)form.Close); } catch (InvalidOperationException) {} }
    }

    void Start() {
        foreach (var t in targets) {
            if (t == null || !t.Valid()) { help.Text = "窗口已关闭或发生变化，请重新选择。"; return; }
        }
        foreach (var b in choose) b.Enabled = false;
        begin.Enabled = false;
        time.Start();
        Console.WriteLine("START window=177");
        var timer = new System.Windows.Forms.Timer { Interval = 250 };
        timer.Tick += delegate {
            if (time.ElapsedMilliseconds >= 178000) { timer.Stop(); form.Close(); return; }
            lock (output) {
                string info = "";
                foreach (var t in targets) {
                    info += (t == targets[0] ? "微信 " : "    QQ ") +
                        (t.Ended ? "已停止" : t.LastMode == "HIDDEN" ? "已隐藏" :
                        t.LastMode == "MINIMIZED" ? "已最小化" : t.LastMode == "VISIBLE" ? "显示中" : "准备中");
                }
                help.Text = info + "   剩余 " + (177 - time.ElapsedMilliseconds / 1000) + " 秒\n" +
                    (time.ElapsedMilliseconds < 6500 ? "请暂时保持两个窗口显示。" :
                    "请将两者收至托盘，等聊天中的测试通知。");
            }
        };
        timer.Start();
        var worker = new Thread(Watch) { IsBackground = true };
        worker.SetApartmentState(ApartmentState.MTA);
        worker.Start();
    }

    void Show() {
        form.Text = "QuietCampus · 微信和 QQ 后台对照";
        form.Font = new Font("Microsoft YaHei UI", 10);
        form.AutoScaleMode = AutoScaleMode.None;
        form.ClientSize = new Size(570, 227);
        form.FormBorderStyle = FormBorderStyle.FixedDialog;
        form.StartPosition = FormStartPosition.CenterScreen;
        form.TopMost = true;
        form.MaximizeBox = false;
        help.SetBounds(18, 14, 534, 65);
        help.Text = "分别点击选择，再将鼠标移到对应主窗口，停留 4 秒。\n无需打开聊天。确认选好两个窗口后开始。";
        for (int i = 0; i < 2; i++) {
            int index = i;
            choose[i].Text = "选择 " + names[i];
            choose[i].SetBounds(18 + 175 * i, 83, 163, 42);
            choose[i].Click += delegate { Pick(index); };
        }
        begin.Text = "确认并开始";
        begin.Enabled = false;
        begin.SetBounds(368, 83, 180, 42);
        begin.Click += delegate { Start(); };
        var note = new Label { Text = "只统计窗口状态、控件数量、内存与 CPU。\n不会读取聊天文字、标题或系统通知。" };
        note.SetBounds(18, 145, 395, 66);
        var stop = new Button { Text = "停止并关闭" };
        stop.SetBounds(422, 148, 126, 42);
        stop.Click += delegate { form.Close(); };
        form.Controls.AddRange(new Control[]{ help, choose[0], choose[1], begin, note, stop });
        form.FormClosing += delegate {
            lock (output) {
                closed = true;
                if (time.IsRunning) {
                    foreach (var t in targets) {
                        Console.WriteLine("END {0} good={1} gaps={2} changes={3} {4}",
                            t.Platform, t.Good, t.Gaps, t.Stable.Changes, t.Usage.Summary());
                    }
                    Console.WriteLine("PROBE " + probe.Summary());
                } else Console.WriteLine("CANCELLED");
            }
        };
        form.Shown += delegate { Console.WriteLine("PICKER_READY"); };
        Application.Run(form);
    }

    [STAThread]
    static int Main(string[] args) {
        SetProcessDPIAware();
        Application.EnableVisualStyles();
        if (args.Length == 1 && args[0] == "fixture") return Fixture.Test();
        if (args.Length == 1 && args[0] == "idle") return Fixture.Idle();
        if (args.Length != 1 || args[0] != "authorized-pair-once") return 2;
        new Run().Show();
        return 0;
    }
}
