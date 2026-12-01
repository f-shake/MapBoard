using MapBoard.Wpf.CommonDialog;
using System;
using System.ComponentModel;
using Xunit;

namespace MapBoard.Tests.Wpf
{
    /// <summary>
    /// 对话框条目：构造参数落位、默认值、属性变更通知（B5 搬入后行为必须与旧库一致）
    /// </summary>
    public class DialogItemTests
    {
        [Fact]
        public void SelectDialogItem_SetsTitleAndDetail()
        {
            var item = new SelectDialogItem("图层A", "说明文字");

            Assert.Equal("图层A", item.Title);
            Assert.Equal("说明文字", item.Detail);
            Assert.Null(item.SelectAction);
        }

        [Fact]
        public void SelectDialogItem_DetailDefaultsToNull()
        {
            var item = new SelectDialogItem("只有标题");

            Assert.Equal("只有标题", item.Title);
            Assert.Null(item.Detail);
        }

        [Fact]
        public void SelectDialogItem_KeepsSelectAction()
        {
            int called = 0;
            var item = new SelectDialogItem("标题", null, () => called++);

            item.SelectAction();

            Assert.Equal(1, called);
        }

        [Fact]
        public void CheckDialogItem_DefaultsToEnabledAndUnchecked()
        {
            var item = new CheckDialogItem("标题");

            Assert.True(item.IsEnabled);
            Assert.False(item.IsChecked);
        }

        [Fact]
        public void CheckDialogItem_FourArgumentConstructorAppliesState()
        {
            var item = new CheckDialogItem("标题", "说明", false, true);

            Assert.False(item.IsEnabled);
            Assert.True(item.IsChecked);
        }

        [Fact]
        public void SettingTitle_RaisesPropertyChanged()
        {
            var item = new SelectDialogItem("旧标题");
            string changed = null;
            item.PropertyChanged += (s, e) => changed = e.PropertyName;

            item.Title = "新标题";

            Assert.Equal(nameof(DialogItem.Title), changed);
            Assert.Equal("新标题", item.Title);
        }

        [Fact]
        public void CheckedToggle_RaisesPropertyChanged()
        {
            var item = new CheckDialogItem("标题");
            string changed = null;
            item.PropertyChanged += (s, e) => changed = e.PropertyName;

            item.IsChecked = true;

            Assert.Equal(nameof(CheckDialogItem.IsChecked), changed);
            Assert.True(item.IsChecked);
        }

        [Fact]
        public void SettingSameValue_StillRaisesPropertyChanged()
        {
            // FzLib 的 SetValueAndNotify（v2 与 v3 同）是无条件赋值 + 通知，没有相等性判断。
            // 这条锁的就是“与旧实现一致”，而不是“更聪明地去重”。
            var item = new SelectDialogItem("标题");
            int raised = 0;
            item.PropertyChanged += (s, e) => raised++;

            item.Title = "标题";

            Assert.Equal(1, raised);
        }

        [Fact]
        public void Tag_IsFreeFormStorage()
        {
            var item = new SelectDialogItem("标题") { Tag = 42 };

            Assert.Equal(42, item.Tag);
        }
    }
}
