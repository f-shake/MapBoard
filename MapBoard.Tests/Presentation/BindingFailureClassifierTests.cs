using MapBoard.Presentation.Diagnostics;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B10：绑定失败分类。验收要求 ours = 0，分类错了就会把第三方噪声算到自己头上（或反过来漏掉）。
    /// </summary>
    public class BindingFailureClassifierTests
    {
        private static BindingFailureOwner Classify(
            string message = null,
            string sourceType = null,
            string targetProperty = null,
            string xamlUri = null)
            => BindingFailureClassifier.Classify(new BindingFailureInfo("Binding", message, sourceType, targetProperty, xamlUri));

        [Theory]
        [InlineData("Views/MainPage.xaml")]
        [InlineData("Views\\EditBar.xaml")]
        [InlineData("C:/repo/MapBoard.MAUI/Views/LayerListView.xaml")]
        [InlineData("ms-appx:///MapBoard.MAUI/Views/TrackView.xaml")]
        [InlineData("App.xaml")]
        public void Classify_RepositoryXaml_IsOurs(string uri)
        {
            Assert.Equal(BindingFailureOwner.Ours, Classify(xamlUri: uri));
        }

        [Theory]
        [InlineData("C:/users/x/.nuget/packages/microsoft.maui.controls/10.0.110/lib/net10.0/Microsoft.Maui.Controls/ContentPresenter.xaml")]
        [InlineData("pack://application:,,,/UraniumUI.Material;component/Themes/Styles.xaml")]
        [InlineData("C:/repo/CommunityToolkit.Maui/Views/Popup.xaml")]
        public void Classify_ThirdPartyXaml_IsExternal(string uri)
        {
            Assert.Equal(BindingFailureOwner.External, Classify(xamlUri: uri));
        }

        [Fact]
        public void Classify_UnknownXamlPath_IsUnknown()
        {
            Assert.Equal(BindingFailureOwner.Unknown, Classify(xamlUri: "C:/temp/Some.xaml"));
        }

        [Fact]
        public void Classify_OurSourceType_IsOurs()
        {
            Assert.Equal(
                BindingFailureOwner.Ours,
                Classify(sourceType: "MapBoard.Views.LayerListView"));
        }

        [Fact]
        public void Classify_MessageMentionsOurType_IsOurs()
        {
            Assert.Equal(
                BindingFailureOwner.Ours,
                Classify(message: "'Foo' property not found on 'MapBoard.Presentation.Config', target property: 'Microsoft.Maui.Controls.Label.Text'"));
        }

        [Fact]
        public void Classify_TargetPropertyOnOurType_IsOurs()
        {
            Assert.Equal(
                BindingFailureOwner.Ours,
                Classify(targetProperty: "MapBoard.Presentation.Config.Foo"));
        }

        [Fact]
        public void Classify_ThirdPartySourceType_IsExternal()
        {
            Assert.Equal(
                BindingFailureOwner.External,
                Classify(sourceType: "Microsoft.Maui.Controls.ContentPresenter"));
        }

        [Fact]
        public void Classify_NothingUsable_IsUnknown()
        {
            Assert.Equal(BindingFailureOwner.Unknown, Classify());
        }

        [Fact]
        public void Classify_RepositoryXamlWinsOverThirdPartyType()
        {
            // 我们 XAML 里的 MAUI 控件绑定失败，仍是我们该修的
            Assert.Equal(
                BindingFailureOwner.Ours,
                Classify(
                    sourceType: "Microsoft.Maui.Controls.ContentPresenter",
                    xamlUri: "Views/MainPage.xaml"));
        }

        [Fact]
        public void Classify_EmptyStrings_AreUnknown()
        {
            Assert.Equal(
                BindingFailureOwner.Unknown,
                Classify(message: "  ", sourceType: "", targetProperty: "  ", xamlUri: ""));
        }

        [Fact]
        public void Classify_NoUriNoSource_MauiTarget_IsUnknown()
        {
            // 目标属性几乎总是 Microsoft.Maui.Controls.*，不能拿它当 external 证据；
            // 否则我们 XAML 里没有 owner 的失败会被判给第三方，ours=0 就成了假通过
            Assert.Equal(
                BindingFailureOwner.Unknown,
                Classify(
                    message: "Cannot apply relative binding when the target object is null.",
                    targetProperty: "Microsoft.Maui.Controls.Label.Text"));
        }

        [Fact]
        public void Classify_ThirdPartyXamlButOurSource_IsOurs()
        {
            // 第三方模板绑到了我们的 ViewModel，缺的属性该由我们补
            Assert.Equal(
                BindingFailureOwner.Ours,
                Classify(
                    sourceType: "MapBoard.ViewModels.TrackViewViewModel",
                    xamlUri: "pack://application:,,,/UraniumUI.Material;component/Themes/Styles.xaml"));
        }

        [Theory]
        [InlineData("Resources/Styles/Styles.xaml")]
        [InlineData("C:/repo/MapBoard.MAUI/Resources/Styles/Styles.xaml")]
        public void Classify_RepositoryResourcesXaml_IsOurs(string uri)
        {
            Assert.Equal(BindingFailureOwner.Ours, Classify(xamlUri: uri));
        }

        [Fact]
        public void Classify_MalformedMessageOwner_IsUnknown()
        {
            Assert.Equal(
                BindingFailureOwner.Unknown,
                Classify(message: "'Foo' property not found on 'Unclosed"));
        }
    }
}
