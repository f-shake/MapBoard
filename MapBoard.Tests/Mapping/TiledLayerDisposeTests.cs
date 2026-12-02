using MapBoard.Mapping;
using System;
using System.Reflection;
using System.Threading;
using Xunit;

namespace MapBoard.Tests.Mapping
{
    /// <summary>
    /// 瓦片图层的生命周期：可重复释放，且释放后刷盘循环真的停了。
    /// </summary>
    public class TiledLayerDisposeTests
    {
        private const string TemplateUrl = "https://example.com/tiles/{z}/{x}/{y}.png";

        [Fact]
        public void Dispose_WithoutCache_IsIdempotent()
        {
            XYZTiledLayer layer = XYZTiledLayer.Create(TemplateUrl, "MapBoard.Tests", enableCache: false);

            // 不启用缓存时不应该启动刷盘循环
            Assert.Null(GetSavingTask(layer));

            layer.Dispose();
            layer.Dispose();
        }

        [Fact]
        public async System.Threading.Tasks.Task Dispose_WithCache_StopsSavingLoop()
        {
            XYZTiledLayer layer = XYZTiledLayer.Create(TemplateUrl, "MapBoard.Tests", enableCache: true);
            Assert.True(layer.EnableCache);
            // 释放前先拿到任务：Dispose 会把字段置 null，之后读到 null 不能当作“已停”
            System.Threading.Tasks.Task saving = GetSavingTask(layer);
            Assert.NotNull(saving);

            layer.Dispose();

            Assert.True(await System.Threading.Tasks.Task.WhenAny(saving, System.Threading.Tasks.Task.Delay(5000)) == saving, "释放后刷盘循环仍在运行");
            // 再调一次不能抛（Unloaded 与窗口关闭可能都触发）
            layer.Dispose();
        }

        /// <summary>
        /// 刷盘任务没有公开，只能反射取；它是不是真的停了是这个用例唯一要证明的事。
        /// </summary>
        private static System.Threading.Tasks.Task GetSavingTask(XYZTiledLayer layer)
        {
            FieldInfo field = typeof(XYZTiledLayer).GetField("savingTask", BindingFlags.Instance | BindingFlags.NonPublic);
            Assert.NotNull(field);
            return field.GetValue(layer) as System.Threading.Tasks.Task;
        }
    }
}
