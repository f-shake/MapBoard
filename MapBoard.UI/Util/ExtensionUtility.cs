using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Model;
using Newtonsoft.Json;
using Newtonsoft.Json.Linq;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Reflection;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace MapBoard.Util
{
    /// <summary>
    /// 搜索扩展工具
    /// </summary>
    public static class ExtensionUtility
    {
        private static readonly List<IPoiEngine> poiEngines = new List<IPoiEngine>();
        private static readonly List<IRouteEngine> routeEngines = new List<IRouteEngine>();
        private static readonly List<IReGeoCodeEngine> reGeoCodeEngine = new List<IReGeoCodeEngine>();

        /// <summary>
        /// 加载到的所有引擎。不能留 null：程序目录里一个 <c>Extension.*.dll</c> 都没有时，
        /// <see cref="All"/> 也不能抛空引用（L8①）
        /// </summary>
        private static readonly List<IExtensionEngine> all = new List<IExtensionEngine>();

        /// <summary>
        /// 已成功加载的扩展 DLL 的完整路径（按 <see cref="StringComparer.OrdinalIgnoreCase"/> 归一）。
        /// 失败的 DLL 不进这里，于是下次 <see cref="LoadExtensions"/> 会重试它，
        /// 而已经成功的不会被重复添加（L8②）
        /// </summary>
        private static readonly HashSet<string> loadedDlls = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        /// <summary>
        /// 加载失败的 DLL（同样按完整路径归一）。它和 <see cref="loadedDlls"/> 分开记，
        /// 因为「要不要重试」与「搜索功能是否可用」是两件事（见 <see cref="isLoaded"/> 的注释）
        /// </summary>
        private static readonly HashSet<string> failedDlls = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        /// <summary>
        /// 保护上面几个静态集合的锁。<see cref="LoadExtensions"/> 不是并发安全的，
        /// 并发调用会把同一批引擎实例加两遍（L8④）
        /// </summary>
        private static readonly object loadLock = new object();

        /// <summary>
        /// 进程级复用的 HTTP 客户端。超时交给每次请求的 <see cref="CancellationTokenSource"/>，
        /// 所以客户端本身的超时必须是无限的（L8③）
        /// </summary>
        private static readonly HttpClient httpClient = new HttpClient
        {
            Timeout = System.Threading.Timeout.InfiniteTimeSpan,
        };

        /// <summary>
        /// 加载到的所有POI引擎
        /// </summary>
        public static IReadOnlyList<IPoiEngine> PoiEngines => poiEngines.AsReadOnly();

        /// <summary>
        /// 加载到的路线规划引擎
        /// </summary>
        public static IReadOnlyList<IRouteEngine> RouteEngines => routeEngines.AsReadOnly();

        /// <summary>
        /// 加载到的所有地理反编码引擎
        /// </summary>
        public static IReadOnlyList<IReGeoCodeEngine> ReGeoCodeEngines => reGeoCodeEngine.AsReadOnly();

        /// <summary>
        /// 加载到的所有引擎
        /// </summary>
        public static IReadOnlyList<IExtensionEngine> All => all.AsReadOnly();

        /// <summary>
        /// 是否至少成功跑完过一轮加载。
        /// </summary>
        /// <remarks>
        /// 它只用来回答「现在能不能搜索」——搜索守卫见到 false 会抛「还未加载POI引擎」。
        /// 是否还需要重试某个 DLL 由 <see cref="failedDlls"/> 决定：只要有一轮加载里有 DLL 失败，
        /// 下次调用就还会扫一遍（成功的由 <see cref="loadedDlls"/> 跳过）。
        /// 这两件事必须分开：否则一个坏扩展会让整个搜索功能在本进程里永久不可用。
        /// </remarks>
        private static bool isLoaded = false;

        /// <summary>
        /// 初始化POI引擎扩展
        /// </summary>
        public static void LoadExtensions()
        {
            // 并发调用会把同一批引擎实例加两遍，静态集合也要求串行写入（L8④）
            lock (loadLock)
            {
                // 已加载且没有待重试的 DLL 就短路：重开主窗口（设置里改底图会重开）会再次调用本方法，
                // 原来的实现没有这道闸，每重开一次就把同一批引擎实例再添一遍（B7）
                if (isLoaded && failedDlls.Count == 0)
                {
                    return;
                }
                var dlls = Directory.EnumerateFiles(FzLib.Application.ApplicationInfo.ProgramDirectoryPath, "Extension.*.dll");
                foreach (var dll in dlls)
                {
                    string fullPath = Path.GetFullPath(dll);
                    if (loadedDlls.Contains(fullPath))
                    {
                        continue;
                    }
                    try
                    {
                        var types = Assembly.LoadFile(fullPath).GetTypes();

                        // 先在本 DLL 内建好全部实例，成功之后再并入静态集合：原来边解析边 AddRange，
                        // 后一个引擎类型实例化失败时，前面的已经进了集合、all 却没更新
                        var newPoiEngines = types
                              .Where(p => p.GetInterface(typeof(IPoiEngine).FullName) != null)
                              .Select(t => (IPoiEngine)Activator.CreateInstance(t))
                              .ToList();
                        var newRouteEngines = types
                             .Where(p => p.GetInterface(typeof(IRouteEngine).FullName) != null)
                             .Select(t => (IRouteEngine)Activator.CreateInstance(t))
                             .ToList();
                        var newReGeoCodeEngines = types
                             .Where(p => p.GetInterface(typeof(IReGeoCodeEngine).FullName) != null)
                             .Select(t => (IReGeoCodeEngine)Activator.CreateInstance(t))
                             .ToList();
                        var newEngines = newPoiEngines.Cast<IExtensionEngine>()
                           .Concat(newRouteEngines)
                           .Concat(newReGeoCodeEngines)
                           .ToList();

                        foreach (var engine in newEngines)
                        {
                            if (Config.Instance.ApiTokens.Any(p => p.Name == engine.Name))
                            {
                                engine.Token = Config.Instance.ApiTokens.First(p => p.Name == engine.Name).Token;
                            }
                            else
                            {
                                Config.Instance.ApiTokens.Add(new ApiToken(engine.Name, null));
                            }
                        }

                        poiEngines.AddRange(newPoiEngines);
                        routeEngines.AddRange(newRouteEngines);
                        reGeoCodeEngine.AddRange(newReGeoCodeEngines);
                        all.AddRange(newEngines);
                        // 只有整个 DLL 都成功了才记账；记账之后下次调用直接跳过，
                        // 失败的 DLL 不在集合里，所以下次调用会重试
                        loadedDlls.Add(fullPath);
                        // 之前失败过、这次成功了的，要移出待重试集合：否则快路径（isLoaded && failedDlls.Count == 0）
                        // 会永久失效，每次 LoadExtensions 都重新扫目录、重试坏 DLL，并给同一个文件再载入一份程序集
                        failedDlls.Remove(fullPath);
                    }
                    catch (Exception ex)
                    {
                        failedDlls.Add(fullPath);
                        // D10：扩展加载失败原来被空 catch 吞掉，界面上毫无提示、日志里也没有痕迹；
                        // 现在只补日志（用户可见行为不变：依旧不弹框、不影响启动）
                        MapBoard.Logging.AppLogging.LogError($"扩展 {Path.GetFileName(dll)} 加载失败，已跳过（下次加载时重试）", ex);
                    }
                }
                // 跑完一轮就算“能搜索”了（搜索守卫只认这个标记）；失败的 DLL 由 failedDlls 记账，
                // 下次调用会重试它，已经成功的由 loadedDlls 跳过、不会重复添加
                isLoaded = true;
            }
        }

        /// <summary>
        /// 周边搜索
        /// </summary>
        /// <param name="poi"></param>
        /// <param name="keyword"></param>
        /// <param name="center"></param>
        /// <param name="radius"></param>
        /// <returns></returns>
        public static async Task<PoiInfo[]> SearchAsync(this IPoiEngine poi, string keyword, MapPoint center, double radius)
        {
            CoordinateSystem target = poi.IsGcj02 ? CoordinateSystem.GCJ02 : CoordinateSystem.WGS84;
            center = CoordinateTransformation.Transformate(center, Config.Instance.BasemapCoordinateSystem, target);
            string url = poi.GetUrl(keyword, center.ToLocation(), radius);
            return await GetPoisAsync(poi, url);
        }

        /// <summary>
        /// 范围搜索
        /// </summary>
        /// <param name="poi"></param>
        /// <param name="keyword"></param>
        /// <param name="rect"></param>
        /// <returns></returns>
        public static async Task<PoiInfo[]> SearchAsync(this IPoiEngine poi, string keyword, Envelope rect)
        {
            CoordinateSystem target = poi.IsGcj02 ? CoordinateSystem.GCJ02 : CoordinateSystem.WGS84;
            rect = CoordinateTransformation.Transformate(rect, Config.Instance.BasemapCoordinateSystem, target) as Envelope;

            string url = poi.GetUrl(keyword, new Location(rect.XMin, rect.YMax), new Location(rect.XMax, rect.YMin));
            return await GetPoisAsync(poi, url);
        }

        /// <summary>
        /// 路径搜索
        /// </summary>
        /// <param name="poi"></param>
        /// <param name="keyword"></param>
        /// <param name="rect"></param>
        /// <returns></returns>
        public static async Task<RouteInfo[]> SearchRouteAsync(this IRouteEngine route, RouteType type, MapPoint origin, MapPoint destination)
        {
            CoordinateSystem target = route.IsGcj02 ? CoordinateSystem.GCJ02 : CoordinateSystem.WGS84;
            if (target != Config.Instance.BasemapCoordinateSystem)
            {
                origin = CoordinateTransformation.Transformate(origin, Config.Instance.BasemapCoordinateSystem, target);
                destination = CoordinateTransformation.Transformate(destination, Config.Instance.BasemapCoordinateSystem, target);
            }

            string url = route.GetUrl(type, origin.ToLocation(), destination.ToLocation());
            return await GetRoutesAsync(route, type, url);
        }

        /// <summary>
        /// 位置信息搜索
        /// </summary>
        /// <param name="engine"></param>
        /// <param name="keyword"></param>
        /// <param name="center"></param>
        /// <param name="radius"></param>
        /// <returns></returns>
        public static async Task<LocationInfo> SearchAsync(this IReGeoCodeEngine engine, MapPoint point, double radius)
        {
            CoordinateSystem target = engine.IsGcj02 ? CoordinateSystem.GCJ02 : CoordinateSystem.WGS84;
            point = CoordinateTransformation.Transformate(point, Config.Instance.BasemapCoordinateSystem, target);
            string url = engine.GetUrl(point.ToLocation(), radius);
            return await GetLocationInfosAsync(engine, url);
        }

        /// <summary>
        /// 根据搜索引擎和网址，获得POI信息
        /// </summary>
        /// <param name="pe"></param>
        /// <param name="url"></param>
        /// <returns></returns>
        private static async Task<PoiInfo[]> GetPoisAsync(IPoiEngine pe, string url)
        {
            if (!isLoaded)
            {
                throw new Exception("还未加载POI引擎");
            }
            string json = await HttpGetAsync(url);
            var pois = pe.ParsePois(json);
            CoordinateSystem source = pe.IsGcj02 ? CoordinateSystem.GCJ02 : CoordinateSystem.WGS84;

            if (source != Config.Instance.BasemapCoordinateSystem)
            {
                foreach (var poi in pois)
                {
                    var wgs = CoordinateTransformation.Transformate(new MapPoint(poi.Location.Longitude, poi.Location.Latitude, SpatialReferences.Wgs84), source, Config.Instance.BasemapCoordinateSystem);
                    poi.Location = new Location(wgs.X, wgs.Y);
                }
            }
            return pois;
        }

        /// <summary>
        /// 根据搜索引擎和网址，获得POI信息
        /// </summary>
        /// <param name="pe"></param>
        /// <param name="url"></param>
        /// <returns></returns>
        private static async Task<LocationInfo> GetLocationInfosAsync(IReGeoCodeEngine engine, string url)
        {
            if (!isLoaded)
            {
                throw new Exception("还未加载POI引擎");
            }
            string json = await HttpGetAsync(url);
            var loc = engine.ParseLocationInfo(json);
            CoordinateSystem source = engine.IsGcj02 ? CoordinateSystem.GCJ02 : CoordinateSystem.WGS84;

            if (source != Config.Instance.BasemapCoordinateSystem)
            {
                foreach (var poi in loc.Pois)
                {
                    var wgs = CoordinateTransformation.Transformate(new MapPoint(poi.Location.Longitude, poi.Location.Latitude, SpatialReferences.Wgs84), source, Config.Instance.BasemapCoordinateSystem);
                    poi.Location = new Location(wgs.X, wgs.Y);
                }
                foreach (var road in loc.Roads)
                {
                    var wgs = CoordinateTransformation.Transformate(new MapPoint(road.Location.Longitude, road.Location.Latitude, SpatialReferences.Wgs84), source, Config.Instance.BasemapCoordinateSystem);
                    road.Location = new Location(wgs.X, wgs.Y);
                }
            }
            return loc;
        }

        /// <summary>
        /// 获取路径规划
        /// </summary>
        /// <param name="pe"></param>
        /// <param name="type"></param>
        /// <param name="url"></param>
        /// <returns></returns>
        private static async Task<RouteInfo[]> GetRoutesAsync(IRouteEngine pe, RouteType type, string url)
        {
            string json = await HttpGetAsync(url);
            RouteInfo[] paths = null;
            await Task.Run(() =>
            {
                paths = pe.ParseRoute(type, json);
                CoordinateSystem source = pe.IsGcj02 ? CoordinateSystem.GCJ02 : CoordinateSystem.WGS84;

                if (source != Config.Instance.BasemapCoordinateSystem)
                {
                    foreach (var path in paths)
                    {
                        foreach (var step in path.Steps)
                        {
                            foreach (var loc in step.Locations)
                            {
                                var wgs = CoordinateTransformation.Transformate(new MapPoint(loc.Longitude, loc.Latitude, SpatialReferences.Wgs84), source, Config.Instance.BasemapCoordinateSystem);
                                loc.Longitude = wgs.X;
                                loc.Latitude = wgs.Y;
                            }
                        }
                    }
                }
            });
            return paths;
        }

        /// <summary>
        /// 从指定网址GET数据
        /// </summary>
        /// <param name="url"></param>
        /// <returns></returns>
        private static async Task<string> HttpGetAsync(string url)
        {
            // 复用进程级客户端。原来每次请求都新建一个 HttpClient 且从不 Dispose，
            // 每建一个客户端就新开一组连接、句柄要等 GC 才回收（B7 在瓦片层修过同型问题，这里漏了）
            using var cancellation = new CancellationTokenSource(TimeSpan.FromMilliseconds(Config.Instance.HttpTimeOut));
            using var request = new HttpRequestMessage(HttpMethod.Get, url);
            // User-Agent 走每次请求的请求头：写进共享客户端的默认请求头会跨请求累积
            request.Headers.TryAddWithoutValidation("User-Agent", Config.Instance.HttpUserAgent);

            using var response = await httpClient.SendAsync(request, cancellation.Token);
            using var content = response.Content;
            return await content.ReadAsStringAsync(cancellation.Token);
        }

        /// <summary>
        /// <see cref="Location"/>转<see cref="MapPoint"/>
        /// </summary>
        /// <param name="location"></param>
        /// <returns></returns>
        public static MapPoint ToMapPoint(this Location location)
        {
            return new MapPoint(location.Longitude, location.Latitude, SpatialReferences.Wgs84);
        }

        /// <summary>
        /// <see cref="MapPoint"/>转<see cref="Location"/>
        /// </summary>
        /// <param name="point"></param>
        /// <returns></returns>
        public static Location ToLocation(this MapPoint point)
        {
            return new Location(point.X, point.Y);
        }
    }
}