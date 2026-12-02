using CommunityToolkit.Mvvm.ComponentModel;
using System;
using System.Drawing;

namespace MapBoard.Model
{
    /// <summary>
    /// 标注信息
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody，改由 <see cref="ObservableObject.SetProperty{T}"/> 显式通知。
    /// </remarks>
    public class LabelInfo : ClampedObservableObject, ICloneable
    {
        private bool allowOverlap;
        private bool allowRepeat;
        private Color backgroundColor = Color.Transparent;
        private bool bold;
        private int deconflictionStrategy = 1;
        private string expression;
        private Color fontColor = Color.Black;
        private string fontFamily;
        private double fontSize = 10;
        private Color haloColor = Color.FromArgb(255, 248, 220);
        private double haloWidth = 1.5;
        private bool italic;
        private int layout = 0;
        private double minScale = 0;
        private Color outlineColor = Color.Transparent;
        private double outlineWidth = 0;
        private int repeatDistance = 100;
        private string whereClause = "";
        private bool useRawJson;
        private string rawJson;

        /// <summary>
        /// 允许重叠
        /// </summary>
        public bool AllowOverlap
        {
            get => allowOverlap;
            set => SetProperty(ref allowOverlap, value);
        }

        /// <summary>
        /// 允许重复
        /// </summary>
        public bool AllowRepeat
        {
            get => allowRepeat;
            set => SetProperty(ref allowRepeat, value);
        }

        /// <summary>
        /// 背景颜色
        /// </summary>
        public Color BackgroundColor
        {
            get => backgroundColor;
            set => SetProperty(ref backgroundColor, value);
        }

        /// <summary>
        /// 是否加粗
        /// </summary>
        public bool Bold
        {
            get => bold;
            set => SetProperty(ref bold, value);
        }

        /// <summary>
        /// 碰撞策略（LabelDeconflictionStrategy）
        /// </summary>
        public int DeconflictionStrategy
        {
            get => deconflictionStrategy;
            set => SetProperty(ref deconflictionStrategy, value);
        }

        /// <summary>
        /// 表达式
        /// </summary>
        public string Expression
        {
            get => expression;
            set => SetProperty(ref expression, value);
        }

        /// <summary>
        /// 字体颜色
        /// </summary>
        public Color FontColor
        {
            get => fontColor;
            set => SetProperty(ref fontColor, value);
        }

        /// <summary>
        /// 字体类型
        /// </summary>
        public string FontFamily
        {
            get => fontFamily;
            set => SetProperty(ref fontFamily, value);
        }

        /// <summary>
        /// 字体大小
        /// </summary>
        public double FontSize
        {
            get => fontSize;
            set => SetProperty(ref fontSize, value);
        }

        /// <summary>
        /// 边框颜色
        /// </summary>
        public Color HaloColor
        {
            get => haloColor;
            set => SetProperty(ref haloColor, value);
        }

        /// <summary>
        /// 边框粗细
        /// </summary>
        public double HaloWidth
        {
            get => haloWidth;
            set => SetProperty(ref haloWidth, value);
        }

        /// <summary>
        /// 是否斜体
        /// </summary>
        public bool Italic
        {
            get => italic;
            set => SetProperty(ref italic, value);
        }

        /// <summary>
        /// 布局类型（LabelTextLayout）
        /// </summary>
        public int Layout
        {
            get => layout;
            set => SetProperty(ref layout, value);
        }

        /// <summary>
        /// 最小缩放等级
        /// </summary>
        public double MinScale
        {
            get => minScale;
            set => SetClampedProperty(ref minScale, value, value >= 0 ? value : 0);
        }

        /// <summary>
        /// 外边框颜色
        /// </summary>
        public Color OutlineColor
        {
            get => outlineColor;
            set => SetProperty(ref outlineColor, value);
        }

        /// <summary>
        /// 外边框粗细
        /// </summary>
        public double OutlineWidth
        {
            get => outlineWidth;
            set => SetProperty(ref outlineWidth, value);
        }

        /// <summary>
        /// 重复距离
        /// </summary>
        public int RepeatDistance
        {
            get => repeatDistance;
            set => SetProperty(ref repeatDistance, value);
        }

        /// <summary>
        /// 筛选表达式
        /// </summary>
        public string WhereClause
        {
            get => whereClause;
            set => SetProperty(ref whereClause, value);
        }

        /// <summary>
        /// 使用RawJson属性作为标注属性，其他属性全部失效。
        /// </summary>
        public bool UseRawJson
        {
            get => useRawJson;
            set => SetProperty(ref useRawJson, value);
        }

        /// <summary>
        /// LabelDefinition.ToJson/FromJson的原始Json字符串。
        /// </summary>
        public string RawJson
        {
            get => rawJson;
            set => SetProperty(ref rawJson, value);
        }

        public object Clone()
        {
            return MemberwiseClone() as LabelInfo;
        }
    }
}

