using System;
using System.Diagnostics;
using System.Threading;
using System.Windows.Forms;

internal static class Fixture {
    sealed class Window : Form {
        internal readonly ListBox List = new ListBox { Dock = DockStyle.Fill };
        protected override bool ShowWithoutActivation { get { return true; } }
        internal Window() {
            Text = "QuietCampus · 合成控件";
            ShowInTaskbar = false;
            List.Items.Add("synthetic");
            Controls.Add(List);
        }
    }
    static void Check(bool ok, string name) {
        if (!ok) throw new InvalidOperationException(name);
    }
    internal static int Test() {
        var window = new Window();
        int result = 1;
        window.Shown += delegate {
            var hwnd = window.Handle;
            new Thread((ThreadStart)delegate {
                try {
                    var t = new Measure.Target(hwnd, "FIXTURE");
                    bool denied = false;
                    try { new Measure.Target(hwnd, "WEIXIN"); } catch (InvalidOperationException) { denied = true; }
                    Check(denied, "client");
                    denied = false;
                    try { t.Read(() => false); } catch (InvalidOperationException) { denied = true; }
                    Check(denied, "cancel");
                    Func<string> sample = () => {
                        var c = t.Read(() => true);
                        Console.WriteLine("FIXTURE mode=" + t.Mode() + " types=" + c.Key);
                        return c.Key;
                    };
                    t.Usage.Add();
                    sample();
                    window.Invoke((Action)delegate { window.WindowState = FormWindowState.Minimized; });
                    Check(t.Mode() == "MINIMIZED", "minimized");
                    sample();
                    window.Invoke((Action)delegate { window.Hide(); });
                    Check(t.Mode() == "HIDDEN", "hidden");
                    string minimizedHidden = sample();
                    window.Invoke((Action)delegate {
                        window.WindowState = FormWindowState.Normal;
                        window.Show();
                        window.Hide();
                    });
                    Check(t.Mode() == "HIDDEN", "hidden from normal");
                    string hidden = sample();
                    window.Invoke((Action)delegate { window.List.Items[0] = "replacement"; });
                    Check(hidden == sample(), "same count");
                    window.Invoke((Action)delegate { window.List.Items.Add("new"); });
                    Console.WriteLine("HIDDEN_APPEND_VISIBLE=" + (sample() != hidden) +
                        " HIDE_ORDER_DIFFERENT=" + (minimizedHidden != hidden));
                    window.Invoke((Action)delegate { window.Show(); });
                    string initial = sample();
                    window.Invoke((Action)delegate { window.List.Items.Add("third"); });
                    string after = sample();
                    Check(after != initial, "append");
                    var s = t.Stable;
                    Check(s.Push("VISIBLE", initial) == "" && s.Push("VISIBLE", initial) == "BASE", "baseline");
                    Check(s.Push("HIDDEN", after) == "" && s.Push("HIDDEN", after) == "BASE", "mode reset");
                    s.Push("HIDDEN", initial);
                    s.Push("HIDDEN", after);
                    Check(s.Push("HIDDEN", after) == "" && s.Changes == 0, "transient");
                    s.Push("HIDDEN", initial);
                    Check(s.Push("HIDDEN", initial) == "CHANGE" && s.Changes == 1, "stable");
                    s.Gap();
                    s.Push("HIDDEN", after);
                    Check(s.Push("HIDDEN", after) == "BASE" && s.Changes == 1, "gap");
                    t.Usage.Add();
                    Console.WriteLine("FIXTURE_OK " + t.Usage.Summary());
                    result = 0;
                } catch (Exception e) { Console.WriteLine("FIXTURE_FAIL " + e.GetType().Name + " " + e.Message); }
                finally { window.BeginInvoke((Action)window.Close); }
            }) { IsBackground = true }.Start();
        };
        Application.Run(window);
        return result;
    }

    // Two synthetic background lists. This measures only the observer plus its own forms.
    internal static int Idle() {
        var a = new Window();
        var b = new Window();
        int result = 1;
        a.Shown += delegate {
            b.Show();
            var x = new Measure.Target(a.Handle, "FIXTURE");
            var y = new Measure.Target(b.Handle, "FIXTURE");
            a.BeginInvoke((Action)delegate {
                a.Hide(); b.Hide();
                new Thread((ThreadStart)delegate {
                    try {
                        var cost = new Measure.Cost(Process.GetCurrentProcess());
                        var clock = Stopwatch.StartNew();
                        int frames = 0;
                        while (clock.ElapsedMilliseconds < 300000) {
                            cost.Add();
                            foreach (var t in new [] { x, y }) {
                                Check(t.Mode() == "HIDDEN", "visibility");
                                t.Usage.Add();
                                t.Stable.Push(t.Mode(), t.Read(() => true).Key);
                            }
                            frames++;
                            Thread.Sleep(1250);
                        }
                        Check(x.Stable.Changes + y.Stable.Changes == 0, "changes");
                        Console.WriteLine("IDLE_OK windows=2 frames=" + frames + " " + cost.Summary());
                        result = 0;
                    } catch (Exception e) { Console.WriteLine("IDLE_FAIL " + e.GetType().Name); }
                    finally { a.BeginInvoke((Action)a.Close); }
                }) { IsBackground = true }.Start();
            });
        };
        Application.Run(a);
        b.Dispose();
        return result;
    }
}
