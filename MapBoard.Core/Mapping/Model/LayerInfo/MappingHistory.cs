using System.Collections.ObjectModel;

namespace MapBoard.Mapping.Model
{
    /// <summary>
    /// 操作历史的维护规则：撤销本身不写历史、最多保留若干条。
    /// 抽成静态类是为了能在不依赖 Esri 图层的单元测试里直接覆盖。
    /// </summary>
    public static class MappingHistory
    {
        /// <summary>
        /// 最多保留的历史条数
        /// </summary>
        public const int MaxCount = 20;

        /// <summary>
        /// 把一条变更记录加入历史。
        /// 来源为撤销时直接忽略（否则撤销会再产生新历史，越撤销越长）；
        /// 超出上限时丢弃最旧的记录。
        /// </summary>
        public static void Add(ObservableCollection<FeaturesChangedEventArgs> histories, FeaturesChangedEventArgs args)
        {
            if (histories == null || args == null || args.Source == FeaturesChangedSource.Undo)
            {
                return;
            }
            histories.Add(args);
            while (histories.Count > MaxCount)
            {
                histories.RemoveAt(0);
            }
        }
    }
}