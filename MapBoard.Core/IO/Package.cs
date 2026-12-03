using MapBoard.Model;
using MapBoard.Mapping;
using MapBoard.Logging;
using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Threading.Tasks;
using MapBoard.Mapping.Model;
using System.Threading;
using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;

namespace MapBoard.IO
{
    /// <summary>
    /// 基于Zip的地图画板工程文件包
    /// </summary>
    public static class Package
    {
        /// <summary>
        /// 备份
        /// </summary>
        /// <param name="layers"></param>
        /// <param name="maxCount"></param>
        /// <param name="paths">目录集合（备份目录、数据目录）</param>
        /// <returns></returns>
        public static async Task BackupAsync(MapLayerCollection layers, int maxCount, IFolderPaths paths)
        {
            await ExportMapAsync(Path.Combine(paths.BackupPath,
                DateTime.Now.ToString("yyyyMMdd_HHmmss") + ".mbmpkg"),
                layers, true);

            var files = Directory.EnumerateFiles(paths.BackupPath).ToList();
            if (files.Count > maxCount)
            {
                foreach (var file in files
                    .Select(p => new FileInfo(p))
                    .ToList()
                    .OrderByDescending(p => p.LastWriteTime)
                    .Skip(maxCount)
                    .ToList())
                {
                    file.Delete();
                }
            }
        }

        /// <summary>
        /// 导出图层到图层包
        /// </summary>
        /// <param name="path"></param>
        /// <param name="layer"></param>
        /// <param name="layers">图层集合</param>
        /// <param name="copyOnly">是否仅简单复制而非重建</param>
        /// <returns></returns>
        public static async Task ExportLayerAsync(string path, IMapLayerInfo layer)
        {
            if (layer is not MgdbMapLayerInfo mgdbLayer)
            {
                throw new NotSupportedException($"只支持{nameof(MgdbMapLayerInfo)}");
            }
            if (!Directory.Exists(Path.GetDirectoryName(path)))
            {
                Directory.CreateDirectory(Path.GetDirectoryName(path));
            }
            DirectoryInfo directory = PathUtility.GetTempDir();
            try
            {
                Geodatabase newMgdb = await Geodatabase.CreateAsync(Path.Combine(directory.FullName, MobileGeodatabase.MgdbFileName));
                try
                {
                    await CopyTableToMgdbRebuildAsync(mgdbLayer.Table, newMgdb);
                }
                finally
                {
                    // D38：异常路径上也要关库，否则 Esri 还占着临时目录里的文件，最后那个 TryDeleteDirectory 必然失败
                    newMgdb.Close();
                }


                File.WriteAllText(Path.Combine(directory.FullName, MapLayerCollection.LayerFileName), Newtonsoft.Json.JsonConvert.SerializeObject(layer));

                await ZipDirAsync(directory.FullName, path);
            }
            finally
            {
                // D38：临时目录原来从不清理，每次导出都在 %TEMP% 留一份完整的库副本
                PathUtility.TryDeleteDirectory(directory);
            }
        }

        /// <summary>
        /// 导出所有图层到地图包
        /// </summary>
        /// <param name="path">目标路径</param>
        /// <param name="layers">图层集合</param>
        /// <param name="copyOnly">是否仅简单复制而非重建</param>
        /// <returns></returns>
        public static async Task ExportMapAsync(string path, MapLayerCollection layers, bool copyOnly)
        {
            if (!Directory.Exists(Path.GetDirectoryName(path)))
            {
                Directory.CreateDirectory(Path.GetDirectoryName(path));
            }
            DirectoryInfo directory = PathUtility.GetTempDir();
            try
            {
                if (copyOnly)
                {
                    await MobileGeodatabase.CopyToDirAsync(directory.FullName);
                }
                else
                {
                    Geodatabase newMgdb = await Geodatabase.CreateAsync(Path.Combine(directory.FullName, MobileGeodatabase.MgdbFileName));
                    try
                    {
                        //不知道为什么，这里GeodatabaseFeatureTables中有些Table，没有Load，可能是其他代码的问题，导致出现了部分废弃的表
                        foreach (var table in MobileGeodatabase.Current.GeodatabaseFeatureTables.Where(p => p.LoadStatus == Esri.ArcGISRuntime.LoadStatus.Loaded))
                        {
                            await CopyTableToMgdbRebuildAsync(table, newMgdb);
                        }
                    }
                    finally
                    {
                        // D38：异常路径上也要关库，否则临时目录删不掉（复核第 2 轮指出这处漏了）
                        newMgdb.Close();
                    }
                }
                layers.Save(Path.Combine(directory.FullName, MapLayerCollection.LayersFileName));

                await ZipDirAsync(directory.FullName, path);
            }
            finally
            {
                // D38：见 ExportLayerAsync——备份/导出地图包都会整库复制进临时目录
                PathUtility.TryDeleteDirectory(directory);
            }
        }

