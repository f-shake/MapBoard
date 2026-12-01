using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping.Model;
using System;
using System.Collections.ObjectModel;
using Xunit;

namespace MapBoard.Tests.Mapping
{
    /// <summary>
    /// 操作历史的维护规则：撤销不写入历史、最多保留 MaxCount 条。
    /// </summary>
    public class MappingHistoryTests
    {
        private static FeaturesChangedEventArgs CreateEvent(FeaturesChangedSource source)
        {
            // 只填一个空集合让构造函数里的“恰好一类变更”断言成立，不需要真实的要素
            return new FeaturesChangedEventArgs(null, null, Array.Empty<Feature>(), null, source);
        }

        [Fact]
        public void Add_EditSource_AppendsRecord()
        {
            var histories = new ObservableCollection<FeaturesChangedEventArgs>();

            MappingHistory.Add(histories, CreateEvent(FeaturesChangedSource.Edit));

            Assert.Single(histories);
        }

        [Fact]
        public void Add_UndoSource_IsIgnored()
        {
            var histories = new ObservableCollection<FeaturesChangedEventArgs>();

            MappingHistory.Add(histories, CreateEvent(FeaturesChangedSource.Undo));

            Assert.Empty(histories);
        }

        [Fact]
        public void Add_ExceedsMaxCount_DropsOldest()
        {
            var histories = new ObservableCollection<FeaturesChangedEventArgs>();

            for (int i = 0; i < MappingHistory.MaxCount + 5; i++)
            {
                MappingHistory.Add(histories, CreateEvent(FeaturesChangedSource.Edit));
            }

            Assert.Equal(MappingHistory.MaxCount, histories.Count);
        }

        [Fact]
        public void Add_NullArguments_DoesNotThrow()
        {
            var histories = new ObservableCollection<FeaturesChangedEventArgs>();

            MappingHistory.Add(null, CreateEvent(FeaturesChangedSource.Edit));
            MappingHistory.Add(histories, null);
        }
    }
}
