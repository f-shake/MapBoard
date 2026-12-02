using CommunityToolkit.Mvvm.ComponentModel;
using System;
using System.Collections.Generic;
using System.Runtime.CompilerServices;

namespace MapBoard.Model
{
    /// <summary>
    /// 带“钳制”语义的属性基类。
    /// </summary>
    /// <remarks>
    /// 通知条件刻意与迁移前的 Fody 织入保持一致：比较的是**入参**与当前值，而不是钳制后的值。
    /// 若按钳制后的值比较，双向绑定的输入框在用户填了越界值之后不会回弹——模型被钳掉、界面还显示原输入
    /// （例如在“最大比例尺”里填 -5，模型变 0，但文本框一直显示 -5）。
    /// </remarks>
    public abstract class ClampedObservableObject : ObservableObject
    {
        /// <summary>
        /// 写入一个会被钳制的值，并在需要时发出变更通知。
        /// </summary>
        /// <param name="field">后备字段</param>
        /// <param name="value">入参（未钳制）</param>
        /// <param name="clamped">钳制后的值</param>
        /// <param name="propertyName">属性名，自动取调用方</param>
        /// <returns>入参是否与旧值不同（即是否发了通知）</returns>
        protected bool SetClampedProperty<T>(ref T field, T value, T clamped, [CallerMemberName] string propertyName = null)
        {
            bool changed = !EqualityComparer<T>.Default.Equals(field, value);
            field = clamped;
            if (changed)
            {
                OnPropertyChanged(propertyName);
            }
            return changed;
        }
    }
}
