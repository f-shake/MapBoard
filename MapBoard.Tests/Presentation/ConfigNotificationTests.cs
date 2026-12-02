using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Linq;
using System.Reflection;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B9 把 <c>Config</c> 从 Fody 织入改成显式 <c>SetProperty</c> 之后的等价性守卫：
    /// 换实现不能把「属性变了会发通知」这件事弄丢，否则界面上的绑定会静默失效。
    /// </summary>
    public class ConfigNotificationTests
    {
        /// <summary>
        /// 生成一个「与当前值不同」的测试值。没覆盖到的类型直接让用例失败，逼后续加属性时一并补上。
        /// </summary>
        private static object MakeDifferentValue(PropertyInfo property, object current)
        {
            Type type = property.PropertyType;
            if (type == typeof(bool))
            {
                return !(bool)current;
            }
            if (type == typeof(int))
            {
                return (int)current + 1;
            }
            if (type == typeof(double))
            {
                return (double)current + 1;
            }
            if (type == typeof(string))
            {
                return (current as string ?? string.Empty) + "测试";
            }
            if (type == typeof(CoordinateSystem))
            {
                CoordinateSystem other = Enum.GetValues<CoordinateSystem>().First(p => !p.Equals(current));
                return other;
            }
            if (type.IsGenericType && type.GetGenericTypeDefinition() == typeof(List<>))
            {
                // 新实例与旧实例引用不同，SetProperty 的默认比较器会判定为「变了」
                return Activator.CreateInstance(type);
            }
            throw new InvalidOperationException(
                $"属性 {property.Name} 的类型 {type.Name} 没有对应的测试值生成规则，请在这个用例里补一条");
        }

        private static IEnumerable<PropertyInfo> GetWritableSettingsProperties()
        {
            return typeof(Config)
                .GetProperties(BindingFlags.Public | BindingFlags.Instance)
                .Where(p => p.GetSetMethod(nonPublic: false) != null); // 私有 setter，本就不对外可写
        }

        [Fact]
        public void EveryWritableProperty_RaisesPropertyChanged_WhenValueChanges()
        {
            Config config = new Config();
            List<string> raised = new List<string>();
            config.PropertyChanged += (sender, e) => raised.Add(e.PropertyName);

            foreach (PropertyInfo property in GetWritableSettingsProperties())
            {
                raised.Clear();
                object current = property.GetValue(config);
                property.SetValue(config, MakeDifferentValue(property, current));

                Assert.True(raised.Contains(property.Name),
                    $"给属性 {property.Name} 赋新值之后没有发出 PropertyChanged（收到的是：{string.Join("、", raised)}）");
            }
        }

        [Fact]
        public void SettingSameValue_DoesNotRaisePropertyChanged()
        {
            Config config = new Config();
            List<string> raised = new List<string>();
            config.PropertyChanged += (sender, e) => raised.Add(e.PropertyName);

            config.MaxBackupCount = config.MaxBackupCount;
            Assert.Empty(raised);

            config.MaxBackupCount += 1;
            Assert.Equal(new[] { nameof(Config.MaxBackupCount) }, raised.ToArray());
        }

        [Fact]
        public void HttpTimeOut_RejectsNonPositiveValue_ButStillNotifies()
        {
            Config config = new Config();
            int original = config.HttpTimeOut;
            List<string> raised = new List<string>();
            config.PropertyChanged += (sender, e) => raised.Add(e.PropertyName);

            config.HttpTimeOut = 0;

            // 值不能变，但必须发一次通知：Fody 时代比较的是入参与旧值，输入非法值同样会让
            // 绑定目标回读 1000 并回弹；不发通知的话输入框会留着用户输的非法值（B9 复核发现）
            Assert.Equal(original, config.HttpTimeOut);
            Assert.Equal(new[] { nameof(Config.HttpTimeOut) }, raised.ToArray());

            raised.Clear();
            config.HttpTimeOut = -1;
            Assert.Equal(original, config.HttpTimeOut);
            Assert.Equal(new[] { nameof(Config.HttpTimeOut) }, raised.ToArray());
        }

        [Fact]
        public void Theme_RaisesThemeChangedEvenWhenValueUnchanged_ButNotifiesPropertyOnlyOnChange()
        {
            Config config = new Config();
            int themeChanged = 0;
            List<string> raised = new List<string>();
            config.ThemeChanged += (sender, e) => themeChanged++;
            config.PropertyChanged += (sender, e) => raised.Add(e.PropertyName);

            config.Theme = config.Theme;
            Assert.Equal(1, themeChanged);
            Assert.Empty(raised);

            config.Theme += 1;
            Assert.Equal(2, themeChanged);
            Assert.Equal(new[] { nameof(Config.Theme) }, raised.ToArray());
        }

        [Fact]
        public void ServerLayerLoadTimeout_SyncsParameters()
        {
            Config config = new Config();

            config.ServerLayerLoadTimeout = 800;

            Assert.Equal(TimeSpan.FromMilliseconds(800), Parameters.LoadTimeout);
        }

        [Fact]
        public void Config_ImplementsSettingsServiceContract()
        {
            Assert.Contains(typeof(ISettingsService), typeof(Config).GetInterfaces());
            Assert.NotNull(typeof(Config).GetEvent(nameof(INotifyPropertyChanged.PropertyChanged)));
            Assert.IsAssignableFrom<INotifyPropertyChanged>(new Config());
        }

        [Fact]
        public void ConstructingConfig_ProducesDocumentedDefaults()
        {
            // 注意这条用例只能证明「默认值没变」与「构造不抛」——它**证明不了**「构造不碰文件系统」：
            // 要证明后者得观察 FolderPaths 有没有被初始化，而那是进程级一次性状态，测试里没法可靠复现。
            // D76 的真实依据是源代码层面的：配置路径是 `ConfigPath` 属性，只有 Instance/Save 才求值
            // （见 MapBoard.Presentation/Config.cs 里那段注释）。
            Config config = new Config();
            Assert.Null(config.LoadError);
            Assert.Empty(config.BaseLayers);
            Assert.True(config.SmoothScroll);
            Assert.Equal(100, config.MaxBackupCount);
            Assert.Equal(100, config.MaxScale);
        }
    }
}
