using System;
using System.Drawing;
using System.Threading;
using System.Windows.Forms;

// Only these two synthetic windows can generate test data. No platform input is accepted.
internal static class OwnWindow {
    sealed class Sample : Form {
        internal readonly ListBox Rows = new ListBox { Dock = DockStyle.Fill };
        protected override bool ShowWithoutActivation { get { return true; } }
        internal Sample(int x) {
            Text = "QuietCampus · 合成列表";
            ShowInTaskbar = false;
            StartPosition = FormStartPosition.Manual;
            Bounds = new Rectangle(x, 90, 250, 160);
            Rows.Items.Add("old");
            Controls.Add(Rows);
        }
    }
    static void Check(bool value) { if (!value) throw new InvalidOperationException(); }
    static int result = 1;
    internal static int Run() {
        var selected = new Sample(30);
        var neighbor = new Sample(285);
        var watch = new Thread(delegate() {
            try {
                Check(!WindowProbe.Expired(177999) && WindowProbe.Expired(178000) && WindowProbe.Expired(180000));
                IntPtr handle = (IntPtr)selected.Invoke((Func<IntPtr>)delegate { return selected.Handle; });
                var target = new WindowProbe.Target(handle, false, () => true);
                var revoked = new WindowProbe.Target(handle, false, () => false);
                Check(!revoked.Current());
                bool denied = false;
                try { new WindowProbe.Target(handle, true, () => true); } catch (InvalidOperationException) { denied = true; }
                Check(denied);
                var changes = new WindowProbe.Changes();
                var first = target.Snapshot();
                Check(first.Lists == 1 && first.Rows == 1);
                Check(!changes.Observe(first) && changes.Observe(target.Snapshot()));
                Console.WriteLine("BASELINE");
                neighbor.Invoke((Action)delegate { neighbor.Rows.Items.Add("other"); });
                changes.Observe(target.Snapshot());
                changes.Observe(target.Snapshot());
                Check(changes.Variations == 0);
                selected.Invoke((Action)delegate { selected.Rows.Items.Add("short"); });
                changes.Observe(target.Snapshot());
                selected.Invoke((Action)delegate { selected.Rows.Items.RemoveAt(1); });
                changes.Observe(target.Snapshot());
                changes.Observe(target.Snapshot());
                Check(changes.Variations == 0);
                selected.Invoke((Action)delegate { selected.Rows.Items.Add("new"); });
                changes.Observe(target.Snapshot());
                changes.Observe(target.Snapshot());
                changes.Observe(target.Snapshot());
                Check(changes.Variations == 1 && changes.SingleGrowth == 1);
                Console.WriteLine("APPEND");
                selected.Invoke((Action)delegate { selected.Hide(); });
                Check(!target.Current());
                denied = false;
                try { target.Snapshot(); } catch (InvalidOperationException) { denied = true; }
                Check(denied);
                var multiple = new WindowProbe.Changes();
                denied = false;
                try { multiple.Observe(new WindowProbe.Stats { Lists = 2 }); }
                catch (InvalidOperationException) { denied = true; }
                Check(denied);
                Console.WriteLine("RELEASED");
                result = 0;
            } catch (Exception e) {
                Console.Error.WriteLine("FIXTURE_FAIL " + e.GetType().Name + " " + e.StackTrace);
            } finally {
                selected.BeginInvoke((Action)delegate { neighbor.Close(); selected.Close(); });
            }
        });
        watch.IsBackground = true;
        watch.SetApartmentState(ApartmentState.MTA);
        selected.Shown += delegate { neighbor.Show(); watch.Start(); };
        Application.Run(selected);
        return result;
    }
}
