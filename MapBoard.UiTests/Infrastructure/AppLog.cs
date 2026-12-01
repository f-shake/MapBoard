using System;
using System.IO;
using System.Text.RegularExpressions;
using System.Threading;

namespace MapBoard.UiTests;

/// <summary>
/// 被测程序的日志读取。进程还在写时也能读（共享读写打开），不会因为文件被占用而失败。
/// </summary>
internal static class AppLog
{
    /// <summary>
    /// 清空日志。每个用例启动前调用，保证断言只看得到本次启动写入的内容。
    /// </summary>
    public static void Reset()
    {
        try
        {
            if (File.Exists(TestEnvironment.LogPath))
            {
                File.Delete(TestEnvironment.LogPath);
            }
        }
        catch (IOException)
        {
            // 上一轮进程尚未完全释放句柄时忽略；下一次启动会追加，不影响按行断言
        }
        catch (UnauthorizedAccessException)
        {
        }
    }

    public static string ReadAll()
    {
        if (!File.Exists(TestEnvironment.LogPath))
        {
            return string.Empty;
        }

        try
        {
            using FileStream stream = new FileStream(
                TestEnvironment.LogPath,
                FileMode.Open,
                FileAccess.Read,
                FileShare.ReadWrite | FileShare.Delete);
            using StreamReader reader = new StreamReader(stream);
            return reader.ReadToEnd();
        }
        catch (IOException)
        {
            return string.Empty;
        }
    }

    /// <summary>
    /// 等待日志中出现匹配的行。pattern 写成“行首关键片段 + .*”即可拿到整行。
    /// </summary>
    public static string WaitForLine(string pattern, TimeSpan timeout)
    {
        Regex regex = new Regex(pattern, RegexOptions.Multiline);
        DateTime deadline = DateTime.UtcNow + timeout;
        string lastSnapshot = string.Empty;

        while (DateTime.UtcNow < deadline)
        {
            lastSnapshot = ReadAll();
            Match match = regex.Match(lastSnapshot);
            if (match.Success)
            {
                return match.Value;
            }

            Thread.Sleep(150);
        }

        throw new TimeoutException(
            $"等待日志行超时：/{pattern}/（{timeout.TotalSeconds:F0} s）。日志开头 2000 字符：{Truncate(lastSnapshot)}");
    }

    private static string Truncate(string text)
    {
        if (string.IsNullOrEmpty(text))
        {
            return "（日志为空）";
        }

        return text.Length <= 2000 ? text : text.Substring(0, 2000) + "…（截断）";
    }
}
