using MapBoard.Model;
using System;
using System.Linq;

namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// 坐标转换对话框的 ViewModel。
    /// </summary>
    /// <remarks>
    /// 主要是为了中国加密坐标系而提供。其中CGCS2000与WGS84的差异约1mm，可以忽略不计，因此认为两者是相等的，不提供转换。
    /// </remarks>
    public class CoordinateTransformationViewModel : ViewModelBase
    {
        private CoordinateSystem source = CoordinateSystem.GCJ02;
        private CoordinateSystem target = CoordinateSystem.WGS84;

        /// <summary>
        /// 所有坐标系统。
        /// </summary>
        public CoordinateSystem[] CoordinateSystems { get; } = Enum.GetValues(typeof(CoordinateSystem)).Cast<CoordinateSystem>().ToArray();

        /// <summary>
        /// 源坐标系统。
        /// </summary>
        public CoordinateSystem Source
        {
            get => source;
            set
            {
                if (SetProperty(ref source, value))
                {
                    OnPropertyChanged(nameof(CanConfirm));
                }
            }
        }

        /// <summary>
        /// 目标坐标系统。
        /// </summary>
        public CoordinateSystem Target
        {
            get => target;
            set
            {
                if (SetProperty(ref target, value))
                {
                    OnPropertyChanged(nameof(CanConfirm));
                }
            }
        }

        /// <summary>
        /// 源与目标不同才允许确定。
        /// </summary>
        public bool CanConfirm => Source != Target;

        public override bool Validate()
        {
            if (!CanConfirm)
            {
                SetError("源和目标坐标系不能相同");
                return false;
            }
            ClearError();
            return true;
        }
    }
}
