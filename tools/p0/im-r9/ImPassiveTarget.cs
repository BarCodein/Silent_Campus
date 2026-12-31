using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.Text;
using System.Threading;
using System.Windows.Forms;

// Round-nine D synthetic passive target. It uses only ordinary WinForms
// controls and ordinary business mutations (Items.Add/assignment, Text,
// Visible, form open/close). It never calls UIA or accessibility event APIs.
internal static class ImPassiveTarget
{
    private static readonly object OutputLock = new object();
    private static readonly DateTimeFormatInfo Inv = DateTimeFormatInfo.InvariantInfo;

    private sealed class PlanRow
    {
        public int Step;
        public int AtMs;
        public string Action;
        public string Arg1;
        public string Arg2;
        public string Arg3;
    }

    private static void WriteControl(string line)
    {
        lock (OutputLock)
        {
            Console.WriteLine(line);
            Console.Out.Flush();
        }
    }

    private sealed class SyntheticForm : Form
    {
        public readonly Panel Preview;
        public readonly ListBox Messages;
        public readonly TextBox PreviewText;
        public readonly Label Unread;
        public int UnreadCount = 1;

        public SyntheticForm(string platform)
        {
            Text = "QuietCampus passive synthetic " + platform;
            ShowInTaskbar = false;
            StartPosition = FormStartPosition.Manual;
            Location = new Point(40, 40);
            FormBorderStyle = FormBorderStyle.FixedToolWindow;
            ClientSize = new Size(440, 330);
            MaximizeBox = false;
            MinimizeBox = false;
            ControlBox = false;

            var shell = new Label
            {
                Name = "synthetic-passive-shell",
                Text = "synthetic passive shell",
                AutoSize = true,
                Location = new Point(12, 10)
            };
            Preview = new Panel
            {
                Name = "synthetic-preview-panel",
                Location = new Point(12, 40),
                Size = new Size(416, 270),
                BorderStyle = BorderStyle.FixedSingle,
                TabStop = false
            };
            Messages = new ListBox
            {
                Name = "synthetic-messages",
                Location = new Point(10, 10),
                Size = new Size(390, 130),
                TabStop = false
            };
            PreviewText = new TextBox
            {
                Name = "synthetic-preview",
                ReadOnly = true,
                Multiline = true,
                TabStop = false,
                Location = new Point(10, 150),
                Size = new Size(390, 60),
                Text = "e1"
            };
            Unread = new Label
            {
                Name = "synthetic-unread",
                Text = "unread=1",
                AutoSize = true,
                Location = new Point(10, 225)
            };
            Messages.Items.Add("e1 | DIRECT");
            Preview.Controls.Add(Messages);
            Preview.Controls.Add(PreviewText);
            Preview.Controls.Add(Unread);
            Controls.Add(shell);
            Controls.Add(Preview);
        }

        protected override bool ShowWithoutActivation
        {
            get { return true; }
        }

        protected override CreateParams CreateParams
        {
            get
            {
                CreateParams p = base.CreateParams;
                p.ExStyle |= 0x08000000; // WS_EX_NOACTIVATE
                p.ExStyle |= 0x00000080; // WS_EX_TOOLWINDOW
                return p;
            }
        }

        public int ItemIndex(string id)
        {
            for (int i = 0; i < Messages.Items.Count; i++)
            {
                if (Messages.Items[i].ToString().StartsWith(id + " | ")) return i;
            }
            throw new InvalidOperationException("synthetic item not found");
        }

        public void Apply(PlanRow row)
        {
            switch (row.Action)
            {
                case "arrive":
                case "hidden-arrive":
                    Messages.Items.Add(row.Arg1 + " | " + row.Arg2);
                    PreviewText.Text = row.Arg1;
                    UnreadCount++;
                    Unread.Text = "unread=" + UnreadCount.ToString(Inv);
                    break;
                case "unread":
                    UnreadCount = int.Parse(row.Arg1, Inv);
                    Unread.Text = "unread=" + UnreadCount.ToString(Inv);
                    break;
                case "update":
                {
                    int index = ItemIndex(row.Arg1);
                    Messages.Items[index] = row.Arg1 + " | " + row.Arg2 + " | updated";
                    PreviewText.Text = row.Arg1 + " updated";
                    break;
                }
                case "reuse":
                case "hidden-reuse":
                {
                    int index = ItemIndex(row.Arg1);
                    Messages.Items[index] = row.Arg2 + " | " + row.Arg3 + " | reused";
                    PreviewText.Text = row.Arg2;
                    break;
                }
                case "batch":
                {
                    string[] first = row.Arg1.Split('|');
                    string[] second = row.Arg2.Split('|');
                    if (first.Length != 2 || second.Length != 2) throw new InvalidOperationException("bad batch");
                    Messages.BeginUpdate();
                    Messages.Items.Add(first[0] + " | " + first[1]);
                    Messages.Items.Add(second[0] + " | " + second[1]);
                    Messages.EndUpdate();
                    UnreadCount += 2;
                    Unread.Text = "unread=" + UnreadCount.ToString(Inv);
                    break;
                }
                case "hide":
                    Preview.Visible = false;
                    break;
                case "show":
                    Preview.Visible = true;
                    break;
                default:
                    throw new InvalidOperationException("unknown plan action");
            }
        }
    }

