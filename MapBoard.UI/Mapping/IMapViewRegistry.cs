using System;
using System.Collections.Generic;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 当前进程内打开了哪些地图视图。
    /// 原来各视图用 <c>static List</c> 互相登记、只增不减，窗口关掉后视图连同 ArcGIS 原生资源一起被钉住；
    /// 改成可注入的注册表后，视图卸载时能主动摘除，也便于单测直接断言“卸载后列表为空”。
    /// </summary>
    public interface IMapViewRegistry
    {
        /// <summary>
        /// 当前仍活着的地图视图快照（已卸载的不会出现在里面）
        /// </summary>
        IReadOnlyList<IMapBoardGeoView> Views { get; }

        /// <summary>
        /// 登记一个视图。重复登记同一实例是幂等的。
        /// </summary>
        void Register(IMapBoardGeoView view);

        /// <summary>
        /// 摘除一个视图。摘除不存在的实例是安全的。
        /// </summary>
        void Unregister(IMapBoardGeoView view);
    }
}
