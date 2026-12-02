using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using ImageMagick;
using MapBoard.IO;
using MapBoard.Logging;
using MapBoard.Model;
using Microsoft.EntityFrameworkCore;
using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Data.Common;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Reflection.Emit;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace MapBoard.Mapping
{
    /// <summary>
    /// XYZ瓦片图层，WebTiledLayer的更灵活的实现
    /// </summary>
    public class XYZTiledLayer : ImageTiledLayer, IDisposable
    {
        /// <summary>
        /// 内存缓存条数上限。超出后先强制刷一轮盘，再淘汰最旧的条目；
        /// 没有上限时，刷盘失败（例如数据库被占用）的条目会永久滞留，字典无限增长。
        /// </summary>
        private const int MaxCachedTiles = 2000;

        /// <summary>
        /// 进程级共享的连接池。每图层仍各持一个 <see cref="HttpClient"/>（各自的超时与请求头），
        /// 但底层 socket 池共用，避免每建一个底图图层就新开一批连接。
        /// </summary>
        private static readonly SocketsHttpHandler sharedHandler = new SocketsHttpHandler()
        {
            PooledConnectionIdleTimeout = TimeSpan.FromMinutes(5),
        };

        private readonly ConcurrentDictionary<string, TileCacheEntity> cacheDic = new ConcurrentDictionary<string, TileCacheEntity>();
        private readonly ConcurrentQueue<TileCacheEntity> cacheQueue = new ConcurrentQueue<TileCacheEntity>();
        private readonly HttpClient httpClient;
        private readonly CancellationTokenSource disposeCts = new CancellationTokenSource();
        private readonly SemaphoreSlim flushLock = new SemaphoreSlim(1, 1);
        private int maxLevel = -1;
        private int minLevel = -1;
        private Task savingTask;
        private bool disposed;

        private XYZTiledLayer(BaseLayerInfo layerInfo, string userAgent, Esri.ArcGISRuntime.ArcGISServices.TileInfo tileInfo, Envelope fullExtent, bool enableCache) : base(tileInfo, fullExtent)
        {
            TemplateUrl = layerInfo.Path;
            EnableCache = enableCache;

            // disposeHandler 必须显式传 false：默认值 true 会让任一图层 Dispose 时连共享 handler 一起废掉
            httpClient = new HttpClient(sharedHandler, disposeHandler: false)
            {
                Timeout = TimeSpan.FromSeconds(5),
            };
            ApplyHttpClientHeaders(httpClient, layerInfo, userAgent);
            StartSavingCache();
        }

        /// <summary>
        /// 是否启用缓存机制
        /// </summary>
        public bool EnableCache { get; }

        /// <summary>
        /// 最大缩放比例
        /// </summary>
        public int MaxLevel
        {
            get => maxLevel;
            set
            {
                if (maxLevel != value)
                {
                    maxLevel = value;
                    OnPropertyChanged();
                }
            }
        }

        /// <summary>
        /// 最小缩放比例
        /// </summary>
        public int MinLevel
        {
            get => minLevel;
            set
            {
                if (minLevel != value)
                {
                    minLevel = value;
                    OnPropertyChanged();
                }
            }
        }

        /// <summary>
        /// 瓦片地址的模板链接
        /// </summary>
        public string TemplateUrl { get; }

        /// <summary>
        /// 应用Http客户端的请求头
        /// </summary>
        /// <param name="client"></param>
        /// <param name="layerInfo"></param>
        /// <param name="defaultUserAgent"></param>
        public static void ApplyHttpClientHeaders(HttpClient client, BaseLayerInfo layerInfo, string defaultUserAgent)
        {
            client.DefaultRequestHeaders.Add("Connection", "keep-alive");
            if (!string.IsNullOrWhiteSpace(layerInfo.UserAgent))
            {
                client.DefaultRequestHeaders.UserAgent.TryParseAdd(layerInfo.UserAgent);
                //client.DefaultRequestHeaders.Add("User-Agent", layerInfo.UserAgent);
            }
            else if (!string.IsNullOrEmpty(defaultUserAgent))
            {
                client.DefaultRequestHeaders.UserAgent.TryParseAdd(defaultUserAgent);
                //client.DefaultRequestHeaders.Add("User-Agent", defaultUserAgent);
            }
            if (!string.IsNullOrWhiteSpace(layerInfo.Host))
            {
                client.DefaultRequestHeaders.Add("Host", layerInfo.Host);
            }
            if (!string.IsNullOrWhiteSpace(layerInfo.Origin))
            {
                client.DefaultRequestHeaders.Add("Origin", layerInfo.Origin);
            }
            if (!string.IsNullOrWhiteSpace(layerInfo.Referer))
            {
                client.DefaultRequestHeaders.Add("Referer", layerInfo.Referer);
            }
            if (!string.IsNullOrWhiteSpace(layerInfo.OtherHeaders))
            {
                foreach (var headerAndValue in layerInfo.OtherHeaders.Split('|').Select(p => p.Split(':')))
                {
                    if (headerAndValue.Length >= 2)
                    {
                        client.DefaultRequestHeaders.Add(headerAndValue[0], headerAndValue[1]);
                    }
                }
            }
        }

        /// <summary>
        /// 创建图层
        /// </summary>
        /// <param name="layerInfo"></param>
        /// <param name="userAgent"></param>
        /// <param name="enableCache"></param>
        /// <returns></returns>
        public static XYZTiledLayer Create(BaseLayerInfo layerInfo, string userAgent, bool enableCache = false)
        {
            string url = layerInfo.Path;
            var webTiledLayer = new WebTiledLayer(url.Replace("{x}", "{col}").Replace("{y}", "{row}").Replace("{z}", "{level}"));
            return new XYZTiledLayer(layerInfo, userAgent, webTiledLayer.TileInfo, webTiledLayer.FullExtent, enableCache);
        }

        /// <summary>
        /// 创建图层
        /// </summary>
        /// <param name="url"></param>
        /// <param name="userAgent"></param>
        /// <param name="enableCache"></param>
        /// <returns></returns>
        public static XYZTiledLayer Create(string url, string userAgent, bool enableCache = false)
        {
            return Create(new BaseLayerInfo(BaseLayerType.WebTiledLayer, url), userAgent, enableCache);
        }

        /// <summary>
        /// 启动后台刷盘循环。重复调用是幂等的。
        /// </summary>
        public void StartSavingCache()
        {
            if (!EnableCache || savingTask != null || disposed)
            {
                return;
            }
            savingTask = Task.Run(() => SaveCacheLoopAsync(disposeCts.Token));
        }

        /// <summary>
        /// 每 10 秒把队列里的瓦片落到缓存库，直到被取消。
        /// </summary>
        private async Task SaveCacheLoopAsync(CancellationToken token)
        {
            using PeriodicTimer timer = new PeriodicTimer(TimeSpan.FromSeconds(10));
            try
            {
                while (await timer.WaitForNextTickAsync(token))
                {
                    await FlushCacheAsync(token);
                }
            }
            catch (OperationCanceledException)
            {
                // 图层被移除/程序退出，正常收尾
            }
        }

        /// <summary>
        /// 把待写队列落到缓存库。落盘失败的条目直接丢弃（下次访问会重新下载），
        /// 不再塞回队列——否则数据库长期不可写时队列与字典会无限增长。
        /// </summary>
        private async Task FlushCacheAsync(CancellationToken token)
        {
            if (cacheQueue.IsEmpty)
            {
                return;
            }
            await flushLock.WaitAsync(token);
            try
            {
                List<TileCacheEntity> batch = new List<TileCacheEntity>();
                while (cacheQueue.TryDequeue(out TileCacheEntity tile))
                {
                    batch.Add(tile);
                }
                if (batch.Count == 0)
                {
                    return;
                }
                try
                {
                    TileCacheDbContext db = TileCacheDbContextPool.Rent();
                    try
                    {
                        db.Tiles.AddRange(batch);
                        await db.SaveChangesAsync(token);
                    }
                    finally
                    {
                        TileCacheDbContextPool.Return(db);
                    }
                }
                catch (Exception ex) when (ex is not OperationCanceledException)
                {
                    AppLogging.LogError($"写入瓦片缓存失败，丢弃{ batch.Count }张待写瓦片", ex);
                }
                finally
                {
                    foreach (TileCacheEntity tile in batch)
                    {
                        cacheDic.TryRemove(tile.TileUrl, out _);
                    }
                }
            }
            finally
            {
                flushLock.Release();
            }
        }

        /// <summary>
        /// 字典超限时先强制刷盘，仍超限再淘汰最早进入的条目。
        /// </summary>
        private async Task EnsureCacheCapacityAsync(CancellationToken token)
        {
            if (cacheDic.Count <= MaxCachedTiles)
            {
                return;
            }
            await FlushCacheAsync(token);
            if (cacheDic.Count <= MaxCachedTiles)
            {
                return;
            }
            // 仍超限：按 ConcurrentDictionary 的枚举顺序淘汰。这不是严格的“最早进入”，
            // 只是随手丢掉一部分，避免字典无限增长（真要 LRU 得另外维护时间戳）。
            int overflow = cacheDic.Count - MaxCachedTiles;
            foreach (string key in cacheDic.Keys.Take(overflow).ToList())
            {
                cacheDic.TryRemove(key, out _);
            }
        }

        /// <summary>
        /// 停止刷盘、取消所有在途请求并释放 HttpClient。重复调用是安全的。
        /// </summary>
        public void Dispose()
        {
            if (disposed)
            {
                return;
            }
            disposed = true;
            disposeCts.Cancel();
            savingTask = null;
            // 只释放自己的 HttpClient，共享 handler 由进程持有。
            // 不 Dispose disposeCts / flushLock：刷盘任务可能还在 finally 里用它们，释放迟到会抛
            // ObjectDisposedException；它们每个图层只有一份，交给 GC 比制造竞态安全。
            // 也不在这里同步等待刷盘任务——那会在 UI 线程上最多冻 2 秒。
            httpClient.Dispose();
            cacheDic.Clear();
            while (cacheQueue.TryDequeue(out _))
            {
            }
        }

        /// <summary>
        /// 获取指定的瓦片图层
        /// </summary>
        /// <param name="level"></param>
        /// <param name="row"></param>
        /// <param name="column"></param>
        /// <param name="cancellationToken"></param>
        /// <returns></returns>
        protected override async Task<ImageTileData> GetTileDataAsync(int level, int row, int column, CancellationToken cancellationToken)
        {
            if (MaxLevel >= 0 && level > MaxLevel || MinLevel >= 0 && level < MinLevel)
            {
                return null;
            }
            // 图层已释放时渲染回调仍可能进来：直接返回空，别把 ObjectDisposedException 冒给 ArcGIS
            if (disposed)
            {
                return null;
            }
            // 图层被移除或程序退出时，在途请求也要停——原来令牌只来自 Esri，图层 Dispose 停不掉
            using CancellationTokenSource linkedCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken, disposeCts.Token);
            CancellationToken token = linkedCts.Token;

            TileCacheEntity cache = null;
            //TileCacheDbContext dbContext = null;
            byte[] data = null;
            int tryCount = 0;
            while (data == null && tryCount < 3)
            {
                try
                {
                    tryCount++;
                    if (EnableCache)
                    {
                        TileCacheDbContext dbContext = TileCacheDbContextPool.Rent();
                        try
                        {
                            cache = await dbContext.Tiles
                                 .Where(p => p.TemplateUrl == TemplateUrl && p.X == column && p.Y == row && p.Z == level)
                                 .FirstOrDefaultAsync(token);
                        }
                        finally
                        {
                            TileCacheDbContextPool.Return(dbContext);
                        }
                    }
                    if (cache != null)
                    {
                        data = cache.Data;
                    }
                    else
                    {
                        string url = TemplateUrl.Replace("{x}", column.ToString()).Replace("{y}", row.ToString()).Replace("{z}", level.ToString());
                        using var response = await httpClient.GetAsync(url, token);
                        using var content = response.EnsureSuccessStatusCode().Content;
                        data = await content.ReadAsByteArrayAsync(token);
                        data = await ConvertToValidImageFormatAsync(data);

                        if (EnableCache)
                        {
                            TileCacheEntity tileCache = null;
                            if (cacheDic.TryGetValue(url, out tileCache))
                            {
                                data = tileCache.Data;
                            }
                            else
                            {
                                tileCache = new TileCacheEntity()
                                {
                                    X = column,
                                    Y = row,
                                    Z = level,
                                    TemplateUrl = TemplateUrl,
                                    TileUrl = url,
                                    Data = data
                                };
                                cacheQueue.Enqueue(tileCache);
                                cacheDic.TryAdd(url, tileCache);
                                await EnsureCacheCapacityAsync(token);
                            }
                        }
                    }
                }
                catch (OperationCanceledException ex)
                {
                    throw;
                }
                catch (Exception ex)
                {
                    if (tryCount >= 3)
                    {
                        return null;
                    }
                    else
                    {
                        continue;
                    }
                }
                if (data == null)
                {
                    await Task.Delay(500, token);
                }
            }
            return new ImageTileData(level, row, column, data, "");
        }

        private static bool IsJpg(byte[] bytes)
        {
            if (bytes.Length < 2) return false;
            // JPG签名: FF D8
            return bytes[0] == 0xFF &&
                   bytes[1] == 0xD8;
        }

        private static bool IsPng(byte[] bytes)
        {
            if (bytes.Length < 8) return false;
            // PNG签名: 89 50 4E 47 0D 0A 1A 0A
            return bytes[0] == 0x89 &&
                   bytes[1] == 0x50 &&
                   bytes[2] == 0x4E &&
                   bytes[3] == 0x47 &&
                   bytes[4] == 0x0D &&
                   bytes[5] == 0x0A &&
                   bytes[6] == 0x1A &&
                   bytes[7] == 0x0A;
        }

        private async Task<byte[]> ConvertToValidImageFormatAsync(byte[] imageBytes)
        {
            //ArcGIS Maps SDK仅支持JPG或PNG
            if (IsJpg(imageBytes) || IsPng(imageBytes))
            {
                return imageBytes;
            }
            if (OperatingSystem.IsWindows())
            {
                // 解码+重编码是纯 CPU 的同步操作，放到线程池，别占着 ArcGIS 的回调线程
                return await Task.Run(() =>
                {
                    using var image = new MagickImage(imageBytes);
                    if (image.Format is MagickFormat.Jpg or MagickFormat.Png or MagickFormat.Png
                        or MagickFormat.Png00 or MagickFormat.Png24 or MagickFormat.Png32
                        or MagickFormat.Png48 or MagickFormat.Png64 or MagickFormat.Png8)
                    {
                        return imageBytes;
                    }
                    image.Format = MagickFormat.Png;
                    using var ms = new MemoryStream();
                    image.Write(ms);
                    return ms.ToArray();
                });
            }
            else
            {
                // 安卓端没有 Magick 的原生库，由 MAUI 启动时注册系统 Bitmap 实现；
                // 未注册或转换失败时退回原始字节，宁可瓦片显示异常也不要让整个瓦片图层崩掉
                if (TileImageConverter.ConvertToPngAsync != null)
                {
                    try
                    {
                        byte[] png = await TileImageConverter.ConvertToPngAsync(imageBytes);
                        if (png != null)
                        {
                            return png;
                        }
                    }
                    catch (Exception ex)
                    {
                        AppLogging.LogError("转换瓦片图像格式失败", ex);
                    }
                }
                return imageBytes;
            }
        }
    }
}

