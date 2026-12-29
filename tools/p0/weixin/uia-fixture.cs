// Synthetic, process-local UIA test. No desktop enumeration or user input.
using System;
using System.Diagnostics;
using System.Drawing;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Automation;
using System.Windows.Forms;

internal static class Fixture
{
    private const string First = "合成通知：模拟课程周四截止";
    private const string Skipped = "合成通知：中间版本仅出现一次";
    private const string Edited = "合成通知：模拟课程延期到周五";

    // Same content as the standard control, but no provider for message text.
    private sealed class PaintedMessage : Control
    {
        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.DrawString(First, Font, Brushes.Black, 2, 2);
        }

        public void RenderSynthetic()
        {
            using (var surface = new Bitmap(Width, Height))
            using (var graphics = Graphics.FromImage(surface))
            using (var paint = new PaintEventArgs(graphics, ClientRectangle))
                OnPaint(paint);
        }
    }

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);

    private static AutomationElement OwnElement(IntPtr hwnd)
    {
        uint pid;
        if (hwnd == IntPtr.Zero || GetWindowThreadProcessId(hwnd, out pid) == 0
                || pid != (uint)Process.GetCurrentProcess().Id)
            throw new InvalidOperationException("Target is not local");
        var element = AutomationElement.FromHandle(hwnd);
        if (element == null || element.Current.ProcessId != pid)
            throw new InvalidOperationException("Unexpected provider");
        return element;
    }

    private static bool CanRead(AutomationElement element, string expected)
    {
        if (element.Current.Name == expected) return true;
        object pattern;
        if (element.TryGetCurrentPattern(ValuePattern.Pattern, out pattern)
                && ((ValuePattern)pattern).Current.Value == expected) return true;
        if (element.TryGetCurrentPattern(TextPattern.Pattern, out pattern)
                && ((TextPattern)pattern).DocumentRange.GetText(128).TrimEnd('\r', '\n') == expected)
            return true;
        return false;
    }

    [STAThread]
    private static int Main()
    {
        using (var host = new Form { ShowInTaskbar = false })
        using (var standard = new TextBox { ReadOnly = true, Text = First })
        using (var painted = new PaintedMessage { Width = 250, Height = 30 })
        {
            host.Controls.Add(standard);
            host.Controls.Add(painted);
            // Create our own handles without showing a window.
            IntPtr edit = standard.Handle, canvas = painted.Handle;
            painted.RenderSynthetic();
            var result = 1;
            var worker = new Thread(delegate()
            {
                try
                {
                    bool standardOk = CanRead(OwnElement(edit), First);
                    standard.Invoke((Action)(() =>
                    {
                        standard.Text = Skipped;
                        standard.Text = Edited;
                    }));
                    var refreshed = OwnElement(edit);
                    bool updateOk = CanRead(refreshed, Edited);
                    bool missed = !CanRead(refreshed, First) && !CanRead(refreshed, Skipped);
                    var panel = OwnElement(canvas);
                    bool paintedText = CanRead(panel, First);
                    var children = panel.FindAll(TreeScope.Children, Condition.TrueCondition);
                    bool noChild = children.Count == 0;
                    painted.Invoke((Action)(() => painted.AccessibleName = First));
                    bool named = CanRead(OwnElement(canvas), First);
                    Console.WriteLine("standard_text={0} refreshed_text={1} prior_values_absent={2}",
                                      standardOk, updateOk, missed);
                    Console.WriteLine("painted_text={0} painted_no_children={1} painted_with_name={2}",
                                      paintedText, noChild, named);
                    if (standardOk && updateOk && missed && !paintedText && noChild && named) result = 0;
                }
                catch (Exception e)
                {
                    Console.WriteLine("uia_error={0} code={1:X8}", e.GetType().Name, e.HResult);
                }
            });
            worker.SetApartmentState(ApartmentState.MTA);
            worker.IsBackground = true;
            var watch = Stopwatch.StartNew();
            worker.Start();
            while (!worker.Join(10))
            {
                Application.DoEvents();
                if (watch.ElapsedMilliseconds > 10000)
                {
                    Console.WriteLine("uia_timeout");
                    return 2;
                }
            }
            if (host.Visible) return 3;
            return result;
        }
    }
}
