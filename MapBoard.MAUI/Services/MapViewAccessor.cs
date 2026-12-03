using MapBoard.Mapping;
using System;

namespace MapBoard.Services
{
    /// <summary>
    /// 当前活动地图视图的访问点。
    /// </summary>
    /// <remarks>
    /// 用来替掉地图视图的静态“当前实例”：安卓端只有一个地图视图，由地图页在创建时登记进来，
    /// 平台服务（前台轨迹服务、主 Activity、退出保存）从容器拿到它，不再访问静态实例表。
    /// 只暴露地图控件本身，业务操作仍然走各自的专用服务。
    /// </remarks>
    public interface IMapViewAccessor
    {
        /// <summary>
        /// 当前地图视图；地图页还没建好时为 null。
        /// </summary>
        MainMapView Active { get; }

        /// <summary>
        /// 地图视图被登记时触发（页面重建、Activity 重建后重新登记）。
        /// </summary>
        event EventHandler ActiveChanged;

        /// <summary>
        /// 地图页创建/销毁地图视图时登记。
        /// </summary>
        void Set(MainMapView view);
    }

    /// <summary>
    /// <see cref="IMapViewAccessor"/> 的默认实现：只保存一个引用。
    /// </summary>
    public sealed class MapViewAccessor : IMapViewAccessor
    {
        /// <inheritdoc />
        public MainMapView Active { get; private set; }

        /// <inheritdoc />
        public event EventHandler ActiveChanged;

        /// <inheritdoc />
        public void Set(MainMapView view)
        {
            Active = view;
            ActiveChanged?.Invoke(this, EventArgs.Empty);
        }
    }
}
