using System;
using System.Diagnostics;
using System.IO;
using System.Threading.Tasks;
using System.Windows;

namespace MapBoard.Wpf.Program
{
    /// <summary>
    /// 未捕获异常的集中捕获与转发
    /// </summary>
    /// <remarks>
    /// 三个来源分别来自任务、线程与 UI 线程；捕获后统一通过 <see cref="UnhandledExceptionCatched"/> 交给订阅者处理。
    /// 仅在 Release 下注册（见 App.xaml.cs），与移植前的行为一致。
    /// </remarks>
    public static class UnhandledException
    {
        public delegate void UnhandledExceptionEventHandler(object sender, UnhandledExceptionEventArgs e);

        public static event UnhandledExceptionEventHandler UnhandledExceptionCatched;

        public static void RegistAll()
        {
            Regist();
        }

        private static void Regist()
        {
            TaskScheduler.UnobservedTaskException += (p1, p2) => //Task
            {
                if (!p2.Observed)
                {
                    RaiseEvent(p1, p2.Exception.InnerException, ExceptionSource.TaskScheduler);
                    try
                    {
                        p2.SetObserved();
                    }
                    catch
                    {
                    }
                }
            };
            AppDomain.CurrentDomain.UnhandledException += (p1, p2) =>//Thread
            {
                RaiseEvent(p1, (Exception)p2.ExceptionObject, ExceptionSource.AppDomain);
            };
            Application.Current.DispatcherUnhandledException += (p1, p2) =>//UI
            {
                RaiseEvent(p1, p2.Exception, ExceptionSource.Application);
                p2.Handled = true;
            };
        }

        private static void RaiseEvent(object sender, Exception ex, ExceptionSource source)
        {
            var e = new UnhandledExceptionEventArgs(ex, source);
            UnhandledExceptionCatched?.Invoke(sender, e);
        }
    }

    public class UnhandledExceptionEventArgs : EventArgs
    {
        public UnhandledExceptionEventArgs(Exception exception, ExceptionSource source)
        {
            Exception = exception ?? throw new ArgumentNullException(nameof(exception));
            Source = source;
        }

        public Exception Exception { get; private set; }

        public ExceptionSource Source { get; private set; }
    }

    public enum ExceptionSource
    {
        TaskScheduler,
        AppDomain,
        Application,
    }
}
