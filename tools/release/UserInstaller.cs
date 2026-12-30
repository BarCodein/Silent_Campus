using System;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Security.Cryptography;
using System.Windows.Forms;

// Builds against the .NET Framework supplied with Windows. No administrator elevation.
internal static class UserInstaller
{
    private const string Title = "QuietCampus";

    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length == 1 && args[0] == "--self-test")
        {
            try { return SelfTest(); }
            catch { return 20; }
        }
        if (args.Length != 0) return 2;
        Application.EnableVisualStyles();
        string folder = null;
        try
        {
            var local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
            var menu = Environment.GetFolderPath(Environment.SpecialFolder.Programs);
            if (String.IsNullOrEmpty(local) || String.IsNullOrEmpty(menu)) throw new IOException();
            var parent = Path.Combine(local, "Programs", Title);
            var destination = Path.Combine(parent, Package.Version);
            var shortcut = Path.Combine(menu, Title + " " + Package.Version + ".lnk");
            if (Directory.Exists(destination) || File.Exists(destination) || File.Exists(shortcut))
            {
                MessageBox.Show("此版本的安装目录或快捷方式已存在。未覆盖任何文件。", Title);
                return 3;
            }
            var question = "仅为当前用户安装 QuietCampus " + Package.Version + "？\n\n" +
                destination + "\n\n将添加开始菜单快捷方式。安装后不会自动启动。";
            if (MessageBox.Show(question, Title, MessageBoxButtons.OKCancel, MessageBoxIcon.Question,
                MessageBoxDefaultButton.Button2) != DialogResult.OK) return 1;

            using (var payload = OpenPayload())
                Install(payload, parent, destination, ref folder, null);
            try
            {
                dynamic shell = Activator.CreateInstance(Type.GetTypeFromProgID("WScript.Shell", true));
                dynamic link = shell.CreateShortcut(shortcut);
                link.TargetPath = Path.Combine(destination, "QuietCampus.exe");
                link.WorkingDirectory = destination;
                link.Description = Title;
                if (File.Exists(shortcut)) throw new IOException();
                link.Save();
                MessageBox.Show("已安装。请从开始菜单打开 QuietCampus。", Title);
            }
            catch
            {
                MessageBox.Show("应用已安装，但快捷方式创建失败。请从以下目录打开 QuietCampus.exe。\n" + destination, Title);
                return 4;
            }
            return 0;
        }
        catch
        {
            var message = "安装未完成。请检查安装包、可用空间和目录权限。";
            if (folder != null) message += "\n如有残留，请检查本次临时目录。\n" + folder;
            MessageBox.Show(message, Title, MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 5;
        }
    }

    private static Stream OpenPayload()
    {
        return Assembly.GetExecutingAssembly().GetManifestResourceStream("portable.zip");
    }

    private static string SafeTarget(string folder, string name)
    {
        if (String.IsNullOrEmpty(name) || Path.IsPathRooted(name) || name.Contains(":"))
            throw new InvalidDataException();
        foreach (var part in name.Split('/', '\\'))
        {
            if (part.Length == 0 || part.EndsWith(".") || part.EndsWith(" ") ||
                part.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0)
                throw new InvalidDataException();
        }
        var target = Path.GetFullPath(Path.Combine(folder, name));
        if (!target.StartsWith(folder + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException();
        return target;
    }

    private static void Install(Stream payload, string parent, string destination, ref string folder, Action written)
    {
        if (Directory.Exists(destination) || File.Exists(destination)) throw new IOException();
        using (var sha = SHA256.Create())
        {
            if (payload == null || BitConverter.ToString(sha.ComputeHash(payload)).Replace("-", "") != Package.Hash)
                throw new InvalidDataException();
        }
        payload.Position = 0;
        folder = Path.Combine(parent, ".pending-" + Guid.NewGuid().ToString("N"));
        if (Directory.Exists(folder)) throw new IOException();
        Directory.CreateDirectory(folder);
        using (var archive = new ZipArchive(payload, ZipArchiveMode.Read, true))
        {
            foreach (var entry in archive.Entries)
            {
                var target = SafeTarget(folder, entry.FullName);
                Directory.CreateDirectory(Path.GetDirectoryName(target));
                using (var source = entry.Open())
                using (var output = new FileStream(target, FileMode.CreateNew, FileAccess.Write, FileShare.None))
                    source.CopyTo(output);
                if (written != null) written();
            }
        }
        if (!File.Exists(Path.Combine(folder, "QuietCampus.exe"))) throw new InvalidDataException();
        Directory.Move(folder, destination);
        folder = null;
    }

    // Only entered by the offline test harness. No special folders, shell shortcuts or production UI.
    private static int SelfTest()
    {
        var temp = Path.GetFullPath(Path.GetTempPath()).TrimEnd(Path.DirectorySeparatorChar);
        if (!Path.GetFileName(temp).StartsWith("qc-check-", StringComparison.Ordinal) ||
            !String.Equals(temp, Environment.CurrentDirectory, StringComparison.OrdinalIgnoreCase) ||
            !String.Equals(temp, Environment.GetEnvironmentVariable("LOCALAPPDATA"), StringComparison.OrdinalIgnoreCase) ||
            Directory.GetFileSystemEntries(temp).Length != 0) return 21;
        var root = Path.Combine(temp, "隔离 安装-" + Guid.NewGuid().ToString("N").Substring(0, 12));
        if (Directory.Exists(root)) return 22;
        Directory.CreateDirectory(root);
        var destination = Path.Combine(root, Package.Version);
        string staging = null;
        foreach (var name in new [] { "../outside", @"app\..\..\outside", @"\absolute", @"C:\outside",
            "app/./config", "app//file", "app/x:stream", "app/.. /file", @"\\server\share" })
        {
            try { SafeTarget(root, name); return 23; }
            catch (InvalidDataException) { }
        }
        using (var damaged = new MemoryStream(new byte[] {1, 2, 3}))
        {
            try { Install(damaged, root, destination, ref staging, null); return 24; }
            catch (InvalidDataException) { }
        }
        using (var payload = OpenPayload())
        {
            try { Install(payload, root, destination, ref staging, () => { throw new OperationCanceledException(); }); return 25; }
            catch (OperationCanceledException) { }
        }
        if (Directory.Exists(destination) || staging == null || !Directory.Exists(staging)) return 26;
        using (var payload = OpenPayload())
            Install(payload, root, destination, ref staging, null);
        using (var payload = OpenPayload())
        {
            try { Install(payload, root, destination, ref staging, null); return 27; }
            catch (IOException) { }
        }
        return 0;
    }
}
