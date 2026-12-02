using MapBoard.Model;
using System;

namespace MapBoard.Mapping.Model
{
    /// <summary>
    /// 一条“本次启动加载失败、但配置仍需保留”的图层记录。
    /// </summary>
    /// <remarks>
    /// <para>
    /// 图层加载失败时它不会进入图层列表（没有可用的 Esri 图层对象），但配置绝不能丢：
    /// 数据源可能只是这一次打不开（文件被别的程序占用、网络盘没连上、库文件损坏），
    /// 用户把问题处理好之后重新打开程序，这条图层应该还在（D17）。
    /// </para>
    /// <para>
    /// 光保留配置不够：图层列表里看不到它，用户就没有任何办法把它删掉，
    /// 只能每次启动看着一条“加载失败”的提示（D63）。所以这里把失败图层的原索引、名称和
    /// 错误摘要包成一条记录，让界面可以在图层列表里放一条灰显占位：
    /// 能看见、能删除，但不能选中——它背后只有配置 DTO，没有可操作的图层对象。
    /// </para>
    /// <para>
    /// 因此本类型刻意做成不可变的：索引和错误都是“本次加载”的结果，界面只读不改。
    /// </para>
    /// </remarks>
    public sealed class UnloadedLayerEntry
    {
        /// <summary>
        /// 创建一条加载失败图层的记录。
        /// </summary>
        /// <param name="index">该图层在原配置（layers.json）里的位置，保存时要按它原位插回</param>
        /// <param name="layer">图层的配置 DTO；它不会进入图层列表</param>
        /// <param name="errorMessage">加载失败的可读摘要，用于提示用户</param>
        /// <exception cref="ArgumentNullException"><paramref name="layer"/> 为 null</exception>
        public UnloadedLayerEntry(int index, ILayerInfo layer, string errorMessage)
        {
            Index = index;
            Layer = layer ?? throw new ArgumentNullException(nameof(layer));
            Name = layer.Name;
            ErrorMessage = errorMessage;
        }

        /// <summary>
        /// 该图层在原配置里的位置（从 0 开始）。
        /// </summary>
        /// <remarks>
        /// layers.json 的顺序就是图层的压盖顺序，保存时必须按这个位置原位插回，
        /// 不能追加到末尾——否则一次偶发加载失败就会永久改掉用户排好的顺序。
        /// </remarks>
        public int Index { get; }

        /// <summary>
        /// 图层的配置。加载失败的图层只有这个 DTO，
        /// IsLoaded、DeleteAsync、ReloadAsync 那些都在 <see cref="IMapLayerInfo"/> 上，这里没有。
        /// </summary>
        public ILayerInfo Layer { get; }

        /// <summary>
        /// 图层名，用于界面展示。配置里可能没有名字，所以允许为 null。
        /// </summary>
        public string Name { get; }

        /// <summary>
        /// 加载失败的可读摘要（通常就是异常消息），用于界面展示。
        /// </summary>
        public string ErrorMessage { get; }
    }
}
