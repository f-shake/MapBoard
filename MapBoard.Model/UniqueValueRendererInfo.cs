using CommunityToolkit.Mvvm.ComponentModel;
using Newtonsoft.Json;
using System;
using System.Collections.Generic;

namespace MapBoard.Model
{
    /// <summary>
    /// 唯一值渲染器信息
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody，改由 <see cref="ObservableObject.SetProperty{T}"/> 显式通知。
    /// </remarks>
    public class UniqueValueRendererInfo : ObservableObject, ICloneable
    {
        private SymbolInfo defaultSymbol;
        private string keyFieldName;
        private Dictionary<string, SymbolInfo> symbols = new Dictionary<string, SymbolInfo>();
        private bool useRawJson;
        private string rawJson;

        /// <summary>
        /// 富豪的总数
        /// </summary>
        [JsonIgnore]
        public int Count => Symbols.Count;

        /// <summary>
        /// 默认符号
        /// </summary>
        public SymbolInfo DefaultSymbol
        {
            get => defaultSymbol;
            set => SetProperty(ref defaultSymbol, value);
        }

        /// <summary>
        /// 是否存在自定义符号。若不存在，说明只是简单渲染。
        /// </summary>
        [JsonIgnore]
        public bool HasCustomSymbols => !string.IsNullOrEmpty(KeyFieldName) && Symbols.Count > 0;

        /// <summary>
        /// 作为Key的字段名。多个字段名使用“|”分割。
        /// </summary>
        public string KeyFieldName
        {
            get => keyFieldName;
            set => SetProperty(ref keyFieldName, value);
        }

        /// <summary>
        /// 不同的符号，对应的值。多个值使用“|”分割，数量应与<see cref="KeyFieldName"/>相同。
        /// </summary>
        public Dictionary<string, SymbolInfo> Symbols
        {
            get => symbols;
            set => SetProperty(ref symbols, value);
        }

        /// <summary>
        /// 使用RawJson属性作为渲染器（不局限于唯一值）属性，其他属性全部失效。
        /// </summary>
        public bool UseRawJson
        {
            get => useRawJson;
            set => SetProperty(ref useRawJson, value);
        }

        /// <summary>
        /// Renderer.ToJson/FromJson的原始Json字符串。
        /// </summary>
        public string RawJson
        {
            get => rawJson;
            set => SetProperty(ref rawJson, value);
        }

        /// <summary>
        /// 建立副本
        /// </summary>
        /// <returns></returns>
        public object Clone()
        {
            var info = MemberwiseClone() as UniqueValueRendererInfo;
            info.Symbols = new Dictionary<string, SymbolInfo>(Symbols);
            foreach (var key in info.Symbols.Keys)
            {
                info.Symbols[key] = info.Symbols[key].Clone() as SymbolInfo;
            }
            return info;
        }
    }
}
