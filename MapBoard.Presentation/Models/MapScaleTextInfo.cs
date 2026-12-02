namespace MapBoard.Presentation.Models
{
    /// <summary>
    /// 侧栏右下角“坐标 / 比例尺”区域的一次计算结果。
    /// </summary>
    /// <param name="Scale">比例尺的数字部分：<c>1:5000</c> 里的 <c>5000</c>，上万时是 <c>1.23万</c>。</param>
    /// <param name="ScaleBarLength">比例尺条代表的真实长度，如 <c>12.34m</c>；没有可用纬度时为空串。</param>
    /// <param name="Level">缩放层级百分比，钳制在 0~100（D47 的越界保护落在这里）。</param>
    /// <param name="LevelText">直接给界面显示的百分比文本，如 <c>85%</c>。</param>
    public readonly record struct MapScaleTextInfo(
        string Scale,
        string ScaleBarLength,
        double Level,
        string LevelText);
}
