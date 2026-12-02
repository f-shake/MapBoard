using CommunityToolkit.Mvvm.ComponentModel;

namespace MapBoard.Model
{
    /// <summary>
    /// 属性的名称-值类型
    /// </summary>
    /// <remarks>
    /// B9 从 <c>MapBoard.UI.Model</c> 搬到 <c>MapBoard.Model</c>：它只是两个字符串，
    /// 但侧栏的 ViewModel 要构造“位置”面板的属性列表，而共享层不能引用桌面工程。
    /// 搬家后由 Fody 织入改成显式通知——<c>MapBoard.Model</c> 在 B6 已不再织入。
    /// </remarks>
    public class PropertyNameValue : ObservableObject
    {
        private string name;

        private string valueText;

        public PropertyNameValue()
        {
        }

        public PropertyNameValue(string name, string value)
        {
            Name = name;
            Value = value;
        }

        /// <summary>
        /// 属性的名称
        /// </summary>
        public string Name
        {
            get => name;
            set => SetProperty(ref name, value);
        }

        /// <summary>
        /// 属性的值
        /// </summary>
        public string Value
        {
            get => valueText;
            set => SetProperty(ref valueText, value);
        }
    }
}
