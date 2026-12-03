using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Logging;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.IO
{
    /// <summary>
    /// 移动地理数据库（layers.geodatabase）的 <see cref="Geodatabase"/> 连接生命周期。
    /// 只负责“打开/关闭/替换文件后重开”，不负责决定是否覆盖用户数据（那是 <see cref="Package"/> 的事）。
    /// 文件级动作全部交给 <see cref="ProjectFileSafety"/>，所以这里能讲的只剩“先关库、再动文件、再开库”。
    /// </summary>
    public static class MobileGeodatabase
    {
        public const string MgdbFileName = "layers.geodatabase";

        private static string dataDirectory;

        /// <summary>
        /// 工程数据库文件路径。数据目录由 <see cref="InitializeAsync"/> 注入（B11.1 之前读静态 FolderPaths）。
        /// </summary>
        public static string MgdbFilePath => dataDirectory == null ? null : Path.Combine(dataDirectory, MgdbFileName);

        public static Geodatabase Current { get; private set; }

        /// <summary>
        /// 最近一次打开失败（且已隔离损坏文件）的原始异常；null 表示没有发生
        /// </summary>
        public static Exception LastOpenError { get; private set; }

        /// <summary>
        /// 最近一次被隔离的损坏库文件名（如 <c>layers.geodatabase.corrupt-20261201_101500_123</c>）；null 表示没有发生
        /// </summary>
        public static string LastQuarantinedFile { get; private set; }

        public static Task CopyToDirAsync(string directory)
        {
            return Task.Run(() =>
            {
                File.Copy(MgdbFilePath, Path.Combine(directory, MgdbFileName));
            });
        }

        public static async Task<GeodatabaseFeatureTable> CreateMgdbLayerAsync(GeometryType type, string name, string folder = null, IEnumerable<FieldInfo> fields = null)
        {
            //排除由ArcGIS自动创建的临时字段，判断字段合法性
            fields = fields
                .Where(p => !p.IsIdField())//ID
                .Where(p => !p.Name.Equals("shape_leng", StringComparison.CurrentCultureIgnoreCase))//长度
                .Where(p => !p.Name.Equals("shape_area", StringComparison.CurrentCultureIgnoreCase));//面积

            fields.CheckInvalidFieldNames();

            TableDescription td = new TableDescription(name, SpatialReferences.Wgs84, type);
            foreach (var field in fields)
            {
                td.FieldDescriptions.Add(field.ToFieldDescription());
            }
            var table = await Current.CreateTableAsync(td);
            await table.LoadAsync();
            return table;
        }

        /// <summary>
        /// 初始化数据库连接。库文件存在但打不开时：改名保留原文件（不销毁证据），记录错误，然后新建空库让程序可用。
        /// </summary>
        /// <param name="dataPath">数据目录（layers.geodatabase 所在目录）。由调用方注入，不再读全局路径。</param>
        public static async Task InitializeAsync(string dataPath)
        {
            if (string.IsNullOrEmpty(dataPath))
            {
                throw new ArgumentException("数据目录不能为空", nameof(dataPath));
            }
            dataDirectory = dataPath;

            Close();
            LastOpenError = null;
            LastQuarantinedFile = null;

            if (!Directory.Exists(dataPath))
            {
                Directory.CreateDirectory(dataPath);
            }

            if (!File.Exists(MgdbFilePath))
            {
                Current = await Geodatabase.CreateAsync(MgdbFilePath);
                return;
            }

            try
            {
                Current = await Geodatabase.OpenAsync(MgdbFilePath);
            }
            catch (Exception ex)
            {
                // 原实现是空 catch，留下 Current == null，随后到处 NRE（D02）
                LastOpenError = ex;
                AppLogging.LogError("打开工程数据库失败，将隔离损坏文件并新建空库", ex);

                string quarantinedPath;
                try
                {
                    quarantinedPath = ProjectFileSafety.Quarantine(MgdbFilePath);
                }
                catch (Exception quarantineException)
                {
                    AppLogging.LogError("隔离损坏的工程数据库失败", quarantineException);
                    throw new ProjectFileException(
                        $"工程数据库已损坏且无法保留原文件（{quarantineException.Message}）。请检查数据目录权限后重新启动。",
                        false,
                        ex);
                }

                LastQuarantinedFile = Path.GetFileName(quarantinedPath);
                Current = await Geodatabase.CreateAsync(MgdbFilePath);
            }
        }

        /// <summary>
        /// 导入时替换数据库：先关库，再把旧库改名为回滚点，然后落新库（或建空库）并打开。
        /// 任何一步失败都会先自行恢复到“替换前”状态再抛异常，调用方不需要（也不应该）在拿到异常后再猜回滚点。
        /// </summary>
        /// <param name="newMgdbPath">新库文件路径；null 表示旧版 Shapefile 包，建一个空库供逐层导入</param>
        /// <returns>回滚点路径；导入前没有库文件时为 null</returns>
        /// <exception cref="ProjectFileException">替换失败；RolledBack 表示是否已恢复原数据库</exception>
        public static async Task<string> BeginReplaceAsync(string newMgdbPath)
        {
            Close();
            string rollbackPath = null;
            bool replacementInstalled = false;
            try
            {
                rollbackPath = ProjectFileSafety.CreateRollbackPoint(MgdbFilePath);
                replacementInstalled = true;
                if (newMgdbPath == null)
                {
                    Current = await Geodatabase.CreateAsync(MgdbFilePath);
                }
                else
                {
                    File.Copy(newMgdbPath, MgdbFilePath, true);
                    Current = await Geodatabase.OpenAsync(MgdbFilePath);
                }
                return rollbackPath;
            }
            catch (Exception ex)
            {
                AppLogging.LogError("替换工程数据库失败，正在恢复原数据库", ex);
                bool restored = await TryRestoreBeforeReplaceAsync(rollbackPath, replacementInstalled);
                string rollbackHint = rollbackPath == null
                    ? string.Empty
                    : $"原库已保留为“{Path.GetFileName(rollbackPath)}”。";
                throw new ProjectFileException(
                    restored
                        ? $"替换工程数据库失败，已恢复原数据库。原因：{ex.Message}"
                        : $"替换工程数据库失败，且无法恢复原数据库。{rollbackHint}请勿继续操作并联系开发者。原因：{ex.Message}",
                    restored,
                    ex);
            }
        }

        /// <summary>
        /// <see cref="BeginReplaceAsync"/> 失败后的自愈：删掉可能残留的新库文件，把回滚点恢复回去并重新打开。
        /// 这里刻意不走 <see cref="InitializeAsync"/>：它对“打不开”的处理是隔离+建空库，
        /// 会把刚恢复出来的旧库再次当成损坏文件改名，语义错误。
        /// </summary>
        private static async Task<bool> TryRestoreBeforeReplaceAsync(string rollbackPath, bool replacementInstalled)
        {
            try
            {
                Close();
                if (replacementInstalled && File.Exists(MgdbFilePath))
                {
                    File.Delete(MgdbFilePath);
                }
                if (rollbackPath == null)
                {
                    // 替换前本来就没有库文件，恢复成空库
                    Current = await Geodatabase.CreateAsync(MgdbFilePath);
                    return true;
                }
                ProjectFileSafety.RestoreRollbackPoint(rollbackPath, MgdbFilePath);
                Current = await Geodatabase.OpenAsync(MgdbFilePath);
                return true;
            }
            catch (Exception restoreException)
            {
                AppLogging.LogError("替换工程数据库失败后恢复原数据库也失败", restoreException);
                return false;
            }
        }

        /// <summary>
        /// 导入成功后删除回滚点
        /// </summary>
        public static void CommitReplace(string rollbackPath)
        {
            ProjectFileSafety.CommitRollbackPoint(rollbackPath);
        }

        /// <summary>
        /// 导入失败后恢复导入前的库文件并重新连接。
        /// 恢复出来的旧库若打不开，直接抛出——不能走隔离+建空库，否则等于把用户的原库又改名换成一个空库。
        /// </summary>
        public static async Task RollbackReplaceAsync(string rollbackPath)
        {
            Close();
            if (File.Exists(MgdbFilePath))
            {
                File.Delete(MgdbFilePath);
            }
            if (rollbackPath == null)
            {
                // 导入前本来就没有库文件，恢复成空工程
                Current = await Geodatabase.CreateAsync(MgdbFilePath);
                return;
            }
            ProjectFileSafety.RestoreRollbackPoint(rollbackPath, MgdbFilePath);
            Current = await Geodatabase.OpenAsync(MgdbFilePath);
        }

        /// <summary>
        /// 关闭连接（可重复调用）
        /// </summary>
        public static void Close()
        {
            if (Current == null)
            {
                return;
            }
            try
            {
                Current.Close();
            }
            catch (Exception ex)
            {
                AppLogging.LogError("关闭工程数据库时出错", ex);
            }
            Current = null;
        }
    }
}
