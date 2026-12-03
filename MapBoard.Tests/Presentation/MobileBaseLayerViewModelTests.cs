using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="BaseLayerViewModel"/> 的契约测试：底图列表初值、名称/地址校验、
    /// 增删改的成功与失败路径、操作表分发、清缓存确认与设置落盘。
    /// </summary>
    public class MobileBaseLayerViewModelTests
    {
        private static BaseLayerInfo CreateBaseLayer(string name, string url = "https://example.com/{z}/{x}/{y}")
        {
            return new BaseLayerInfo(BaseLayerType.WebTiledLayer, url)
            {
                Name = name,
            };
        }

        [Fact]
        public void Constructor_CopiesSettingsBaseLayersIntoObservableList()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲"), CreateBaseLayer("乙") },
            };

            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());

            Assert.Equal(2, viewModel.BaseLayers.Count);
            Assert.Equal("甲", viewModel.BaseLayers[0].Name);
            // 构造时建的是副本集合：面板里增删不该在未 Save 前改动设置集合本身
            Assert.NotSame(settings.BaseLayers, viewModel.BaseLayers);
        }

        [Fact]
        public void Constructor_WhenSettingsBaseLayersNull_StartsEmpty()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = null,
            };

            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());

            Assert.Empty(viewModel.BaseLayers);
        }

        [Fact]
        public void ReloadFromSettings_PicksUpDefaultBaseLayerAddedAfterConstruction()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo>(),
            };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());
            Assert.Empty(viewModel.BaseLayers);

            // 模拟启动期地图加载把默认底图追加进设置：ViewModel 构造时的那份副本不会自动跟着变
            settings.BaseLayers.Add(CreateBaseLayer("默认底图"));
            viewModel.ReloadFromSettings();

            Assert.Single(viewModel.BaseLayers);
            Assert.Equal("默认底图", viewModel.BaseLayers[0].Name);
        }

        [Fact]
        public void ReloadFromSettings_ReplacesUnsavedListWithCurrentSettings()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());
            viewModel.BaseLayers.Clear();

            viewModel.ReloadFromSettings();

            Assert.Single(viewModel.BaseLayers);
            Assert.Equal("甲", viewModel.BaseLayers[0].Name);
        }

        [Theory]
        [InlineData("", "https://example.com/{z}/{x}/{y}")]
        [InlineData(null, "https://example.com/{z}/{x}/{y}")]
        [InlineData("甲", "")]
        [InlineData("甲", null)]
        public void ValidateBaseLayer_EmptyNameOrUrl_ReturnsRequiredMessage(string name, string url)
        {
            BaseLayerViewModel viewModel = new BaseLayerViewModel(
                new FakeMobileSettings(), new NoopDialogService(), new FakeLoadingService());

            string message = viewModel.ValidateBaseLayer(name, url, null);

            Assert.Equal("名称和地址都必须填写", message);
        }

        [Fact]
        public void ValidateBaseLayer_DuplicateNameForNewLayer_ReturnsDuplicateMessage()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());

            string message = viewModel.ValidateBaseLayer("甲", "https://example.com/{z}/{x}/{y}", null);

            Assert.Equal("该名称的底图已存在", message);
        }

        [Fact]
        public void ValidateBaseLayer_ModifyingLayerKeepsItsOwnName_ReturnsNull()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());

            string message = viewModel.ValidateBaseLayer("甲", "https://example.com/{z}/{x}/{y}", viewModel.BaseLayers[0]);

            Assert.Null(message);
        }

        [Fact]
        public void ValidateBaseLayer_RenamingToAnotherExistingName_ReturnsDuplicateMessage()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲"), CreateBaseLayer("乙") },
            };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());

            string message = viewModel.ValidateBaseLayer("乙", "https://example.com/{z}/{x}/{y}", viewModel.BaseLayers[0]);

            Assert.Equal("该名称的底图已存在", message);
        }

        [Fact]
        public async Task AddBaseLayerAsync_Success_InsertsAtTopAndSavesSettings()
        {
            FakeMobileSettings settings = new FakeMobileSettings();
            FakeLoadingService loading = new FakeLoadingService();
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), loading);
            BaseLayerInfo applied = null;

            await viewModel.AddBaseLayerAsync("新底图", "https://example.com/{z}/{x}/{y}", layer =>
            {
                applied = layer;
                return Task.CompletedTask;
            });

            Assert.NotNull(applied);
            Assert.Equal("新底图", applied.Name);
            Assert.Single(viewModel.BaseLayers);
            Assert.Same(applied, viewModel.BaseLayers[0]);
            Assert.Equal(1, settings.SaveCount);
            Assert.Same(applied, Assert.Single(settings.BaseLayers));
            Assert.Equal(1, loading.DisposeCount);
        }

        [Fact]
        public async Task AddBaseLayerAsync_MapApplyFails_ShowsErrorAndKeepsListUnchanged()
        {
            FakeMobileSettings settings = new FakeMobileSettings();
            NoopDialogService dialogs = new NoopDialogService();
            FakeLoadingService loading = new FakeLoadingService();
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, dialogs, loading);

            await viewModel.AddBaseLayerAsync("新底图", "https://example.com/{z}/{x}/{y}",
                layer => throw new InvalidOperationException("地图添加失败"));

            Assert.Empty(viewModel.BaseLayers);
            Assert.Equal(0, settings.SaveCount);
            Assert.Contains("添加失败", dialogs.Errors);
            Assert.Equal(1, loading.DisposeCount);
        }

        [Fact]
        public async Task AddBaseLayerAsync_NullApplyCallback_Throws()
        {
            BaseLayerViewModel viewModel = new BaseLayerViewModel(
                new FakeMobileSettings(), new NoopDialogService(), new FakeLoadingService());

            await Assert.ThrowsAsync<ArgumentNullException>(
                () => viewModel.AddBaseLayerAsync("甲", "https://example.com/{z}/{x}/{y}", null));
        }

        [Fact]
        public async Task ModifyBaseLayerAsync_Success_WritesNewNameAndUrl()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());
            BaseLayerInfo target = viewModel.BaseLayers[0];
            BaseLayerInfo applied = null;

            await viewModel.ModifyBaseLayerAsync(target, "乙", "https://example.com/new/{z}/{x}/{y}", layer =>
            {
                applied = layer;
                return Task.CompletedTask;
            });

            Assert.Same(target, applied);
            Assert.Equal("乙", target.Name);
            Assert.Equal("https://example.com/new/{z}/{x}/{y}", target.Path);
            Assert.Equal(1, settings.SaveCount);
        }

        [Fact]
        public async Task ModifyBaseLayerAsync_MapApplyFails_ShowsError()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            NoopDialogService dialogs = new NoopDialogService();
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, dialogs, new FakeLoadingService());

            await viewModel.ModifyBaseLayerAsync(viewModel.BaseLayers[0], "乙", "https://example.com/new/{z}/{x}/{y}",
                layer => throw new InvalidOperationException("地图修改失败"));

            Assert.Contains("修改失败", dialogs.Errors);
        }

        [Fact]
        public async Task ModifyBaseLayerAsync_NullArguments_Throw()
        {
            BaseLayerViewModel viewModel = new BaseLayerViewModel(
                new FakeMobileSettings(), new NoopDialogService(), new FakeLoadingService());

            await Assert.ThrowsAsync<ArgumentNullException>(
                () => viewModel.ModifyBaseLayerAsync(null, "甲", "https://example.com/{z}/{x}/{y}", _ => Task.CompletedTask));
            await Assert.ThrowsAsync<ArgumentNullException>(
                () => viewModel.ModifyBaseLayerAsync(CreateBaseLayer("甲"), "甲", "https://example.com/{z}/{x}/{y}", null));
        }

        [Fact]
        public async Task RemoveBaseLayerAsync_Success_RemovesFromMapAndListAndSaves()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());
            BaseLayerInfo target = viewModel.BaseLayers[0];
            BaseLayerInfo removedFromMap = null;

            await viewModel.RemoveBaseLayerAsync(target, layer => removedFromMap = layer);

            Assert.Same(target, removedFromMap);
            Assert.Empty(viewModel.BaseLayers);
            Assert.Equal(1, settings.SaveCount);
            Assert.Empty(settings.BaseLayers);
        }

        [Fact]
        public async Task RemoveBaseLayerAsync_NullLayer_DoesNothing()
        {
            FakeMobileSettings settings = new FakeMobileSettings();
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());

            await viewModel.RemoveBaseLayerAsync(null, null);

            Assert.Equal(0, settings.SaveCount);
        }

        [Fact]
        public async Task RemoveBaseLayerAsync_MapRemovalFails_ShowsErrorAndKeepsItem()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            NoopDialogService dialogs = new NoopDialogService();
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, dialogs, new FakeLoadingService());

            await viewModel.RemoveBaseLayerAsync(viewModel.BaseLayers[0],
                _ => throw new InvalidOperationException("地图移除失败"));

            Assert.Single(viewModel.BaseLayers);
            Assert.Contains("删除失败", dialogs.Errors);
        }

        [Fact]
        public async Task HandleLayerActionAsync_DeleteSelection_RemovesLayer()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            NoopDialogService dialogs = new NoopDialogService { ActionSheetResult = 0 };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, dialogs, new FakeLoadingService());
            bool modified = false;
            BaseLayerInfo removed = null;

            await viewModel.HandleLayerActionAsync(viewModel.BaseLayers[0], () =>
            {
                modified = true;
                return Task.CompletedTask;
            }, layer => removed = layer);

            Assert.Equal(new[] { "删除", "修改" }, dialogs.LastActionSheetOptions);
            Assert.NotNull(removed);
            Assert.False(modified);
            Assert.Empty(viewModel.BaseLayers);
        }

        [Fact]
        public async Task HandleLayerActionAsync_ModifySelection_InvokesModifyCallbackOnly()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            NoopDialogService dialogs = new NoopDialogService { ActionSheetResult = 1 };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, dialogs, new FakeLoadingService());
            bool modified = false;
            BaseLayerInfo removed = null;

            await viewModel.HandleLayerActionAsync(viewModel.BaseLayers[0], () =>
            {
                modified = true;
                return Task.CompletedTask;
            }, layer => removed = layer);

            Assert.True(modified);
            Assert.Null(removed);
            Assert.Single(viewModel.BaseLayers);
        }

        [Fact]
        public async Task HandleLayerActionAsync_Cancel_DoesNothing()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                BaseLayers = new List<BaseLayerInfo> { CreateBaseLayer("甲") },
            };
            NoopDialogService dialogs = new NoopDialogService { ActionSheetResult = -1 };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, dialogs, new FakeLoadingService());
            bool modified = false;

            await viewModel.HandleLayerActionAsync(viewModel.BaseLayers[0], () =>
            {
                modified = true;
                return Task.CompletedTask;
            }, null);

            Assert.False(modified);
            Assert.Single(viewModel.BaseLayers);
        }

        [Fact]
        public async Task HandleLayerActionAsync_NullLayer_DoesNotShowActionSheet()
        {
            NoopDialogService dialogs = new NoopDialogService();
            BaseLayerViewModel viewModel = new BaseLayerViewModel(new FakeMobileSettings(), dialogs, new FakeLoadingService());

            await viewModel.HandleLayerActionAsync(null, null, null);

            Assert.Equal(0, dialogs.ActionSheetCallCount);
        }

        [Fact]
        public async Task ClearCacheAsync_Declined_DoesNotInvokeClear()
        {
            NoopDialogService dialogs = new NoopDialogService { YesNoResult = false };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(new FakeMobileSettings(), dialogs, new FakeLoadingService());
            bool cleared = false;

            await viewModel.ClearCacheAsync(() =>
            {
                cleared = true;
                return Task.CompletedTask;
            });

            Assert.False(cleared);
            Assert.Empty(dialogs.Infos);
        }

        [Fact]
        public async Task ClearCacheAsync_Accepted_ClearsAndShowsInfo()
        {
            NoopDialogService dialogs = new NoopDialogService { YesNoResult = true };
            FakeLoadingService loading = new FakeLoadingService();
            BaseLayerViewModel viewModel = new BaseLayerViewModel(new FakeMobileSettings(), dialogs, loading);
            bool cleared = false;

            await viewModel.ClearCacheAsync(() =>
            {
                cleared = true;
                return Task.CompletedTask;
            });

            Assert.True(cleared);
            // NoopDialogService 只记录 ShowInfoAsync 的标题（“清除缓存”），正文“缓存已清空”不记录
            Assert.Contains("清除缓存", dialogs.Infos);
            Assert.Equal(1, loading.DisposeCount);
        }

        [Fact]
        public async Task ClearCacheAsync_Failure_ShowsError()
        {
            NoopDialogService dialogs = new NoopDialogService { YesNoResult = true };
            BaseLayerViewModel viewModel = new BaseLayerViewModel(new FakeMobileSettings(), dialogs, new FakeLoadingService());

            await viewModel.ClearCacheAsync(() => throw new InvalidOperationException("清库失败"));

            Assert.Contains("清除缓存失败", dialogs.Errors);
        }

        [Fact]
        public async Task ClearCacheAsync_NullCallback_Throws()
        {
            BaseLayerViewModel viewModel = new BaseLayerViewModel(
                new FakeMobileSettings(), new NoopDialogService(), new FakeLoadingService());

            await Assert.ThrowsAsync<ArgumentNullException>(() => viewModel.ClearCacheAsync(null));
        }

        [Fact]
        public void Save_WritesCurrentListIntoSettings()
        {
            FakeMobileSettings settings = new FakeMobileSettings();
            BaseLayerViewModel viewModel = new BaseLayerViewModel(settings, new NoopDialogService(), new FakeLoadingService());
            BaseLayerInfo layer = CreateBaseLayer("新底图");
            viewModel.BaseLayers.Add(layer);

            viewModel.Save();

            Assert.Equal(1, settings.SaveCount);
            Assert.Same(layer, Assert.Single(settings.BaseLayers));
        }
    }
}
