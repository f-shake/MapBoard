using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.ComponentModel;
using System.Threading.Tasks;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="ITrackService"/> 的安卓实现：把“当前前台服务里的记录对象”包成稳定的服务实例。
    /// </summary>
    /// <remarks>
    /// 真正记录轨迹的对象由前台服务 <c>AndroidTrackService</c> 创建，它的生命周期和 Activity 无关：
    /// 服务连接时挂上来、断开时摘下去。ViewModel 注入的是本对象，所以记录对象的出现与消失只表现为
    /// <see cref="RunningChanged"/> 与属性刷新，不再需要静态的“当前实例”。
    /// </remarks>
    public sealed class TrackServiceAdapter : ITrackService
    {
        private TrackService current;

        private string pendingResumeGpx;

        /// <inheritdoc />
        public event EventHandler RunningChanged;

        /// <inheritdoc />
        public event EventHandler<GpxSavedEventArgs> GpxSaved;

        /// <inheritdoc />
        public event EventHandler<Exception> Faulted;

        /// <inheritdoc />
        public event PropertyChangedEventHandler PropertyChanged;

        /// <inheritdoc />
        public bool IsRunning => current != null && current.IsRunning;

        /// <inheritdoc />
        public TimeSpan Duration => current?.Duration ?? TimeSpan.Zero;

        /// <inheritdoc />
        public double TotalDistance => current?.TotalDistance ?? 0d;

        /// <inheritdoc />
        public int PointsCount => current?.PointsCount ?? 0;

        /// <inheritdoc />
        public DateTime StartTime => current?.StartTime ?? DateTime.Now;

        /// <inheritdoc />
        public DateTime UpdateTime => current?.UpdateTime ?? DateTime.Now;

        /// <inheritdoc />
        public GnssStatusInfo GnssStatus => current?.GnssStatus;

        /// <inheritdoc />
        public double? CurrentSpeed => current?.CurrentSpeed;

        /// <inheritdoc />
        public TrackLocationSnapshot CurrentLocation => current?.CurrentLocation;

        /// <inheritdoc />
        /// <remarks>
        /// 记录对象还没建出来时先记在门面上，等 <see cref="Attach"/> 后转交，避免“恢复记录”这个动作
        /// 与前台服务的启动时序耦合。
        /// </remarks>
        public string ResumeGpx
        {
            get => current?.ResumeGpx ?? pendingResumeGpx;
            set
            {
                if (current != null)
                {
                    current.ResumeGpx = value;
                }
                else
                {
                    pendingResumeGpx = value;
                }
            }
        }

        /// <inheritdoc />
        /// <remarks>
        /// 前台服务的启动与绑定是异步的：这里等“开始记录”真正生效（或超时）再返回，
        /// 免得调用方的进度框在服务还没起来时就关掉。
        /// </remarks>
        public async Task StartAsync()
        {
            if (Platform.CurrentActivity is not MainActivity activity)
            {
                throw new InvalidOperationException("当前没有可用的主界面，无法开始记录轨迹");
            }

            if (IsRunning)
            {
                return;
            }

            TaskCompletionSource<bool> started = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
            EventHandler onRunningChanged = (_, _) =>
            {
                if (IsRunning)
                {
                    started.TrySetResult(true);
                }
            };
            // 启动失败时 TrackService 会先 Stop 再抛 Faulted；只等 RunningChanged 会白等 15 秒再报超时，
            // 把真正的失败原因盖掉。这里同时监听 Faulted，拿到异常立刻结束等待。
            EventHandler<Exception> onFaulted = (_, ex) => started.TrySetException(ex);
            RunningChanged += onRunningChanged;
            Faulted += onFaulted;
            try
            {
                activity.StartTrackService();
                Task finished = await Task.WhenAny(started.Task, Task.Delay(15000));
                if (finished != started.Task)
                {
                    // 前台服务没能在 15 秒内启动（绑定失败、被系统拒绝等）。清掉“继续上次”的残留路径，
                    // 否则下一次“开始记录”会静默续写上一条轨迹。
                    pendingResumeGpx = null;
                    throw new TimeoutException("启动轨迹记录超时，请稍后重试");
                }

                // 已启动就正常返回；启动失败时把 Faulted 里的原始异常抛给调用方
                await started.Task;
            }
            catch
            {
                pendingResumeGpx = null;
                throw;
            }
            finally
            {
                RunningChanged -= onRunningChanged;
                Faulted -= onFaulted;
            }
        }

        /// <inheritdoc />
        public void Stop()
        {
            if (Platform.CurrentActivity is MainActivity activity)
            {
                activity.StopTrackService();
            }
        }

        /// <summary>
        /// 前台服务创建好记录对象后挂上来。
        /// </summary>
        public void Attach(TrackService service)
        {
            if (service == null)
            {
                throw new ArgumentNullException(nameof(service));
            }
            if (current == service)
            {
                return;
            }
            if (current != null)
            {
                throw new InvalidOperationException("已经有一个正在使用的轨迹记录对象");
            }

            current = service;
            service.RunningChanged += Service_RunningChanged;
            service.GpxSaved += Service_GpxSaved;
            service.Faulted += Service_Faulted;
            service.PropertyChanged += Service_PropertyChanged;

            if (pendingResumeGpx != null)
            {
                service.ResumeGpx = pendingResumeGpx;
                pendingResumeGpx = null;
            }

            RaiseAll();
            // 连接/断开平台服务也属于“当前是否在记录”的变化，接口注释承诺了这一点
            RunningChanged?.Invoke(this, EventArgs.Empty);
        }

        /// <summary>
        /// 前台服务销毁时摘掉记录对象。
        /// </summary>
        public void Detach()
        {
            TrackService service = current;
            if (service == null)
            {
                return;
            }

            service.RunningChanged -= Service_RunningChanged;
            service.GpxSaved -= Service_GpxSaved;
            service.Faulted -= Service_Faulted;
            service.PropertyChanged -= Service_PropertyChanged;
            current = null;
            RaiseAll();
            RunningChanged?.Invoke(this, EventArgs.Empty);
        }

        private void Service_RunningChanged(object sender, EventArgs e)
        {
            MainThread.BeginInvokeOnMainThread(() =>
            {
                RunningChanged?.Invoke(this, e);
                RaiseAll();
            });
        }

        private void Service_GpxSaved(object sender, GpxSavedEventArgs e)
        {
            MainThread.BeginInvokeOnMainThread(() => GpxSaved?.Invoke(this, e));
        }

        private void Service_Faulted(object sender, Exception e)
        {
            MainThread.BeginInvokeOnMainThread(() => Faulted?.Invoke(this, e));
        }

        private void Service_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            MainThread.BeginInvokeOnMainThread(() => PropertyChanged?.Invoke(this, e));
        }

        private void RaiseAll()
        {
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsRunning)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Duration)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(TotalDistance)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(PointsCount)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(StartTime)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(UpdateTime)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(GnssStatus)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(CurrentSpeed)));
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(CurrentLocation)));
        }
    }
}
