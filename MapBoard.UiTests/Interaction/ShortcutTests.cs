using FlaUI.Core.AutomationElements;
using FlaUI.Core.Definitions;
using FlaUI.Core.Input;
using FlaUI.Core.WindowsAPI;
using MapBoard.UiTests;
using System;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Threading;
using Xunit;

namespace MapBoard.UiTests.Interaction
{
    /// <summary>
    /// 快捷键回归里的两条“结果可判定”的用例：
    /// ① <c>Enter</c> 起绘并按 <c>Enter</c> 保存 → 数据库内容变化；
    /// ② 起绘后按 <c>Esc</c> 取消 → 数据库内容不变。
    /// </summary>
    /// <remarks>
    /// 其余 10 条（Ctrl+Z / Ctrl+Shift+Z / Ctrl+Y / Delete 删结点 / Delete 删要素 / Ctrl 点击 /
    /// Alt 点击 / Shift 点击 / Space / Esc 清空选择）需要读要素级或选择集状态，UIA 层看不出来，
    /// 归 <c>docs/refactor/checklists/B7.md</c> 的人工回归，不得写成“已由自动化覆盖”。
    /// </remarks>
    public class ShortcutTests
    {
        [Fact]
        public void EnterThenEnter_SavesFeature_ChangesDatabase()
        {
            TestData.ResetFromSeed();
            string databasePath = Path.Combine(TestEnvironment.AppDirectory, "Data", "layers.geodatabase");
            string hashBefore = ReadFileHash(databasePath);

            using (AppSession session = AppSession.Start())
            {
                session.DismissDialogs();
                (int x, int y) = MapCenter(session);
                EnterPointDrawing(session);
                Mouse.LeftClick(new System.Drawing.Point(x, y));
                Thread.Sleep(800);
                Keyboard.Press(VirtualKeyShort.ENTER);
                Thread.Sleep(600);
                session.Close();
            }

            Assert.NotEqual(hashBefore, ReadFileHash(databasePath));
        }

        [Fact]
        public void EnterThenEscape_CancelsDrawing_KeepsDatabaseUnchanged()
        {
            TestData.ResetFromSeed();
            string databasePath = Path.Combine(TestEnvironment.AppDirectory, "Data", "layers.geodatabase");
            string hashBefore = ReadFileHash(databasePath);

            using (AppSession session = AppSession.Start())
            {
                session.DismissDialogs();
                (int x, int y) = MapCenter(session);
                EnterPointDrawing(session);
                Mouse.LeftClick(new System.Drawing.Point(x, y));
                Thread.Sleep(600);
                Keyboard.Press(VirtualKeyShort.ESCAPE);
                Thread.Sleep(600);
                session.Close();
            }

            Assert.Equal(hashBefore, ReadFileHash(databasePath));
        }

        private static (int X, int Y) MapCenter(AppSession session)
        {
            var bounds = session.MainWindow.BoundingRectangle;
            return ((int)(bounds.Left + bounds.Width * 0.5), (int)(bounds.Top + bounds.Height * 0.7));
        }

        private static void EnterPointDrawing(AppSession session)
        {
            AutomationElement drawElement = FindByName(session.MainWindow, "绘制");
            if (drawElement != null)
            {
                Activate(drawElement);
                Thread.Sleep(600);
            }

            AutomationElement pointElement = FindByName(session.MainWindow, "点")
                ?? FindByName(session.MainWindow, "多点");
            Assert.True(pointElement != null, "找不到“点”绘制工具");
            Activate(pointElement);
            Thread.Sleep(600);
        }

        private static AutomationElement FindByName(Window window, string name)
        {
            return window
                .FindAllDescendants(cf => cf.ByName(name))
                .Where(c => c.BoundingRectangle.Width > 0 && c.BoundingRectangle.Height > 0)
                .OrderByDescending(c => c.ControlType is ControlType.SplitButton or ControlType.Button or ControlType.MenuItem)
                .ThenByDescending(c => c.BoundingRectangle.Width * c.BoundingRectangle.Height)
                .FirstOrDefault();
        }

        private static void Activate(AutomationElement element)
        {
            try
            {
                element.AsButton().Invoke();
                return;
            }
            catch (Exception)
            {
            }
            try
            {
                element.Patterns.Toggle.PatternOrDefault?.Toggle();
                return;
            }
            catch (Exception)
            {
            }
            element.AsButton().Click();
        }

        private static string ReadFileHash(string path)
        {
            if (!File.Exists(path))
            {
                return string.Empty;
            }
            // 地理数据库在程序运行期间被 ArcGIS 持有句柄：共享读并重试
            for (int attempt = 1; attempt <= 20; attempt++)
            {
                try
                {
                    using FileStream stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
                    return Convert.ToHexString(SHA256.HashData(stream));
                }
                catch (IOException) when (attempt < 20)
                {
                    Thread.Sleep(250);
                }
            }
            throw new IOException($"无法读取文件哈希（持续被占用）：{path}");
        }
    }
}
