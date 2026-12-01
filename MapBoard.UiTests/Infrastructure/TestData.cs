using System;
using System.IO;
using System.Threading;

namespace MapBoard.UiTests;

/// <summary>
/// 副本数据目录的读写与还原。
/// 逻辑与 scripts\restore-testdata.ps1 等价（脚本给人和 CI 用，这里给用例用）：
/// 只动副本内的 config.json / Data / Backup，绝不碰真实 %LocalAppData%\MapBoard。
/// </summary>
internal static class TestData
{
    private static readonly string[] ResettableItems = { "config.json", "Data", "Backup" };

    public static string AppDirectory => TestEnvironment.AppDirectory;

    public static string TestRootDirectory =>
        Path.GetDirectoryName(AppDirectory.TrimEnd(Path.DirectorySeparatorChar))
        ?? throw new InvalidOperationException($"无法从副本路径推导测试根目录：{AppDirectory}");

    public static string SeedDirectory => Path.Combine(TestRootDirectory, "seed");

    public static string DataDirectory => Path.Combine(AppDirectory, "Data");

    public static string LayersJsonPath => Path.Combine(DataDirectory, "layers.json");

    public static string GeodatabasePath => Path.Combine(DataDirectory, "layers.geodatabase");

    /// <summary>
    /// 把副本数据还原到种子状态。每个会修改数据的用例开头调用，避免用例之间互相污染。
    /// </summary>
    public static void ResetFromSeed()
    {
        // 先确认是便携副本再动数据：非便携目录的 Data 是用户真实工程，删掉就没了。
        // （scripts\restore-testdata.ps1 有同样的 CONFIG_HERE 防护，这里必须对齐）
        TestEnvironment.EnsurePrepared();

        if (!Directory.Exists(SeedDirectory))
        {
            throw new InvalidOperationException(
                $"找不到种子目录：{SeedDirectory}。先运行 scripts\\prepare-testenv.ps1。");
        }

        foreach (string item in ResettableItems)
        {
            string destination = Path.Combine(AppDirectory, item);
            string source = Path.Combine(SeedDirectory, item);

            DeletePath(destination);

            if (Directory.Exists(source))
            {
                CopyDirectory(source, destination);
            }
            else if (File.Exists(source))
            {
                RetryOnLock(() => File.Copy(source, destination, overwrite: true));
            }
        }
    }

    private static void DeletePath(string path)
    {
        if (!Directory.Exists(path) && !File.Exists(path))
        {
            return;
        }

        // 上一个用例的进程刚退出时，SQLite/Esri 可能还没释放句柄；退避重试比固定延时稳
        RetryOnLock(() =>
        {
            if (Directory.Exists(path))
            {
                Directory.Delete(path, recursive: true);
            }
            else if (File.Exists(path))
            {
                File.Delete(path);
            }
        });
    }

    private static void CopyDirectory(string source, string destination)
    {
        RetryOnLock(() => Directory.CreateDirectory(destination));

        foreach (string file in Directory.GetFiles(source))
        {
            string target = Path.Combine(destination, Path.GetFileName(file));
            RetryOnLock(() => File.Copy(file, target, overwrite: true));
        }

        foreach (string directory in Directory.GetDirectories(source))
        {
            CopyDirectory(directory, Path.Combine(destination, Path.GetFileName(directory)));
        }
    }

    /// <summary>文件被占用（IOException / 拒绝访问）时退避重试，最多 15 秒。</summary>
    private static void RetryOnLock(Action action)
    {
        DateTime deadline = DateTime.UtcNow + TimeSpan.FromSeconds(15);

        while (true)
        {
            try
            {
                action();
                return;
            }
            catch (IOException) when (DateTime.UtcNow < deadline)
            {
                Thread.Sleep(200);
            }
            catch (UnauthorizedAccessException) when (DateTime.UtcNow < deadline)
            {
                Thread.Sleep(200);
            }
        }
    }
}
