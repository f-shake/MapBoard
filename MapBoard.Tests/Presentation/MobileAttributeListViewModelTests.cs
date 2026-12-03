using MapBoard.Presentation.ViewModels.Mobile;
using System;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="AttributeListViewModel"/> 的契约测试：只覆盖参数守卫。
    /// </summary>
    /// <remarks>
    /// 这个 VM 的其余分支客观上无法在没有真实 Esri 要素的情况下构造：
    /// 三种模式（新建/编辑/只读）都要在构造期把 <c>Feature</c> 读进属性集合（新建模式也仍要求非空要素），
    /// 而 <c>Esri.ArcGISRuntime.Data.Feature</c> 只有内部构造函数，测试工程里造不出来；
    /// <see cref="AttributeListViewModel.Apply"/> 还要把值写回要素。
    /// 按 B11 测试口径不引入真实地理数据库，这部分由安卓真机手测覆盖，不用反射硬造。
    /// </remarks>
    public class MobileAttributeListViewModelTests
    {
        private static MobileFakeLayer CreateLayer()
        {
            return new MobileFakeLayer();
        }

        [Fact]
        public void Constructor_NullLayer_Throws()
        {
            Assert.Throws<ArgumentNullException>(() => new AttributeListViewModel(
                null, null, AttributeListMode.Create));
        }

        [Fact]
        public void Constructor_NullFeature_Throws()
        {
            Assert.Throws<ArgumentNullException>(() => new AttributeListViewModel(
                CreateLayer(), null, AttributeListMode.Create));
        }

        [Fact]
        public void Constructor_NullFeatureCheckedBeforeMode_ThrowsArgumentNull()
        {
            // 参数守卫顺序：要素非空检查在模式校验之前，非法模式也先报 ArgumentNullException
            Assert.Throws<ArgumentNullException>(() => new AttributeListViewModel(
                CreateLayer(), null, (AttributeListMode)99));
        }
    }
}
