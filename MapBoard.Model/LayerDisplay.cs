using CommunityToolkit.Mvvm.ComponentModel;
using System;

namespace MapBoard.Model
{
    /// <summary>
    /// 图层显示设置
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody，改由 <see cref="ClampedObservableObject.SetClampedProperty{T}"/> 显式通知。
    /// 通知条件与 Fody 一致：比较入参与当前值，钳制后与当前值相同也会发一次，
    /// 这样双向绑定的输入框在用户填了越界值之后能回弹成钳制值。
    /// </remarks>
    public class LayerDisplay : ClampedObservableObject, ICloneable
    {
        private double maxScale = 0;
        private double minScale = 0;
        private double opacity = 1;
        private int renderingMode = 0;

        /// <summary>
        /// 最大缩放比例的倒数
        /// </summary>
        public double MaxScale
        {
            get => maxScale;
            set => SetClampedProperty(ref maxScale, value, value < 0 ? 0 : value);
        }

        /// <summary>
        /// 最小缩放比例的倒数
        /// </summary>
        public double MinScale
        {
            get => minScale;
            set => SetClampedProperty(ref minScale, value, value < 0 ? 0 : value);
        }

        /// <summary>
        /// 透明度（0-1）
        /// </summary>
        public double Opacity
        {
            get => opacity;
            set => SetClampedProperty(ref opacity, value, Math.Clamp(value, 0, 1));
        }

        /// <summary>
        /// 渲染模式，0：自动；1：静态；2：动态
        /// </summary>
        public int RenderingMode
        {
            get => renderingMode;
            set => SetClampedProperty(ref renderingMode, value, value is >= 0 and <= 2 ? value : 0);
        }

        public object Clone()
        {
            return MemberwiseClone();
        }
    }
}

