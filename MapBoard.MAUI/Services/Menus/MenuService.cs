namespace MapBoard.Services.Menus
{
    /// <summary>
    /// 菜单服务的访问点。
    /// </summary>
    /// <remarks>
    /// MAUI 的 View 都在 code-behind 里直接 new，没有构造注入的位置；这里给一个静态入口，
    /// 实现可在启动时替换（测试或未来的 DI 迁移都不用改调用点）。B11 做 MVVM 迁移时再收进容器。
    /// </remarks>
    public static class MenuService
    {
        public static IMenuService Instance { get; set; } = new NativeMenuService();
    }
}
