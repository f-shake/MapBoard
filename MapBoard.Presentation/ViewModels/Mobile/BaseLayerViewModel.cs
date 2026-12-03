using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 底图面板：底图列表、增删改的校验与设置落盘。
    /// </summary>
    /// <remarks>
    /// 真正创建/替换 ArcGIS 底图对象的调用必须在视图里（那是平台地图控件内部），
    /// 但“先校验什么、出错提示什么、什么时候保存设置”属于业务规则，全部留在本类。
    /// 两边用 <see cref="Func{T,TResult}"/> 回调连接：ViewModel 决定做什么，视图只执行那一步地图操作。
    /// </remarks>
    public sealed class BaseLayerViewModel : MobileViewModelBase
    {
        private readonly IMobileSettingsService settings;

        private readonly IDialogService dialogs;

        private readonly ILoadingService loading;

        public BaseLayerViewModel(IMobileSettingsService settings, IDialogService dialogs, ILoadingService loading)
        {
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
            this.dialogs = dialogs ?? throw new ArgumentNullException(nameof(dialogs));
            this.loading = loading ?? throw new ArgumentNullException(nameof(loading));
            Settings = settings;
            BaseLayers = new ObservableCollection<BaseLayerInfo>(settings.BaseLayers ?? new List<BaseLayerInfo>());
        }

        /// <summary>
        /// 面板里显示的底图列表。控件直接绑定它（含增删），落盘统一走 <see cref="Save"/>。
        /// </summary>
        public ObservableCollection<BaseLayerInfo> BaseLayers { get; }

        /// <summary>
        /// 单条底图的操作表项。下标与 <see cref="HandleLayerActionAsync"/> 的约定一致：
        /// 0 = 删除，1 = 修改。
        /// </summary>
        public IReadOnlyList<string> LayerActionOptions { get; } = new[] { "删除", "修改" };

        /// <summary>
        /// 从设置重新读取底图列表。面板打开时调用：地图加载期间可能向设置里追加了默认底图，
        /// 而本对象是启动期创建的，构造时复制的那份不会跟着变。
        /// </summary>
        public void ReloadFromSettings()
        {
            BaseLayers.Clear();
            if (settings.BaseLayers == null)
            {
                return;
            }
            foreach (BaseLayerInfo layer in settings.BaseLayers)
            {
                BaseLayers.Add(layer);
            }
        }

        /// <summary>
        /// 把当前列表写回设置并立即落盘。面板关闭时调用。
        /// </summary>
        public void Save()
        {
            settings.BaseLayers = new List<BaseLayerInfo>(BaseLayers);
            settings.Save();
        }

        /// <summary>
        /// 校验对话框里输入的名称和地址。返回 null 表示通过，否则是显示在对话框里的原因。
        /// </summary>
        /// <param name="name">新名称。</param>
        /// <param name="url">新地址。</param>
        /// <param name="modifying">正在修改的底图；新增时传 null。</param>
        public string ValidateBaseLayer(string name, string url, BaseLayerInfo modifying)
        {
            if (string.IsNullOrEmpty(name) || string.IsNullOrEmpty(url))
            {
                return "名称和地址都必须填写";
            }

            if (BaseLayers.Any(p => p.Name == name) && (modifying is null || modifying.Name != name))
            {
                return "该名称的底图已存在";
            }

            return null;
        }

        /// <summary>
        /// 新增一条底图。<paramref name="applyToMap"/> 负责把它加进地图的底图集合，
        /// 失败时由本方法提示错误；成功后才进列表并落盘，避免地图上没加成功、列表里却留下一条。
        /// </summary>
        public async Task AddBaseLayerAsync(string name, string url, Func<BaseLayerInfo, Task> applyToMap)
        {
            if (applyToMap == null)
            {
                throw new ArgumentNullException(nameof(applyToMap));
            }

            BaseLayerInfo baseLayer = new(BaseLayerType.WebTiledLayer, url)
            {
                Name = name,
            };

            using (loading.Begin("正在添加底图"))
            {
                try
                {
                    await applyToMap(baseLayer);
                    BaseLayers.Insert(0, baseLayer);
                    Save();
                }
                catch (Exception ex)
                {
                    await dialogs.ShowErrorAsync(ex, "添加失败");
                }
            }
        }

        /// <summary>
        /// 修改一条底图。先按修改前的列表落盘（与迁移前一致），再把新值交给视图替换地图里的底图。
        /// </summary>
        public async Task ModifyBaseLayerAsync(BaseLayerInfo baseLayer, string name, string url, Func<BaseLayerInfo, Task> applyToMap)
        {
            if (baseLayer == null)
            {
                throw new ArgumentNullException(nameof(baseLayer));
            }

            if (applyToMap == null)
            {
                throw new ArgumentNullException(nameof(applyToMap));
            }

            using (loading.Begin("正在修改底图"))
            {
                try
                {
                    Save();
                    baseLayer.Name = name;
                    baseLayer.Path = url;
                    await applyToMap(baseLayer);
                }
                catch (Exception ex)
                {
                    await dialogs.ShowErrorAsync(ex, "修改失败");
                }
            }
        }

        /// <summary>
        /// 删除一条底图。<paramref name="removeFromMap"/> 负责把它从地图的底图集合里摘掉。
        /// </summary>
        public async Task RemoveBaseLayerAsync(BaseLayerInfo baseLayer, Action<BaseLayerInfo> removeFromMap)
        {
            if (baseLayer == null)
            {
                return;
            }

            try
            {
                removeFromMap?.Invoke(baseLayer);
                BaseLayers.Remove(baseLayer);
                Save();
            }
            catch (Exception ex)
            {
                await dialogs.ShowErrorAsync(ex, "删除失败");
            }
        }

        /// <summary>
        /// 弹底图操作表并执行用户选中的动作。
        /// </summary>
        /// <param name="baseLayer">被点的底图。</param>
        /// <param name="modifyAsync">用户选“修改”时调用，用来打开视图自己的输入对话框。</param>
        /// <param name="removeFromMap">用户选“删除”时，视图用它把底图从地图上摘掉。</param>
        public async Task HandleLayerActionAsync(
            BaseLayerInfo baseLayer,
            Func<Task> modifyAsync,
            Action<BaseLayerInfo> removeFromMap)
        {
            if (baseLayer == null)
            {
                return;
            }

            int index = await dialogs.ShowActionSheetAsync("底图操作", LayerActionOptions);
            switch (index)
            {
                case 0:
                    await RemoveBaseLayerAsync(baseLayer, removeFromMap);
                    break;
                case 1:
                    if (modifyAsync != null)
                    {
                        await modifyAsync();
                    }
                    break;
                default:
                    break;
            }
        }

        /// <summary>
        /// 询问并清空底图缓存。<paramref name="clearCacheAsync"/> 是实际的清库动作（在视图侧调用 Core）。
        /// </summary>
        public async Task ClearCacheAsync(Func<Task> clearCacheAsync)
        {
            if (clearCacheAsync == null)
            {
                throw new ArgumentNullException(nameof(clearCacheAsync));
            }

            if (!await dialogs.ShowYesNoAsync("清除缓存", "是否清除所有底图缓存？"))
            {
                return;
            }

            using (loading.Begin("正在清除缓存"))
            {
                try
                {
                    await clearCacheAsync();
                    await dialogs.ShowInfoAsync("清除缓存", "缓存已清空");
                }
                catch (Exception ex)
                {
                    await dialogs.ShowErrorAsync(ex, "清除缓存失败");
                }
            }
        }
    }
}
