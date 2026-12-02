using System;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 单选列表的一项。
    /// </summary>
    /// <remarks>
    /// 共享层不能引用 WPF 界面层（那是桌面工程），所以这里自带一份最小条目类型，
    /// 由桌面端的服务实现转换过去。字段与那个类型一一对应，不多也不少。
    /// </remarks>
    public sealed class SelectItemOption
    {
        public SelectItemOption(string title, string detail = null, object tag = null, Action selectAction = null)
        {
            Title = title;
            Detail = detail;
            Tag = tag;
            SelectAction = selectAction;
        }

        /// <summary>
        /// 主标题。
        /// </summary>
        public string Title { get; }

        /// <summary>
        /// 副标题，可为空。
        /// </summary>
        public string Detail { get; }

        /// <summary>
        /// 调用方附加的数据。
        /// </summary>
        public object Tag { get; }

        /// <summary>
        /// 选中时执行的动作，可为空。
        /// </summary>
        public Action SelectAction { get; }
    }

    /// <summary>
    /// 多选列表的一项。
    /// </summary>
    public sealed class CheckItemOption
    {
        public CheckItemOption(string title, string detail = null, bool isEnabled = true, bool isChecked = false, object tag = null)
        {
            Title = title;
            Detail = detail;
            IsEnabled = isEnabled;
            IsChecked = isChecked;
            Tag = tag;
        }

        /// <summary>
        /// 主标题。
        /// </summary>
        public string Title { get; }

        /// <summary>
        /// 副标题，可为空。
        /// </summary>
        public string Detail { get; }

        /// <summary>
        /// 是否可勾选。
        /// </summary>
        public bool IsEnabled { get; }

        /// <summary>
        /// 是否已勾选。
        /// </summary>
        public bool IsChecked { get; }

        /// <summary>
        /// 调用方附加的数据。
        /// </summary>
        public object Tag { get; }
    }
}
