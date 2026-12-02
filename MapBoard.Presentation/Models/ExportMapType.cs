namespace MapBoard.Util
{
    /// <summary>
    /// 导出地图的类型。成员名与数值必须与界面菜单项的 Tag 保持一致，改动会让菜单项导出成别的东西。
    /// </summary>
    /// <remarks>
    /// B9 从桌面端搬到共享层：<c>IMapFileService</c> 的签名要用它，而共享层不能引用桌面端。
    /// 命名空间**保持 <c>MapBoard.Util</c> 不变**，这样既有的引用点（导入导出工具、主窗口）一行都不用改；
    /// 换成新命名空间会把改动扩散到本批边界之外的文件。
    /// </remarks>
    public enum ExportMapType
    {
        MapPackage = 1,
        MapPackageRebuild = 2,
        MapPackageFtp = 3,
        KML = 5,
        Screenshot = 6,
        OpenLayers = 101,
    }
}
