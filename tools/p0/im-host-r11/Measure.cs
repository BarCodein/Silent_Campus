// Windows x64. Only inspect the top-level HWND selected by the user or our own fixture.
using System;
using System.Diagnostics;
using System.Drawing;
using System.Runtime.InteropServices;
using System.Windows.Automation;

internal static class Measure {
    [DllImport("user32.dll")] internal static extern IntPtr WindowFromPoint(Point point);
    [DllImport("user32.dll")] internal static extern IntPtr GetAncestor(IntPtr hwnd, uint flags);
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);
    [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr hwnd);
    [DllImport("user32.dll")] static extern bool IsIconic(IntPtr hwnd);
    [DllImport("psapi.dll")] static extern bool GetProcessMemoryInfo(IntPtr process, ref Memory info, uint size);

    [StructLayout(LayoutKind.Sequential)]
    struct Memory {
        internal uint size, faults;
        internal ulong peak, working, peakPaged, paged, peakNonPaged, nonPaged;
        internal ulong pageFile, peakPageFile, committed, privateWorking, sharedCommit;
    }

    internal sealed class Cost {
        readonly Process process;
        readonly Stopwatch duration = new Stopwatch();
        long start, total, peak;
        int samples;
        internal Cost(Process p) { process = p; }
        internal void Add() {
            if (!duration.IsRunning) { start = process.TotalProcessorTime.Ticks; duration.Start(); }
            Memory m = new Memory();
            m.size = (uint)Marshal.SizeOf(typeof(Memory));
            m.privateWorking = ulong.MaxValue;
            if (GetProcessMemoryInfo(process.Handle, ref m, m.size) &&
                m.privateWorking != ulong.MaxValue && m.privateWorking <= m.working) {
                total += (long)m.privateWorking;
                peak = Math.Max(peak, (long)m.privateWorking);
                samples++;
            }
        }
        internal string Summary() {
            string cpu = "NA";
            if (duration.ElapsedMilliseconds >= 1000 && !process.HasExited)
                cpu = ((process.TotalProcessorTime.Ticks - start) * 100.0 /
                    duration.Elapsed.Ticks / Environment.ProcessorCount).ToString("F3");
            return "seconds=" + duration.ElapsedMilliseconds / 1000 + " cpuPct=" + cpu +
                " privateMB=" + (samples == 0 ? "NA" : (total / 1e6 / samples).ToString("F2")) +
                " peakMB=" + (samples == 0 ? "NA" : (peak / 1e6).ToString("F2")) + " memorySamples=" + samples;
        }
    }

    internal sealed class Counts {
        internal int nodes, lists, rows, trees, items, buttons;
        internal string Key {
            get { return String.Join("/", nodes, lists, rows, trees, items, buttons); }
        }
    }

    internal sealed class Stable {
        string state, previous, accepted;
        internal int Changes, Frames;
        internal string Push(string mode, string counts) {
            if (state != mode) {
                state = mode;
                accepted = previous = null;
                Frames = 0;
            }
            Frames++;
            bool stable = previous == counts;
            previous = counts;
            if (!stable || accepted == counts) return "";
            bool initial = accepted == null;
            accepted = counts;
            if (!initial) Changes++;
            return initial ? "BASE" : "CHANGE";
        }
        internal void Gap() { accepted = previous = null; Frames = 0; }
    }

    internal sealed class Target {
        internal readonly string Platform;
        readonly IntPtr hwnd;
        readonly uint pid, thread;
        readonly Process owner;
        internal readonly Cost Usage;
        internal readonly Stable Stable = new Stable();
        internal int Good, Gaps;
        internal bool Ended;
        internal string LastMode = "WAIT";
        internal Target(IntPtr window, string platform) {
            Platform = platform;
            hwnd = window;
            if (hwnd == IntPtr.Zero || GetAncestor(hwnd, 2) != hwnd || !IsWindowVisible(hwnd) || IsIconic(hwnd))
                throw new InvalidOperationException();
            thread = GetWindowThreadProcessId(hwnd, out pid);
            if (thread == 0 || pid == 0) throw new InvalidOperationException();
            owner = Process.GetProcessById((int)pid);
            string name = owner.ProcessName.ToUpperInvariant();
            bool ok = platform == "WEIXIN" ? name == "WEIXIN" || name == "WECHAT" :
                platform == "QQ" ? name == "QQ" :
                platform == "FIXTURE" && pid == Process.GetCurrentProcess().Id;
            if (!ok) throw new InvalidOperationException();
            Usage = new Cost(owner);
        }
        internal bool Valid() {
            uint now;
            return !owner.HasExited && GetAncestor(hwnd, 2) == hwnd &&
                GetWindowThreadProcessId(hwnd, out now) == thread && now == pid;
        }
        internal string Mode() {
            return !IsWindowVisible(hwnd) ? "HIDDEN" : IsIconic(hwnd) ? "MINIMIZED" : "VISIBLE";
        }
        internal Counts Read(Func<bool> active) {
            if (!active() || !Valid()) throw new InvalidOperationException();
            var root = AutomationElement.FromHandle(hwnd);
            if (root.Current.NativeWindowHandle != hwnd.ToInt32()) throw new InvalidOperationException();
            var counts = new Counts();
            Visit(root, counts, 0, active);
            if (!active() || !Valid()) throw new InvalidOperationException();
            return counts;
        }
        void Visit(AutomationElement element, Counts c, int depth, Func<bool> active) {
            if (!active() || !Valid() || ++c.nodes > 768 || depth > 24 ||
                element.Current.ProcessId != pid) throw new InvalidOperationException();
            int handle = element.Current.NativeWindowHandle;
            if (handle != 0 && GetAncestor(new IntPtr(handle), 2) != hwnd) throw new InvalidOperationException();
            var kind = element.Current.ControlType;
            if (kind == ControlType.List) c.lists++;
            if (kind == ControlType.Tree) c.trees++;
            if (kind == ControlType.Button) c.buttons++;
            if (kind == ControlType.ListItem) { c.rows++; return; }
            if (kind == ControlType.TreeItem || kind == ControlType.DataItem) { c.items++; return; }
            if (kind == ControlType.Text || kind == ControlType.Edit || kind == ControlType.Document) return;
            var walker = TreeWalker.RawViewWalker;
            for (var child = walker.GetFirstChild(element); child != null; child = walker.GetNextSibling(child))
                Visit(child, c, depth + 1, active);
        }
    }
}
