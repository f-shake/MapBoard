using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="FtpViewModel"/> 的契约测试：地址显示、开关状态、按钮文案、
    /// 启停成功/失败、保存轨迹到下载目录的提示与错误路径。
    /// </summary>
    public class MobileFtpViewModelTests
    {
        private static FtpViewModel CreateViewModel(
            NoopDialogService dialogs = null,
            FakeLoadingService loading = null,
            FakeNotificationService notifications = null)
        {
            return new FtpViewModel(dialogs ?? new NoopDialogService(), loading ?? new FakeLoadingService(), notifications ?? new FakeNotificationService());
        }

        [Fact]
        public void InitialState_IsOffAndShowsUnknownIp()
        {
            FtpViewModel viewModel = CreateViewModel();

            Assert.False(viewModel.IsOn);
            Assert.Equal("未知", viewModel.IP);
            Assert.Equal("打开FTP", viewModel.ButtonText);
            Assert.True(viewModel.IsDirectorySelectionEnabled);
        }

        [Fact]
        public void SetIpAddresses_FiltersEmptyEntriesAndJoinsMultipleAddresses()
        {
            FtpViewModel viewModel = CreateViewModel();

            viewModel.SetIpAddresses(new[] { "192.168.1.2", null, "", "192.168.1.3" });

            Assert.Equal($"192.168.1.2{Environment.NewLine}192.168.1.3", viewModel.IP);
        }

        [Fact]
        public void SetIpAddresses_AllEmpty_FallsBackToUnknown()
        {
            FtpViewModel viewModel = CreateViewModel();
            viewModel.SetIpAddresses(new[] { "192.168.1.2" });

            viewModel.SetIpAddresses(Array.Empty<string>());

            Assert.Equal("未知", viewModel.IP);
        }

        [Fact]
        public void SetIpAddresses_Null_FallsBackToUnknown()
        {
            FtpViewModel viewModel = CreateViewModel();

            viewModel.SetIpAddresses(null);

            Assert.Equal("未知", viewModel.IP);
        }

        [Fact]
        public async Task ToggleAsync_StartSuccess_SwitchesOnAndDisablesDirectorySelection()
        {
            FtpViewModel viewModel = CreateViewModel();
            int startCount = 0;
            int stopCount = 0;

            await viewModel.ToggleAsync(() =>
            {
                startCount++;
                return Task.CompletedTask;
            }, () =>
            {
                stopCount++;
                return Task.CompletedTask;
            });

            Assert.Equal(1, startCount);
            Assert.Equal(0, stopCount);
            Assert.True(viewModel.IsOn);
            Assert.Equal("关闭FTP", viewModel.ButtonText);
            Assert.False(viewModel.IsDirectorySelectionEnabled);
        }

        [Fact]
        public async Task ToggleAsync_StopSuccess_SwitchesOff()
        {
            FtpViewModel viewModel = CreateViewModel();
            await viewModel.ToggleAsync(() => Task.CompletedTask, () => Task.CompletedTask);

            await viewModel.ToggleAsync(() => Task.CompletedTask, () => Task.CompletedTask);

            Assert.False(viewModel.IsOn);
            Assert.Equal("打开FTP", viewModel.ButtonText);
            Assert.True(viewModel.IsDirectorySelectionEnabled);
        }

        [Fact]
        public async Task ToggleAsync_StartFailure_ShowsErrorAndStaysOff()
        {
            NoopDialogService dialogs = new NoopDialogService();
            FtpViewModel viewModel = CreateViewModel(dialogs);

            await viewModel.ToggleAsync(() => throw new InvalidOperationException("端口被占用"), () => Task.CompletedTask);

            Assert.False(viewModel.IsOn);
            Assert.Contains("FTP 服务启动失败", dialogs.Errors);
        }

        [Fact]
        public async Task ToggleAsync_StopFailure_ShowsErrorAndStaysOn()
        {
            NoopDialogService dialogs = new NoopDialogService();
            FtpViewModel viewModel = CreateViewModel(dialogs);
            await viewModel.ToggleAsync(() => Task.CompletedTask, () => Task.CompletedTask);

            await viewModel.ToggleAsync(() => Task.CompletedTask, () => throw new InvalidOperationException("停止失败"));

            Assert.True(viewModel.IsOn);
            Assert.Contains("FTP 服务关闭失败", dialogs.Errors);
        }

        [Fact]
        public async Task ToggleAsync_NullCallbacks_Throw()
        {
            FtpViewModel viewModel = CreateViewModel();

            await Assert.ThrowsAsync<ArgumentNullException>(() => viewModel.ToggleAsync(null, () => Task.CompletedTask));
            await Assert.ThrowsAsync<ArgumentNullException>(() => viewModel.ToggleAsync(() => Task.CompletedTask, null));
        }

        [Fact]
        public async Task ToggleAsync_StateChange_RaisesDependentPropertyNotifications()
        {
            FtpViewModel viewModel = CreateViewModel();
            List<string> changed = new List<string>();
            viewModel.PropertyChanged += (sender, e) => changed.Add(e.PropertyName);

            await viewModel.ToggleAsync(() => Task.CompletedTask, () => Task.CompletedTask);

            Assert.Contains(nameof(FtpViewModel.IsOn), changed);
            Assert.Contains(nameof(FtpViewModel.ButtonText), changed);
            Assert.Contains(nameof(FtpViewModel.IsDirectorySelectionEnabled), changed);
        }

        [Fact]
        public async Task SaveTracksToDownloadsAsync_Success_NotifiesSavedPath()
        {
            FakeNotificationService notifications = new FakeNotificationService();
            FakeLoadingService loading = new FakeLoadingService();
            FtpViewModel viewModel = CreateViewModel(loading: loading, notifications: notifications);

            await viewModel.SaveTracksToDownloadsAsync(() => Task.FromResult(@"C:\Download"));

            Assert.Contains(@"已保存到C:\Download", notifications.Messages);
            Assert.Equal(1, loading.DisposeCount);
        }

        [Fact]
        public async Task SaveTracksToDownloadsAsync_EmptyPath_NotifiesGenericSaved()
        {
            FakeNotificationService notifications = new FakeNotificationService();
            FtpViewModel viewModel = CreateViewModel(notifications: notifications);

            await viewModel.SaveTracksToDownloadsAsync(() => Task.FromResult<string>(null));

            Assert.Contains("已保存", notifications.Messages);
        }

        [Fact]
        public async Task SaveTracksToDownloadsAsync_Failure_ShowsError()
        {
            NoopDialogService dialogs = new NoopDialogService();
            FtpViewModel viewModel = CreateViewModel(dialogs);

            await viewModel.SaveTracksToDownloadsAsync(() => throw new InvalidOperationException("复制失败"));

            Assert.Contains("保存失败", dialogs.Errors);
        }

        [Fact]
        public async Task SaveTracksToDownloadsAsync_NullCallback_Throws()
        {
            FtpViewModel viewModel = CreateViewModel();

            await Assert.ThrowsAsync<ArgumentNullException>(() => viewModel.SaveTracksToDownloadsAsync(null));
        }
    }
}
