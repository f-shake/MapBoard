using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Common;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 导出到新图层。字段映射与校验在这里；控件事件与主按钮的取消桥接留给 View。
    /// </summary>
    public class ExportLayerViewModel : AddLayerViewModelBase
    {
        private readonly MapLayerCollection layers;
        private readonly ILoggerAdapter logger;

        public ExportLayerViewModel(MapLayerCollection layers, IMapLayerInfo oldLayer, ILoggerAdapter logger)
        {
            this.layers = layers ?? throw new ArgumentNullException(nameof(layers));
            this.logger = logger;
            OldLayer = oldLayer ?? throw new ArgumentNullException(nameof(oldLayer));

            Fields.CollectionChanged += (s, e) =>
            {
                OnPropertyChanged(nameof(CanAddCreateTimeField));
                OnPropertyChanged(nameof(CanAddModifiedTimeField));
            };

            LayerName = oldLayer.Name;
            foreach (FieldInfo field in oldLayer.Fields)
            {
                Fields.Add(new ExportingFieldInfo(field.Name, field.DisplayName, field.Type)
                {
                    OldField = field,
                    Enable = true
                });
            }
        }

        /// <summary>
        /// 被导出的旧图层。
        /// </summary>
        public IMapLayerInfo OldLayer { get; }

        /// <summary>
        /// 字段映射表。
        /// </summary>
        public ObservableCollection<ExportingFieldInfo> Fields { get; } = new ObservableCollection<ExportingFieldInfo>();

        /// <summary>
        /// 能否增加创建时间字段。
        /// </summary>
        public bool CanAddCreateTimeField => !Fields.Any(p => p.Name == Parameters.CreateTimeFieldName);

        /// <summary>
        /// 能否增加修改时间字段。
        /// </summary>
        public bool CanAddModifiedTimeField => !Fields.Any(p => p.Name == Parameters.ModifiedTimeFieldName);

        /// <summary>
        /// 增加一个空字段。
        /// </summary>
        public void AddField()
        {
            Fields.Add(new ExportingFieldInfo { Enable = true });
        }

        /// <summary>
        /// 增加创建时间字段。
        /// </summary>
        public void AddCreateTimeField()
        {
            if (!Fields.Any(p => p.Name == Parameters.CreateTimeFieldName))
            {
                Fields.Add(new ExportingFieldInfo(Parameters.CreateTimeFieldName, "创建时间", FieldInfoType.DateTime));
            }
        }

        /// <summary>
        /// 增加修改时间字段。
        /// </summary>
        public void AddModifiedTimeField()
        {
            if (!Fields.Any(p => p.Name == Parameters.ModifiedTimeFieldName))
            {
                Fields.Add(new ExportingFieldInfo(Parameters.ModifiedTimeFieldName, "修改时间", FieldInfoType.DateTime));
            }
        }

        /// <summary>
        /// 校验字段名与显示名：不能为空、不能重复。
        /// </summary>
        public bool ValidateFields()
        {
            HashSet<string> names = new HashSet<string>();
            HashSet<string> displayNames = new HashSet<string>();
            foreach (ExportingFieldInfo field in Fields)
            {
                if (field.DisplayName.Length * field.Name.Length == 0
                    && field.Name.Length + field.DisplayName.Length > 0
                    || !displayNames.Add(field.DisplayName)
                    || !names.Add(field.Name))
                {
                    return false;
                }
            }
            return true;
        }

        /// <summary>
        /// 执行导出。返回 false 表示失败，原因已写入 <see cref="AddLayerViewModelBase.Message"/>。
        /// </summary>
        public async Task<bool> CommitAsync()
        {
            try
            {
                await LayerUtility.ExportLayerAsync(OldLayer, layers, LayerName, Fields);
                return true;
            }
            catch (Exception ex)
            {
                logger?.Error("导出图层失败", ex);
                Message = "导出图层失败：" + ex.Message;
                return false;
            }
        }
    }
}