        /// <summary>
        /// 导入图层包
        /// </summary>
        /// <param name="path"></param>
        public static async Task ImportLayerAsync(string path, MapLayerCollection layers)
        {
            DirectoryInfo tempDirectoryInfo = PathUtility.GetTempDir();
            string tempDir = tempDirectoryInfo.FullName;
            try
            {
                ZipFile.ExtractToDirectory(path, tempDir);

                MgdbMapLayerInfo layer = Newtonsoft.Json.JsonConvert.DeserializeObject<MgdbMapLayerInfo>(
                       File.ReadAllText(Path.Combine(tempDir, MapLayerCollection.LayerFileName)));

                var mgdbPath = Path.Combine(tempDir, MobileGeodatabase.MgdbFileName);

                if (File.Exists(mgdbPath))
                {
                    var layerMgdb = await Geodatabase.OpenAsync(mgdbPath);
                    try
                    {
                        var oldTable = layerMgdb.GetGeodatabaseFeatureTable(layer.SourceName) ?? throw new Exception("图层包中的数据库找不到对应的图层表");
                        await oldTable.LoadAsync();
                        //这里后面需要考虑一下名称一致的问题，写一个函数，用来生成不重复的文件名
                        layer = layer.Clone() as MgdbMapLayerInfo;//重新生成SourceName
                        await CopyTableToMgdbRebuildAsync(oldTable, MobileGeodatabase.Current, layer.SourceName);
                    }
                    finally
                    {
                        // D38：异常路径上也要关库，否则临时目录删不掉
                        layerMgdb.Close();
                    }
                }
                else if (File.Exists(Path.Combine(tempDir, $"{layer.Name}.shp")))
                {
                    var shp = Path.Combine(tempDir, $"{layer.Name}.shp");
                    ShapefileFeatureTable shpTable = new ShapefileFeatureTable(shp);
                    try
                    {
                        await shpTable.LoadAsync();
                        await PackageMigration.ImportOldVersionFeatureTableAsync(layer.SourceName, shpTable, layer.Fields);
                    }
                    finally
                    {
                        // D38：异常路径上也要关表，否则临时目录删不掉（复核第 2 轮指出这处漏了）
                        shpTable.Close();
                    }
                }
                else
                {
                    throw new Exception($"找不到图层{layer.Name}的可导入源（包括gdb和shp）");
                }

                if (layers.Any(p => p.Name == layer.Name))
                {
                    layer.Name = GetNoDuplicateName(layer.Name, layers.Select(p => p.Name));
                }
                await layers.AddAndLoadAsync(layer);
            }
            finally
            {
                // D38：解包出来的临时目录原来从不清理
                PathUtility.TryDeleteDirectory(tempDirectoryInfo);
            }
        }

