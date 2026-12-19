using Esri.ArcGISRuntime.Geometry;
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
    /// 创建/编辑本地矢量图层。字段表与校验在这里；
    /// 控件树的只读设置与单选按钮读取留给 View。
    /// </summary>
    public class CreateLayerViewModel : AddLayerViewModelBase
    {
        private readonly MapLayerCollection layers;
        private readonly ILoggerAdapter logger;

        private string layerSourceName;
        private GeometryType geometryType;

        public CreateLayerViewModel(
            MapLayerCollection layers,
            IMapLayerInfo editLayer,
            ILoggerAdapter logger)
        {
            this.layers = layers ?? throw new ArgumentNullException(nameof(layers));
            this.logger = logger;

            Fields.CollectionChanged += (s, e) =>
            {
                OnPropertyChanged(nameof(CanAddCreateTimeField));
                OnPropertyChanged(nameof(CanAddModifiedTimeField));
            };

            if (editLayer != null)
            {
                EditLayer = editLayer;
                LayerName = editLayer.Name;
                LayerSourceName = editLayer.SourceName;
                geometryType = editLayer.GeometryType;
                foreach (FieldInfo field in editLayer.Fields)
                {
                    Fields.Add(field.Clone() as FieldInfo);
                }
            }
            else
            {
                LayerName = "新图层 - " + DateTime.Now.ToString("yyyyMMdd_HHmmss");
            }
        }

        /// <summary>
        /// 正在编辑的已有图层；创建新图层时为 null。
        /// </summary>
        public IMapLayerInfo EditLayer { get; }

        /// <summary>
        /// 是否在编辑已有图层。
        /// </summary>
        public bool IsEdit => EditLayer != null;

        /// <summary>
        /// 图层数据源名（编辑时显示）。
        /// </summary>
        public string LayerSourceName
        {
            get => layerSourceName;
            set => SetProperty(ref layerSourceName, value);
        }

        /// <summary>
        /// 新图层的几何类型。View 从四个单选按钮读出后写入。
        /// </summary>
        public GeometryType GeometryType
        {
            get => geometryType;
            set => SetProperty(ref geometryType, value);
        }

        /// <summary>
        /// 字段表。
        /// </summary>
        public ObservableCollection<FieldInfo> Fields { get; } = new ObservableCollection<FieldInfo>();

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
            Fields.Add(new FieldInfo());
        }

        /// <summary>
        /// 增加创建时间字段。
        /// </summary>
        public void AddCreateTimeField()
        {
            if (!Fields.Any(p => p.Name == Parameters.CreateTimeFieldName))
            {
                Fields.Add(FieldExtension.CreateTimeField);
            }
        }

        /// <summary>
        /// 增加修改时间字段。
        /// </summary>
        public void AddModifiedTimeField()
        {
            if (!Fields.Any(p => p.Name == Parameters.ModifiedTimeFieldName))
            {
                Fields.Add(FieldExtension.ModifiedTimeField);
            }
        }

        /// <summary>
        /// 校验字段名与显示名：不能为空、不能重复。返回 false 时主按钮应禁用。
        /// </summary>
        public bool ValidateFields()
        {
            HashSet<string> names = new HashSet<string>();
            HashSet<string> displayNames = new HashSet<string>();
            foreach (FieldInfo field in Fields)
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
        /// 提交：编辑时改写图层字段，创建时建表并加入图层集合。
        /// 返回 false 表示失败，原因已写入 <see cref="AddLayerViewModelBase.Message"/>。
        /// </summary>
        public async Task<bool> CommitAsync()
        {
            if (EditLayer != null)
            {
                if (string.IsNullOrWhiteSpace(LayerName))
                {
                    Message = "图层名不能为空";
                    return false;
                }
                if (!string.Equals(LayerName, EditLayer.Name, StringComparison.Ordinal))
                {
                    if (layers.Any(p => p.Name == LayerName))
                    {
                        Message = "该名称的文件已存在";
                        return false;
                    }
                    EditLayer.Name = LayerName;
                }
                EditLayer.Fields = Fields.ToArray();
                return true;
            }

            List<FieldInfo> fields = Fields
                .Where(p => p.Name.Length > 0 && p.DisplayName.Length > 0)
                .ToList();
            try
            {
                await LayerUtility.CreateLayerAsync(GeometryType, layers, name: LayerName, fields: fields);
                return true;
            }
            catch (Exception ex)
            {
                logger?.Error("创建图层失败", ex);
                Message = "创建图层失败：" + ex.Message;
                return false;
            }
        }
    }
}
