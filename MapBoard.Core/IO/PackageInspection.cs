using MapBoard.Mapping.Model;
using MapBoard.Model;
using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.IO
{
    /// <summary>
    /// 地图包（.mbmpkg）的只读校验结果。
    /// 校验阶段不含任何副作用：解包到独立临时目录、解析 layers.json、检查每个图层能否定位数据源。
    /// 导入流程必须先拿到它，再决定是否动现有工程（D01：坏包不能抹掉当前图层）。
    /// </summary>
    internal sealed class PackageInspection : IDisposable
    {
        private PackageInspection()
        {
        }

        /// <summary>
        /// 解包目录（Dispose 时删除）
        /// </summary>
        public string TempDirectory { get; private set; }

        /// <summary>
        /// 包内 layers.json 的路径
        /// </summary>
        public string LayersJsonPath { get; private set; }

        /// <summary>
        /// 已解析（含旧版样式迁移）的图层信息
        /// </summary>
        public IReadOnlyList<ILayerInfo> Layers { get; private set; }

        /// <summary>
        /// 包内地理数据库路径；null 表示旧版 Shapefile 包
        /// </summary>
        public string MgdbPath { get; private set; }

        /// <summary>
        /// 图层名 → .shp 路径（旧版 Shapefile 包使用）
        /// </summary>
        public IReadOnlyDictionary<string, string> ShapefilePaths { get; private set; }

        /// <summary>
        /// 是否为移动地理数据库包
        /// </summary>
        public bool IsMobileGeodatabasePackage => MgdbPath != null;

        /// <summary>
        /// 只读校验地图包：任何一项不合法都抛 <see cref="InvalidDataException"/>，且不触碰现有工程数据。
        /// </summary>
        public static async Task<PackageInspection> InspectMapPackageAsync(string path)
        {
            string packageName = string.IsNullOrEmpty(path) ? string.Empty : Path.GetFileName(path);
            if (string.IsNullOrEmpty(path) || !File.Exists(path))
            {
                throw new InvalidDataException($"地图包“{packageName}”无法导入：文件不存在");
            }
            if (new FileInfo(path).Length == 0)
            {
                throw new InvalidDataException($"地图包“{packageName}”无法导入：文件为空");
            }

            string tempDirectory = PathUtility.GetTempDir().FullName;
            try
            {
                try
                {
                    await Task.Run(() => ZipFile.ExtractToDirectory(path, tempDirectory));
                }
                catch (Exception ex) when (ex is InvalidDataException or IOException)
                {
                    throw new InvalidDataException($"地图包“{packageName}”无法导入：压缩包已损坏（{ex.Message}）", ex);
                }

                string layersJsonPath = Path.Combine(tempDirectory, MapLayerCollection.LayersFileName);
                if (!File.Exists(layersJsonPath))
                {
                    throw new InvalidDataException($"地图包“{packageName}”无法导入：缺少图层配置文件 {MapLayerCollection.LayersFileName}");
                }

                LayerCollection layers;
                try
                {
                    layers = LayerCollection.FromFile(layersJsonPath);
                }
                catch (InvalidDataException ex)
                {
                    throw new InvalidDataException($"地图包“{packageName}”无法导入：图层配置文件无法解析（{ex.Message}）", ex);
                }

                foreach (var layer in layers)
                {
                    if (string.IsNullOrWhiteSpace(layer.Name))
                    {
                        throw new InvalidDataException($"地图包“{packageName}”无法导入：存在没有名称的图层");
                    }
                }
                var duplicateName = layers
                    .GroupBy(p => p.Name)
                    .FirstOrDefault(g => g.Count() > 1)?.Key;
                if (duplicateName != null)
                {
                    throw new InvalidDataException($"地图包“{packageName}”无法导入：存在重复的图层名“{duplicateName}”");
                }

                string mgdbPath = Path.Combine(tempDirectory, MobileGeodatabase.MgdbFileName);
                var shapefilePaths = new Dictionary<string, string>();
                if (File.Exists(mgdbPath))
                {
                    // 数据库包：数据源就是数据库本身，逐表校验放到替换阶段（失败由回滚兜底）
                }
                else
                {
                    mgdbPath = null;
                    foreach (var layer in layers)
                    {
                        string shpPath = Path.Combine(tempDirectory, $"{layer.Name}.shp");
                        if (!File.Exists(shpPath))
                        {
                            throw new InvalidDataException(
                                $"地图包“{packageName}”无法导入：图层“{layer.Name}”缺少数据源（.geodatabase 或 .shp）");
                        }
                        shapefilePaths[layer.Name] = shpPath;
                    }
                }

                return new PackageInspection
                {
                    TempDirectory = tempDirectory,
                    LayersJsonPath = layersJsonPath,
                    Layers = layers.ToList(),
                    MgdbPath = mgdbPath,
                    ShapefilePaths = shapefilePaths,
                };
            }
            catch
            {
                TryDeleteDirectory(tempDirectory);
                throw;
            }
        }

        /// <summary>
        /// 删除解包目录。清理失败不影响主流程，只记日志。
        /// </summary>
        public void Dispose()
        {
            TryDeleteDirectory(TempDirectory);
            TempDirectory = null;
        }

        private static void TryDeleteDirectory(string directory)
        {
            if (string.IsNullOrEmpty(directory) || !Directory.Exists(directory))
            {
                return;
            }
            try
            {
                Directory.Delete(directory, true);
            }
            catch (Exception ex)
            {
                Logging.AppLogging.LogError($"清理地图包临时目录失败：{directory}", ex);
            }
        }
    }
}
