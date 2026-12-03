using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 文件管理面板：FTP 的 IP、开关状态与按钮/提示文案。
    /// </summary>
    /// <remarks>
    /// FTP 服务的启动/停止、把轨迹复制到下载目录这些是平台动作（要碰 Android 的存储目录），
    /// 留在视图里；本类只维护“现在开没开”“按钮写什么”“地址是什么”，
    /// 用回调把平台动作串进流程，进度框/对话框/Toast 都由本类通过共享服务调用。
    /// </remarks>
    public sealed class FtpViewModel : MobileViewModelBase
    {
        private readonly IDialogService dialogs;

        private readonly ILoadingService loading;

        private readonly INotificationService notifications;

        private string ip = "未知";

        private bool isOn;

        public FtpViewModel(IDialogService dialogs, ILoadingService loading, INotificationService notifications)
        {
            this.dialogs = dialogs ?? throw new ArgumentNullException(nameof(dialogs));
            this.loading = loading ?? throw new ArgumentNullException(nameof(loading));
            this.notifications = notifications ?? throw new ArgumentNullException(nameof(notifications));
        }

        /// <summary>
        /// 本机无线地址（可能多行）。没有可用地址时显示“未知”。
        /// </summary>
        public string IP
        {
            get => ip;
            private set => SetProperty(ref ip, value);
        }

        /// <summary>
        /// FTP 服务是否已启动。
        /// </summary>
        public bool IsOn
        {
            get => isOn;
            private set
            {
                if (SetProperty(ref isOn, value))
                {
                    OnPropertyChanged(nameof(ButtonText));
                    OnPropertyChanged(nameof(IsDirectorySelectionEnabled));
                }
            }
        }

        /// <summary>
        /// 开关按钮的文案。
        /// </summary>
        public string ButtonText => IsOn ? "关闭FTP" : "打开FTP";

        /// <summary>
        /// 服务运行中不允许换目录：换目录只会影响下一次启动，不如直接禁用。
        /// </summary>
        public bool IsDirectorySelectionEnabled => !IsOn;

        /// <summary>
        /// 从视图拿到的本机地址刷新显示。空集合按“未知”处理。
        /// </summary>
        public void SetIpAddresses(IEnumerable<string> addresses)
        {
            string[] usable = addresses?.Where(p => !string.IsNullOrWhiteSpace(p)).ToArray() ?? Array.Empty<string>();
            IP = usable.Length == 0 ? "未知" : string.Join(Environment.NewLine, usable);
        }

        /// <summary>
        /// 启动或停止 FTP 服务，成功后才切换 <see cref="IsOn"/>。
        /// </summary>
        /// <param name="startAsync">视图提供的启动动作（创建服务并监听）。</param>
        /// <param name="stopAsync">视图提供的停止动作。</param>
        public async Task ToggleAsync(Func<Task> startAsync, Func<Task> stopAsync)
        {
            if (startAsync == null)
            {
                throw new ArgumentNullException(nameof(startAsync));
            }

            if (stopAsync == null)
            {
                throw new ArgumentNullException(nameof(stopAsync));
            }

            bool stopping = IsOn;
            try
            {
                if (stopping)
                {
                    await stopAsync();
                    IsOn = false;
                }
                else
                {
                    await startAsync();
                    IsOn = true;
                }
            }
            catch (Exception ex)
            {
                // 复用迁移前的文案口径；按钮状态保持原样，用户可以再点一次重试
                await dialogs.ShowErrorAsync(ex, stopping ? "FTP 服务关闭失败" : "FTP 服务启动失败");
            }
        }

        /// <summary>
        /// 把轨迹复制到下载目录。<paramref name="saveAsync"/> 返回目标目录，用于成功提示。
        /// </summary>
        public async Task SaveTracksToDownloadsAsync(Func<Task<string>> saveAsync)
        {
            if (saveAsync == null)
            {
                throw new ArgumentNullException(nameof(saveAsync));
            }

            using (loading.Begin("正在保存"))
            {
                try
                {
                    string path = await saveAsync();
                    await notifications.ShowAsync(string.IsNullOrWhiteSpace(path) ? "已保存" : $"已保存到{path}");
                }
                catch (Exception ex)
                {
                    await dialogs.ShowErrorAsync(ex, "保存失败");
                }
            }
        }
    }
}
