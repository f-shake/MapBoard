using System;

namespace MapBoard.Presentation.Models
{
    /// <summary>
    /// 窗口安全区内边距（单位：dp）。
    /// </summary>
    /// <remarks>
    /// 放在共享层是为了让界面层与测试拿到同一份类型；具体怎么从平台 inset 换算过来由平台实现负责，
    /// 这里只承载数据。
    /// </remarks>
    public readonly record struct SafeAreaInsets(double Left, double Top, double Right, double Bottom)
    {
        public static SafeAreaInsets Zero => new(0, 0, 0, 0);
    }
}
