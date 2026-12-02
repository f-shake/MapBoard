using CommunityToolkit.Mvvm.ComponentModel;

namespace MapBoard.Mapping.Model
{
    /// <summary>
    /// 图层分组信息
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody，改由 <see cref="ObservableObject.SetProperty{T}"/> 显式通知。
    /// </remarks>
    public class GroupInfo : ObservableObject
    {
        private bool isNull;
        private string name;
        private bool? visible;

        public GroupInfo(string name, bool? visible, bool isNull = false)
        {
            Name = name;
            Visible = visible;
            IsNull = isNull;
        }

        /// <summary>
        /// 是否为默认组（未分组的图层所在的组）
        /// </summary>
        public bool IsNull
        {
            get => isNull;
            set => SetProperty(ref isNull, value);
        }

        /// <summary>
        /// 组名
        /// </summary>
        public string Name
        {
            get => name;
            set => SetProperty(ref name, value);
        }

        /// <summary>
        /// 是否可见。null表示部分可见
        /// </summary>
        public bool? Visible
        {
            get => visible;
            set => SetProperty(ref visible, value);
        }
    }
}
