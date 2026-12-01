using MapBoard.Wpf.Program;
using System;
using Xunit;

namespace MapBoard.Tests.Wpf
{
    /// <summary>
    /// 单实例检测：B5 起用命名互斥量自己实现（不再依赖闭源库的 SimplePipe），语义必须等价
    /// </summary>
    public class SingleInstanceTests
    {
        private static string NewName()
        {
            return "MapBoardTests_" + Guid.NewGuid().ToString("N");
        }

        [Fact]
        public void FirstInstance_IsNotAnotherInstance()
        {
            using var instance = new SingleInstance(NewName());

            Assert.False(instance.ExistAnotherInstance);
        }

        [Fact]
        public void SecondInstanceWithSameName_IsDetected()
        {
            string name = NewName();
            using var first = new SingleInstance(name);
            using var second = new SingleInstance(name);

            Assert.False(first.ExistAnotherInstance);
            Assert.True(second.ExistAnotherInstance);
        }

        [Fact]
        public void DifferentNames_DoNotConflict()
        {
            using var first = new SingleInstance(NewName());
            using var second = new SingleInstance(NewName());

            Assert.False(first.ExistAnotherInstance);
            Assert.False(second.ExistAnotherInstance);
        }

        [Fact]
        public void AfterAllDisposed_NewInstanceBecomesFirstAgain()
        {
            string name = NewName();
            var first = new SingleInstance(name);
            Assert.False(first.ExistAnotherInstance);
            first.Dispose();

            using var second = new SingleInstance(name);

            Assert.False(second.ExistAnotherInstance);
        }

        [Fact]
        public void NameIsPreserved()
        {
            string name = NewName();

            using var instance = new SingleInstance(name);

            Assert.Equal(name, instance.Name);
        }

        [Theory]
        [InlineData(null)]
        [InlineData("")]
        public void EmptyName_IsRejected(string name)
        {
            Assert.Throws<ArgumentNullException>(() => new SingleInstance(name));
        }
    }
}
