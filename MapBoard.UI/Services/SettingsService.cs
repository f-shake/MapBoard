using MapBoard.Presentation.Services;
using System.Collections.Generic;
using System.Linq;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="ISettingsService"/> 的桌面实现：包装 <see cref="Config.Instance"/>。
    /// </summary>
    public sealed class SettingsService : ISettingsService
    {
        public IList<double> BufferDistances
        {
            get => Config.Instance.BufferDistances;
            set => Config.Instance.BufferDistances = value?.ToList() ?? new List<double>();
        }

        public bool SmoothScroll => Config.Instance.SmoothScroll;

        public bool ThumbnailCompatibilityMode => Config.Instance.ThumbnailCompatibilityMode;

        public void Save()
        {
            Config.Instance.Save();
        }
    }
}