    private sealed class Controller
    {
        private readonly string platform;
        private readonly string truthPath;
        private readonly List<PlanRow> plan;
        private readonly ApplicationContext context;
        private volatile SyntheticForm current;

        public Controller(string platform, List<PlanRow> plan, string truthPath, ApplicationContext context)
        {
            this.platform = platform;
            this.plan = plan;
            this.truthPath = truthPath;
            this.context = context;
        }

        public void OpenInitialWindow()
        {
            current = new SyntheticForm(platform);
            current.Show();
            WriteControl("READY hwnd=" + current.Handle.ToInt64().ToString(Inv)
                + " pid=" + Process.GetCurrentProcess().Id.ToString(Inv));
        }

        private void RebuildWindow()
        {
            SyntheticForm old = current;
            if (old != null)
            {
                old.Close();
                old.Dispose();
                current = null;
            }
            SyntheticForm fresh = new SyntheticForm(platform);
            current = fresh;
            fresh.Show();
            WriteControl("REBUILT hwnd=" + fresh.Handle.ToInt64().ToString(Inv)
                + " pid=" + Process.GetCurrentProcess().Id.ToString(Inv));
        }

        private DateTime ExecuteOnUi(PlanRow row)
        {
            DateTime now = DateTime.UtcNow;
            if (row.Action == "rebuild")
            {
                RebuildWindow();
            }
            else
            {
                current.Apply(row);
            }
            return now;
        }

        public DateTime Execute(PlanRow row)
        {
            SyntheticForm form = current;
            if (form == null) throw new InvalidOperationException("no current window");
            object result = form.Invoke(new Func<DateTime>(delegate { return ExecuteOnUi(row); }));
            return (DateTime)result;
        }

        public void Shutdown()
        {
            SyntheticForm form = current;
            if (form != null && !form.IsDisposed)
            {
                form.Invoke((Action)delegate
                {
                    form.Close();
                    form.Dispose();
                    context.ExitThread();
                });
            }
            else
            {
                context.ExitThread();
            }
        }

        public void RunPlan()
        {
            using (var writer = new StreamWriter(truthPath, false, new UTF8Encoding(false)))
            {
                writer.NewLine = "\n";
                writer.WriteLine("step\tatMs\taction\targ1\targ2\targ3\tactualUtc");
                Stopwatch clock = Stopwatch.StartNew();
                foreach (PlanRow row in plan)
                {
                    while (clock.ElapsedMilliseconds < row.AtMs) Thread.Sleep(5);
                    DateTime actual = Execute(row);
                    writer.WriteLine(row.Step.ToString(Inv) + "\t" + row.AtMs.ToString(Inv) + "\t"
                        + row.Action + "\t" + row.Arg1 + "\t" + row.Arg2 + "\t" + row.Arg3 + "\t"
                        + actual.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'", Inv));
                    writer.Flush();
                }
            }
            Thread.Sleep(500);
        }

        public void CommandLoop()
        {
            try
            {
                string line;
                while ((line = Console.In.ReadLine()) != null)
                {
                    line = line.Trim();
                    if (line == "go")
                    {
                        RunPlan();
                        Shutdown();
                        return;
                    }
                    if (line == "quit")
                    {
                        Shutdown();
                        return;
                    }
                }
            }
            catch (Exception error)
            {
                Console.Error.WriteLine("TARGET_ERROR " + error.GetType().Name);
                Shutdown();
            }
        }
    }

    private static List<PlanRow> ReadPlan(string path)
    {
        var rows = new List<PlanRow>();
        string[] lines = File.ReadAllLines(path, new UTF8Encoding(false));
        if (lines.Length == 0 || lines[0] != "step\tatMs\taction\targ1\targ2\targ3") {
            throw new InvalidOperationException("bad plan header");
        }
        for (int i = 1; i < lines.Length; i++)
        {
            if (lines[i].Length == 0) continue;
            string[] cells = lines[i].Split('\t');
            if (cells.Length != 6) throw new InvalidOperationException("bad plan row");
            rows.Add(new PlanRow
            {
                Step = int.Parse(cells[0], Inv),
                AtMs = int.Parse(cells[1], Inv),
                Action = cells[2],
                Arg1 = cells[3],
                Arg2 = cells[4],
                Arg3 = cells[5]
            });
        }
        if (rows.Count == 0) throw new InvalidOperationException("empty plan");
        return rows;
    }

    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length != 4 || args[0] != "target"
                || (args[1] != "QQ" && args[1] != "WEIXIN")) {
            Console.Error.WriteLine("usage: ImPassiveTarget.exe target <QQ|WEIXIN> <plan> <truthOut>");
            return 64;
        }
        try
        {
            List<PlanRow> plan = ReadPlan(args[2]);
            var context = new ApplicationContext();
            var controller = new Controller(args[1], plan, args[3], context);
            var timer = new System.Windows.Forms.Timer();
            timer.Interval = 30;
            timer.Tick += delegate
            {
                timer.Stop();
                timer.Dispose();
                controller.OpenInitialWindow();
                var worker = new Thread(controller.CommandLoop);
                worker.IsBackground = true;
                worker.Start();
            };
            timer.Start();
            Application.Run(context);
            return 0;
        }
        catch (Exception error)
        {
            Console.Error.WriteLine("TARGET_ERROR " + error.GetType().Name);
            return 1;
        }
    }
}
