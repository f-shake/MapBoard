using CommunityToolkit.Mvvm.ComponentModel;
using MapBoard.Model;

namespace MapBoard.Mapping.Model
{
    /// <summary>
    /// 唯一值渲染器中，唯一值的值和对应的符号
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody，改由 <see cref="ObservableObject.SetProperty{T}"/> 显式通知。
    /// </remarks>
    public class KeySymbolPair : ObservableObject
    {
        private string key;
        private SymbolInfo symbol;

        public KeySymbolPair()
        {
        }

        public KeySymbolPair(string key, SymbolInfo symbol)
        {
            Key = key;
            Symbol = symbol;
        }

        public string Key
        {
            get => key;
            set => SetProperty(ref key, value);
        }

        public SymbolInfo Symbol
        {
            get => symbol;
            set => SetProperty(ref symbol, value);
        }
    }
}
