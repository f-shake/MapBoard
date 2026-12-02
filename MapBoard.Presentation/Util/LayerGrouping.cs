using MapBoard.Mapping.Model;
using System;
using System.Collections.Generic;
using System.Linq;

namespace MapBoard.Presentation.Util
{
    /// <summary>
    /// 一个图层的分组。
    /// </summary>
    /// <remarks>
    /// B10.1 把分组计算从安卓端的 ViewModel 提到共享层：原先它是手写 INPC 的 ViewModel 方法，
    /// 既没法单测，又被空 catch 包着；挪到这里以后，分组规则（默认组在前、组名去重、三态可见性）
    /// 可以脱离界面验证。
    ///
    /// 用泛型而不是直接绑 <see cref="IMapLayerInfo"/>，是为了单测能拿一个两字段的假对象来跑，
    /// 不必为了造一个真图层去建 ArcGIS 对象。
    /// </remarks>
    public sealed class LayerGroup<T>
    {
        public LayerGroup(string name, bool isDefault, bool? visible, IReadOnlyList<T> layers)
        {
            Name = name ?? throw new ArgumentNullException(nameof(name));
            IsDefault = isDefault;
            Visible = visible;
            Layers = layers ?? throw new ArgumentNullException(nameof(layers));
        }

        /// <summary>
        /// 组名。未分组图层所在的组用 <see cref="LayerGrouping.DefaultGroupName"/>。
        /// </summary>
        public string Name { get; }

        /// <summary>
        /// 是否是“未分组图层”所在的默认组。
        /// </summary>
        public bool IsDefault { get; }

        /// <summary>
        /// 组内可见性：true 全可见、false 全不可见、null 表示部分可见。
        /// </summary>
        public bool? Visible { get; }

        /// <summary>
        /// 组内图层，顺序与传入顺序一致。
        /// </summary>
        public IReadOnlyList<T> Layers { get; }
    }

    /// <summary>
    /// 图层分组的纯计算。
    /// </summary>
    public static class LayerGrouping
    {
        /// <summary>
        /// 未分组图层所在组的显示名。
        /// </summary>
        public const string DefaultGroupName = "（无）";

        /// <summary>
        /// 按图层自身的 <c>Group</c> 与 <c>LayerVisible</c> 分组。
        /// </summary>
        public static IReadOnlyList<LayerGroup<IMapLayerInfo>> Build(IEnumerable<IMapLayerInfo> layers)
        {
            return Build(layers, p => p.Group, p => p.LayerVisible);
        }

        /// <summary>
        /// 通用分组：默认组排最前，其余组按首次出现顺序排列。
        /// </summary>
        public static IReadOnlyList<LayerGroup<T>> Build<T>(
            IEnumerable<T> layers,
            Func<T, string> groupSelector,
            Func<T, bool> visibleSelector)
        {
            if (layers is null)
            {
                throw new ArgumentNullException(nameof(layers));
            }

            if (groupSelector is null)
            {
                throw new ArgumentNullException(nameof(groupSelector));
            }

            if (visibleSelector is null)
            {
                throw new ArgumentNullException(nameof(visibleSelector));
            }

            var all = layers.ToList();
            var groups = new List<LayerGroup<T>>();
            if (all.Count == 0)
            {
                return groups;
            }

            var ungrouped = all.Where(p => string.IsNullOrEmpty(groupSelector(p))).ToList();
            if (ungrouped.Count > 0)
            {
                groups.Add(new LayerGroup<T>(DefaultGroupName, true, GetVisible(ungrouped, visibleSelector), ungrouped));
            }

            foreach (var group in all
                .Where(p => !string.IsNullOrEmpty(groupSelector(p)))
                .GroupBy(groupSelector))
            {
                var members = group.ToList();
                groups.Add(new LayerGroup<T>(group.Key, false, GetVisible(members, visibleSelector), members));
            }

            return groups;
        }

        /// <summary>
        /// 组内可见性三态：全可见为 true，全不可见为 false，混合为 null。
        /// </summary>
        public static bool? GetVisible<T>(IEnumerable<T> layers, Func<T, bool> visibleSelector)
        {
            if (layers is null)
            {
                throw new ArgumentNullException(nameof(layers));
            }

            if (visibleSelector is null)
            {
                throw new ArgumentNullException(nameof(visibleSelector));
            }

            var all = layers.ToList();
            if (all.Count == 0)
            {
                return false;
            }

            var visibleCount = all.Count(visibleSelector);
            if (visibleCount == 0)
            {
                return false;
            }

            return visibleCount == all.Count ? true : null;
        }
    }
}
