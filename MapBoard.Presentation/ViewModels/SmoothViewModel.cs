namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// 图形平滑对话框的 ViewModel。
    /// </summary>
    public class SmoothViewModel : ViewModelBase
    {
        private int pointsPerSegment = 10;
        private int level = 1;
        private double maxDeviation = 1;
        private bool simplify = true;
        private bool deleteOldFeature = false;
        private double minSmoothAngle = 45d;

        /// <summary>
        /// 每个段新增的点数量。
        /// </summary>
        public int PointsPerSegment
        {
            get => pointsPerSegment;
            set => SetProperty(ref pointsPerSegment, value);
        }

        /// <summary>
        /// 平滑级别。
        /// </summary>
        public int Level
        {
            get => level;
            set => SetProperty(ref level, value);
        }

        /// <summary>
        /// 平滑后简化最大垂距。
        /// </summary>
        public double MaxDeviation
        {
            get => maxDeviation;
            set => SetProperty(ref maxDeviation, value);
        }

        /// <summary>
        /// 是否平滑后简化。
        /// </summary>
        public bool Simplify
        {
            get => simplify;
            set => SetProperty(ref simplify, value);
        }

        /// <summary>
        /// 是否删除原有图形。
        /// </summary>
        public bool DeleteOldFeature
        {
            get => deleteOldFeature;
            set => SetProperty(ref deleteOldFeature, value);
        }

        /// <summary>
        /// 需要平滑的最小角度。
        /// </summary>
        public double MinSmoothAngle
        {
            get => minSmoothAngle;
            set => SetProperty(ref minSmoothAngle, value);
        }

        public override bool Validate()
        {
            // 与迁移前一致：两条是并列判断，后面的文案会覆盖前面的
            bool valid = true;
            if (PointsPerSegment <= 1)
            {
                SetError("点数量过少");
                valid = false;
            }
            if (Simplify && MaxDeviation <= 0)
            {
                SetError("最小垂距不可小于等于0");
                valid = false;
            }
            if (valid)
            {
                ClearError();
            }
            return valid;
        }
    }
}
