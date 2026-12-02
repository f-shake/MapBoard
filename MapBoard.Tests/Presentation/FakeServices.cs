using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Linq;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 设置服务的假实现：只记录被写入的值，不碰磁盘。
    /// </summary>
    public sealed class FakeSettingsService : ISettingsService
    {
        public IList<double> BufferDistances { get; set; } = new List<double>();

        public bool SmoothScroll { get; set; } = true;

        public bool ThumbnailCompatibilityMode { get; set; }

        public int SaveCount { get; private set; }

        public void Save()
        {
            SaveCount++;
        }

        public double[] CurrentBufferDistances => BufferDistances?.ToArray() ?? Array.Empty<double>();
    }

    /// <summary>
    /// 日志的假实现：收集起来供断言。
    /// </summary>
    public sealed class FakeLogger : ILoggerAdapter
    {
        public List<string> Infos { get; } = new List<string>();

        public List<(string Message, Exception Exception)> Errors { get; } = new List<(string, Exception)>();

        public void Info(string message)
        {
            Infos.Add(message);
        }

        public void Error(string message, Exception exception = null)
        {
            Errors.Add((message, exception));
        }
    }
}
