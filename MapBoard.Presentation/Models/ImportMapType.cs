namespace MapBoard.Util
{
    /// <summary>
    /// 导入地图的类型。成员名与数值必须与界面菜单项的 Tag 保持一致，改动会让菜单项导入成别的东西。
    /// </summary>
    /// <remarks>
    /// B9 从桌面端搬到共享层：<c>IMapFileService</c> 的签名要用它，而共享层不能引用桌面端。
    /// 命名空间**保持 <c>MapBoard.Util</c> 不变**，这样既有的引用点（导入导出工具、主窗口）一行都不用改。
    /// <c>FgdbDir</c> 的编译期条件保留：没有 GDAL 的构建里不应该出现这个成员。
    /// </remarks>
    public enum ImportMapType
    {
        //文件
        MapPackageOverwrite = 1,
        LayerPackge = 3,
        Gpx = 4,
        Shapefile = 5,
        CSV = 6,
        KML = 7,
        Mmpk = 8,

        //目录
#if !RELEASEWITHOUTGDAL
        FgdbDir = 101,
#endif
        GpxDir = 102,
        PhotoDir = 103
    }
}