        /// <summary>
        /// 导入地图包。
        /// 先做零副作用的完整校验，校验不过就直接抛，现有工程一个字节都不动（D01）；
        /// 校验通过后进入提交阶段：旧库改名当回滚点，任何一步失败都恢复到导入前状态。
        /// </summary>
        /// <param name="path">地图包路径</param>
        /// <param name="layers">当前图层集合</param>
        /// <remarks>
        /// 数据目录只从 <see cref="MapLayerCollection.FolderPaths"/> 取：本方法既要用它做
        /// <c>layers.json</c> 快照，<c>layers.Save()</c> 落盘也会走同一个来源。B11.1 复核发现
        /// 之前参数与图层集合各带一份路径，调用方传错就是“数据与配置分处两地”。
        /// </remarks>
        public static async Task ImportMapAsync(string path, MapLayerCollection layers)
        {
            if (layers == null)
            {
                throw new ArgumentNullException(nameof(layers));
            }
            IFolderPaths paths = layers.FolderPaths
                ?? throw new InvalidOperationException("图层集合未注入目录集合，无法确定数据目录");

            using PackageInspection inspection = await PackageInspection.InspectMapPackageAsync(path);

            // 导入前的图层配置快照：回滚后要靠它重建内存中的图层
            string layersFilePath = Path.Combine(paths.DataPath, MapLayerCollection.LayersFileName);
            string previousLayersSnapshot = Path.Combine(inspection.TempDirectory, "layers.previous.json");
            if (File.Exists(layersFilePath))
            {
                File.Copy(layersFilePath, previousLayersSnapshot, true);
            }

            // 提交阶段：BeginReplaceAsync 内部自愈，失败时已经恢复原数据库，内存图层也还没动
            string rollbackPath;
            try
            {
                rollbackPath = await MobileGeodatabase.BeginReplaceAsync(inspection.MgdbPath);
            }
            catch (ProjectFileException)
            {
                throw;
            }

            try
            {
                layers.Clear();
                if (inspection.IsMobileGeodatabasePackage)
                {
                    foreach (var layer in inspection.Layers)
                    {
                        await layers.AddAndLoadAsync(layer);
                    }
                }
                else
                {
                    foreach (var layer in inspection.Layers)
                    {
                        string shpPath = inspection.ShapefilePaths[layer.Name];
                        ShapefileFeatureTable shpTable = new ShapefileFeatureTable(shpPath);
                        try
                        {
                            await shpTable.LoadAsync();
                            await PackageMigration.ImportOldVersionFeatureTableAsync(layer.SourceName, shpTable, layer.Fields);
                        }
                        finally
                        {
                            shpTable.Close();
                        }
                        await layers.AddAndLoadAsync(layer);
                    }
                }

                layers.Save();
                MobileGeodatabase.CommitReplace(rollbackPath);
            }
            catch (Exception ex)
            {
                bool rolledBack = await TryRollbackAsync(ex, layers, rollbackPath, previousLayersSnapshot, layersFilePath);
                string rollbackFileName = rollbackPath == null ? null : Path.GetFileName(rollbackPath);
                string message = rolledBack
                    ? $"导入失败，已回滚到导入前的工程。原因：{ex.Message}"
                    : rollbackFileName == null
                        ? $"导入失败，且回滚未成功。请勿继续操作并联系开发者。原因：{ex.Message}"
                        : $"导入失败，且回滚未成功。原库已保留为“{rollbackFileName}”，请勿继续操作并联系开发者。原因：{ex.Message}";
                AppLogging.LogError(message, ex);
                throw new ProjectFileException(message, rolledBack, ex);
            }
        }

        /// <summary>
        /// 回滚到导入前状态：恢复库文件、恢复 layers.json、重建内存图层。
        /// </summary>
        /// <returns>是否回滚成功</returns>
        private static async Task<bool> TryRollbackAsync(Exception originalException, MapLayerCollection layers, string rollbackPath, string previousLayersSnapshot, string layersFilePath)
        {
            try
            {
                await MobileGeodatabase.RollbackReplaceAsync(rollbackPath);

                layers.Clear();
                if (File.Exists(previousLayersSnapshot))
                {
                    File.Copy(previousLayersSnapshot, layersFilePath, true);
                    LayerCollection previousLayers = LayerCollection.FromFile(layersFilePath);
                    foreach (var layer in previousLayers)
                    {
                        await layers.AddAndLoadAsync(layer);
                    }
                }
                else if (File.Exists(layersFilePath))
                {
                    File.Delete(layersFilePath);
                }
                return true;
            }
            catch (Exception rollbackException)
            {
                AppLogging.LogError("导入失败后回滚也失败", rollbackException);
                AppLogging.LogError("导入失败的原始异常", originalException);
                return false;
            }
        }

        private static async Task<GeodatabaseFeatureTable> CopyTableToMgdbRebuildAsync(GeodatabaseFeatureTable table, Geodatabase mgdb, string newName = null)
        {
            newName ??= table.TableName;
            TableDescription td = new TableDescription(newName, table.SpatialReference, table.GeometryType);
            foreach (var field in table.EditableAttributeFields)
            {
                td.FieldDescriptions.Add(new FieldDescription(field.Name, field.FieldType));
            }
            var newTable = await mgdb.CreateTableAsync(td);
            var features = await table.QueryFeaturesAsync(new QueryParameters());
            await newTable.AddFeaturesAsync(features);
            return newTable;
        }
        private static string GetNoDuplicateName(string name, IEnumerable<string> existedNames)
        {
            var set = existedNames.ToHashSet();
            if (!set.Contains(name))
            {
                return name;
            }

            int i = 2;
            while (set.Contains($"{name} ({i})"))
            {
                i++;
            }
            return $"{name} ({i})";
        }
        /// <summary>
        /// 压缩一个目录
        /// </summary>
        /// <param name="dir"></param>
        /// <param name="path"></param>
        /// <returns></returns>
        private static async Task ZipDirAsync(string dir, string path)
        {
            if (File.Exists(path))
            {
                File.Delete(path);
            }
            await Task.Run(() =>
            {
                ZipFile.CreateFromDirectory(dir, path, CompressionLevel.Fastest, false);
            });
        }
    }
}