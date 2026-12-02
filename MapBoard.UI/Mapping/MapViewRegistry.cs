using System;
using System.Collections.Generic;
using System.Linq;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 地图视图注册表（弱引用）。
    /// 用弱引用是因为它本身是进程级单例：强引用会把“视图已经从窗口树上摘掉”变成“视图永远活着”，
    /// 等于把原来的 static 列表换了个名字。
    /// </summary>
    public class MapViewRegistry : IMapViewRegistry
    {
        private readonly List<WeakReference<IMapBoardGeoView>> views = new List<WeakReference<IMapBoardGeoView>>();
        private readonly object lockObj = new object();

        /// <inheritdoc />
        public IReadOnlyList<IMapBoardGeoView> Views
        {
            get
            {
                lock (lockObj)
                {
                    PurgeDead();
                    return views.Select(p => p.TryGetTarget(out IMapBoardGeoView view) ? view : null)
                        .Where(p => p != null)
                        .ToArray();
                }
            }
        }

        /// <inheritdoc />
        public void Register(IMapBoardGeoView view)
        {
            if (view == null)
            {
                throw new ArgumentNullException(nameof(view));
            }
            lock (lockObj)
            {
                PurgeDead();
                if (!views.Any(p => p.TryGetTarget(out IMapBoardGeoView existing) && ReferenceEquals(existing, view)))
                {
                    views.Add(new WeakReference<IMapBoardGeoView>(view));
                }
            }
        }

        /// <inheritdoc />
        public void Unregister(IMapBoardGeoView view)
        {
            if (view == null)
            {
                return;
            }
            lock (lockObj)
            {
                for (int i = views.Count - 1; i >= 0; i--)
                {
                    if (!views[i].TryGetTarget(out IMapBoardGeoView existing) || ReferenceEquals(existing, view))
                    {
                        views.RemoveAt(i);
                        }
                }
            }
        }

        /// <summary>
        /// 清掉已经被回收的条目。调用方必须持有 <see cref="lockObj"/>。
        /// </summary>
        private void PurgeDead()
        {
            for (int i = views.Count - 1; i >= 0; i--)
            {
                if (!views[i].TryGetTarget(out _))
                {
                    views.RemoveAt(i);
                }
            }
        }
    }
}
