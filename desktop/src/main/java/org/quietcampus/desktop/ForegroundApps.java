package org.quietcampus.desktop;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 每个已获同意的专注时段使用一个实例。宿主只在 collectUsage 且专注仍有效时启动，
 * 撤销、结束、退出时关闭。空串表示本次无归属，禁止把间隔累计到上一应用。
 * 本服务不保存、不累计样本。回调在采样线程执行，应快速返回。
 */
public final class ForegroundApps implements AutoCloseable {
    interface Source extends AutoCloseable {
        String sample() throws IOException;
        void close();
    }

    @FunctionalInterface
    interface Factory {
        Source open() throws IOException;
    }

    private final Factory factory;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile boolean available;
    private volatile Source source;
    private volatile Thread reader;

    public ForegroundApps() {
        this(WindowsSource::new);
    }

    ForegroundApps(Factory factory) {
        this.factory = factory;
    }

    public boolean available() { return available && !closed.get(); }

    public void start(Consumer<String> onApp) {
        Objects.requireNonNull(onApp);
        if (closed.get() || !started.compareAndSet(false, true)) {
            throw new IllegalStateException("One sampler per focus session");
        }
        reader = Thread.ofPlatform().daemon().name("focus-app-sample").unstarted(() -> read(onApp));
        reader.start();
    }

    private void read(Consumer<String> onApp) {
        if (closed.get()) {
            return;
        }
        try (var session = factory.open()) {
            source = session;
            while (!closed.get()) {
                String sample = session.sample();
                if (sample == null) {
                    break;
                }
                if (closed.get()) {
                    return;
                }
                available = true;
                onApp.accept(alias(sample));
                Thread.sleep(1000);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException unavailable) {
            // 不能把管道错误或进程详情写入日志，统一上报无归属。
        } finally {
            available = false;
            source = null;
            if (!closed.get()) {
                try {
                    onApp.accept("");
                } catch (RuntimeException ignored) {
                    // 宿主可能正在停止。
                }
            }
        }
    }

    static String alias(String value) {
        if (value.length() <= 4 || value.length() > 255
                || value.chars().anyMatch(c -> Character.isISOControl(c) || "\\/:*?\"<>|".indexOf(c) >= 0)) {
            return "";
        }
        var name = value.toLowerCase(Locale.ROOT);
        return name.endsWith(".exe") ? name : "";
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            var thread = reader;
            if (thread != null) {
                thread.interrupt();
            }
            var active = source;
            if (active != null) {
                active.close();
            }
        }
    }

    /** 每次从父进程读到一个请求才取一次样本，父进程退出使输入管道 EOF，子进程自动结束。 */
    private static final class WindowsSource implements Source {
        private static final String SAMPLE = """
                using System;
                using System.Text;
                using System.Runtime.InteropServices;
                public static class ForegroundName {
                    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
                    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr window, out uint pid);
                    [DllImport("kernel32.dll")] static extern IntPtr OpenProcess(uint access, bool inherit, uint pid);
                    [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr handle);
                    [DllImport("psapi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
                    static extern uint GetModuleBaseNameW(IntPtr handle, IntPtr module, StringBuilder name, uint length);
                    public static string Read() {
                        IntPtr window = GetForegroundWindow();
                        uint pid;
                        if (window == IntPtr.Zero || GetWindowThreadProcessId(window, out pid) == 0 || pid == 0) return "";
                        IntPtr process = OpenProcess(0x0400 | 0x0010, false, pid);
                        if (process == IntPtr.Zero) return "";
                        try {
                            var name = new StringBuilder(260);
                            uint count = GetModuleBaseNameW(process, IntPtr.Zero, name, 260);
                            if (count == 0 || count >= 260 || GetForegroundWindow() != window) return "";
                            return name.ToString();
                        } finally { CloseHandle(process); }
                    }
                }
                """.replace('\n', ' ');
        private static final String COMMAND = """
                $ErrorActionPreference = 'Stop'
                [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
                Add-Type -TypeDefinition ([Console]::ReadLine())
                while ([Console]::ReadLine() -eq 'sample') {
                    [Console]::WriteLine('app=' + [ForegroundName]::Read())
                }
                """;
        private final Process process;
        private final BufferedReader output;
        private final BufferedWriter input;
        private final AtomicBoolean stopped = new AtomicBoolean();

        WindowsSource() throws IOException {
            String root = System.getenv("SystemRoot");
            if (root == null || !System.getProperty("os.name", "").startsWith("Windows")) {
                throw new IOException("Windows sampler unavailable");
            }
            var shell = Path.of(root, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            process = new ProcessBuilder(shell.toString(), "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-WindowStyle", "Hidden", "-Command", COMMAND)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            output = process.inputReader(StandardCharsets.UTF_8);
            input = process.outputWriter(StandardCharsets.US_ASCII);
            try {
                input.write(SAMPLE);
                input.newLine();
            } catch (IOException failure) {
                close();
                throw failure;
            }
        }

        @Override
        public String sample() throws IOException {
            input.write("sample");
            input.newLine();
            input.flush();
            String frame = output.readLine();
            if (frame == null || !frame.startsWith("app=")) {
                throw new IOException("No sampler response");
            }
            return frame.substring(4);
        }

        @Override
        public void close() {
            if (stopped.compareAndSet(false, true)) {
                process.destroy();
            }
        }
    }
}
