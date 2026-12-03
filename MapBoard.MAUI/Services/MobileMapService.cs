using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="IMobileMapService"/> 的安卓实现：把调用转发到当前地图视图。
    /// </summary>
    /// <remarks>
    /// 地图视图由地图页登记到 <see cref="IMapViewAccessor"/>，这里跟着它的“登记变化”重新挂状态事件，
    /// 这样 Activity 重建、页面重建都不会留下悬空订阅。
    /// </remarks>
    public sealed class MobileMapService : IMobileMapService
    {
        private readonly IMapViewAccessor accessor;

        private MainMapView attachedView;

        public MobileMapService(IMapViewAccessor accessor)
        {
            this.accessor = accessor ?? throw new ArgumentNullException(nameof(accessor));
            accessor.ActiveChanged += Accessor_ActiveChanged;
            AttachCurrent();
        }

        /// <inheritdoc />
        public event EventHandler StatusChanged;

        /// <inheritdoc />
        public MapViewStatus Status => accessor.Active?.CurrentStatus ?? MapViewStatus.Ready;

        /// <inheritdoc />
        public bool IsLoaded => accessor.Active?.IsLoaded == true;

        /// <inheritdoc />
        public IReadOnlyList<IMapLayerInfo> VisibleLayers
        {
            get
            {
                MapLayerCollection layers = accessor.Active?.Layers;
                if (layers == null)
                {
                    return Array.Empty<IMapLayerInfo>();
                }
                return layers.OfType<IMapLayerInfo>().Where(p => p.LayerVisible).ToList();
            }
        }

        /// <inheritdoc />
        public Task ZoomToGeometryAsync(Geometry geometry)
        {
            MainMapView map = RequireMap();
            return map.ZoomToGeometryAsync(geometry);
        }

        /// <inheritdoc />
        public void StartMeasureLength()
        {
            RequireMap().Editor.StartMeasureLength();
        }

        /// <inheritdoc />
        public void StartMeasureArea()
        {
            RequireMap().Editor.StartMeasureArea();
        }

        /// <inheritdoc />
        public void ClearSelection()
        {
            accessor.Active?.ClearSelection();
        }

        /// <inheritdoc />
        public Task InitializeLocationDisplayAsync()
        {
            return RequireMap().InitializeLocationDisplayAsync();
        }

        private void Accessor_ActiveChanged(object sender, EventArgs e)
        {
            AttachCurrent();
        }

        private void AttachCurrent()
        {
            MainMapView view = accessor.Active;
            if (attachedView == view)
            {
                return;
            }
            if (attachedView != null)
            {
                attachedView.MapViewStatusChanged -= View_MapViewStatusChanged;
            }
            attachedView = view;
            if (attachedView != null)
            {
                attachedView.MapViewStatusChanged += View_MapViewStatusChanged;
            }
            StatusChanged?.Invoke(this, EventArgs.Empty);
        }

        private void View_MapViewStatusChanged(object sender, EventArgs e)
        {
            StatusChanged?.Invoke(this, EventArgs.Empty);
        }

        private MainMapView RequireMap()
        {
            return accessor.Active
                ?? throw new InvalidOperationException("地图尚未就绪，无法执行该操作");
        }
    }
}
