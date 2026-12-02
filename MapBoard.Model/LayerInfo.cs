using CommunityToolkit.Mvvm.ComponentModel;
using Newtonsoft.Json;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;

namespace MapBoard.Model
{
    /// <summary>
    /// 图层信息
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody，改由 <see cref="ObservableObject.SetProperty{T}"/> 显式通知。
    /// </remarks>
    [DebuggerDisplay("{Name}")]
    public class LayerInfo : ObservableObject, ICloneable, ILayerInfo
    {
        private string definitionExpression = "";
        private LayerDisplay display = new LayerDisplay();
        private FieldInfo[] fields;
        private string group;
        private LayerInteraction interaction = new LayerInteraction();
        private LabelInfo[] labels;
        private bool layerVisible = true;
        private string name;
        private UniqueValueRendererInfo renderer = new UniqueValueRendererInfo();
        private string sourceName = $"T{Guid.NewGuid():N}";

        /// <summary>
        /// 筛选表达式。设置后，根据SQL语句筛选需要显示的图形
        /// </summary>
        public string DefinitionExpression
        {
            get => definitionExpression;
            set => SetProperty(ref definitionExpression, value);
        }

        /// <summary>
        /// 显示设置
        /// </summary>
        public LayerDisplay Display
        {
            get => display;
            set => SetProperty(ref display, value);
        }

        /// <summary>
        /// 字段
        /// </summary>
        public virtual FieldInfo[] Fields
        {
            get
            {
                fields ??= [];
                return fields;
            }
            set => SetProperty(ref fields, value);
        }

        /// <summary>
        /// 所属分组名
        /// </summary>
        public string Group
        {
            get => group;
            set => SetProperty(ref group, value);
        }

        /// <summary>
        /// 交互设置
        /// </summary>
        public LayerInteraction Interaction
        {
            get => interaction;
            set => SetProperty(ref interaction, value);
        }

        /// <summary>
        /// 标签信息
        /// </summary>
        public LabelInfo[] Labels
        {
            get => labels;
            set => SetProperty(ref labels, value);
        }

        /// <summary>
        /// 图层可见性
        /// </summary>
        public virtual bool LayerVisible
        {
            get => layerVisible;
            set => SetProperty(ref layerVisible, value);
        }

        /// <summary>
        /// 图层名
        /// </summary>
        public string Name
        {
            get => name;
            set => SetProperty(ref name, value);
        }

        /// <summary>
        /// 渲染器/符号系统设置
        /// </summary>
        public UniqueValueRendererInfo Renderer
        {
            get => renderer;
            set => SetProperty(ref renderer, value);
        }

        public string SourceName
        {
            get => sourceName;
            set => SetProperty(ref sourceName, value);
        }

        protected void GenerateSourceName()
        {
            SourceName = $"T{Guid.NewGuid():N}";
        }

        /// <summary>
        /// 建立副本
        /// </summary>
        /// <returns></returns>
        public virtual object Clone()
        {
            LayerInfo layer = MemberwiseClone() as LayerInfo;
            foreach (var key in Renderer.Symbols.Keys.ToList())
            {
                layer.Renderer.Symbols[key] = Renderer.Symbols[key].Clone() as SymbolInfo;
            }
            layer.fields = fields?.Select(p => p.Clone() as FieldInfo).ToArray();
            layer.Labels = Labels?.Select(p => p.Clone() as LabelInfo).ToArray();
            return layer;
        }
    }
}
