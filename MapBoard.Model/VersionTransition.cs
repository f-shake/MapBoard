using Newtonsoft.Json.Linq;
using System;
using System.Collections.Generic;
using System.Diagnostics;

using System.Linq;

namespace MapBoard.Model
{
    /// <summary>
    /// 版本迁移
    /// </summary>
    public class VersionTransition
    {
        /// <summary>
        /// 迁移旧版的Symbols到新版的Renderer
        /// </summary>
        /// <param name="jLayer"></param>
        /// <param name="layer"></param>
        /// <remarks>
        /// D11：原来整段套在空 catch 里，中途抛异常会留下“符号清了一半、字段补了一半”的半成品，
        /// 而且没有任何记录。现在先把结果算完再一次性写回，异常只记日志、图层保持迁移前的样子。
        /// </remarks>
        public static void V20220222_SymbolsToRenderer(JObject jLayer, LayerInfo layer)
        {
            string symbolsKey = "Symbols";
            if (jLayer.ContainsKey(symbolsKey)
                && !layer.Renderer.HasCustomSymbols)
            {
                try
                {
                    var symbols = jLayer[symbolsKey].ToObject<Dictionary<string, SymbolInfo>>();
                    if (symbols == null || symbols.Count == 0)
                    {
                        return;
                    }

                    // 先算完，再改 layer：这样中途抛异常时图层仍是迁移前的状态
                    var migratedSymbols = new Dictionary<string, SymbolInfo>();
                    SymbolInfo defaultSymbol = null;
                    foreach (var key in symbols.Keys)
                    {
                        if (key == "")
                        {
                            defaultSymbol = symbols[key];
                        }
                        else
                        {
                            migratedSymbols.Add(key, symbols[key]);
                        }
                    }
                    FieldInfo[] migratedFields = layer.Fields.Concat(new FieldInfo[] {
                        new FieldInfo("Info","标签",FieldInfoType.Text),
                        new FieldInfo("Key","分类",FieldInfoType.Text),
                        new FieldInfo("Date","日期",FieldInfoType.Date),
                        new FieldInfo("CrtTime","创建时间",FieldInfoType.DateTime),
                    }).ToArray();

                    layer.Renderer.Symbols.Clear();
                    layer.Renderer.KeyFieldName = "Key";
                    foreach (var pair in migratedSymbols)
                    {
                        layer.Renderer.Symbols.Add(pair.Key, pair.Value);
                    }
                    if (defaultSymbol != null)
                    {
                        layer.Renderer.DefaultSymbol = defaultSymbol;
                    }
                    layer.Fields = migratedFields;
                }
                catch (Exception ex)
                {
                    // 旧版样式迁移失败不应让整个图层配置读取失败，但必须留痕（D11）
                    ModelLogging.LogError($"旧版符号迁移失败，已保留原样式：{layer.Name}", ex);
                }
            }
        }
    }

    /// <summary>
    /// Model 层的日志出口。
    /// </summary>
    /// <remarks>
    /// Model 不引用 Core（依赖方向），因此由宿主在启动时注入实现；未注入时退回 `Trace`，
    /// 保证测试与离线场景里也不会静默，且 Release 下不会被编译掉。
    /// </remarks>
    public static class ModelLogging
    {
        /// <summary>
        /// 错误日志的出口，参数为消息与可空的异常。
        /// </summary>
        public static Action<string, Exception> ErrorHandler { get; set; }

        /// <summary>
        /// 记录一条错误。
        /// </summary>
        public static void LogError(string message, Exception exception = null)
        {
            Action<string, Exception> handler = ErrorHandler;
            if (handler != null)
            {
                handler(message, exception);
                return;
            }
            // 兜底走 Trace（与 Core 的 AppLogging 一致）：Debug.WriteLine 带 [Conditional("DEBUG")]，Release 下整句会被编译掉
            Trace.TraceError(exception == null ? message : $"{message}{Environment.NewLine}{exception}");
        }
    }
}


