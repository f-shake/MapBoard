using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO.Abstractions;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.IO.Formats
{
    internal class Shapefile : IFeatureTableImporter, IFeatureTableExporter
    {
        /// <summary>
        /// 将图层要素导出为 shapefile。
        /// 空骨架（.shp/.shx/.dbf 头 + 字段表）由 <see cref="ShapefileSkeletonWriter"/> 写出，
        /// 要素由 Esri 的 <see cref="ShapefileFeatureTable"/> 写入，最后回填包围盒。
        /// </summary>
        public async Task ExportFeatureTableAsync(string path, IMapLayerInfo layer, IEnumerable<Feature> features)
        {
            string name = Path.GetFileNameWithoutExtension(path);
            string dir = Path.GetDirectoryName(path);
            List<FieldInfo> fields = BuildExportFields(layer.Fields);
            ShapefileSkeletonWriter.Write(layer.GeometryType, dir, name, fields, SpatialReferences.Wgs84.WkText);
            ShapefileFeatureTable shp = await ShapefileFeatureTable.OpenAsync(Path.Combine(dir, name + ".shp"));
            List<Feature> newFeatures = new List<Feature>();
            foreach (var feature in features)
            {
                var dic = new Dictionary<string, object>();
                foreach (var key in feature.Attributes.Keys.ToList())
                {
                    if (FieldExtension.IsIdField(key))
                    {
                        continue;
                    }
                    var value = feature.Attributes[key];
                    if (value is DateOnly dt)
                    {
                        value = dt.ToDateTime(TimeOnly.MinValue);
                    }
                    else if (value is long or ulong or uint)
                    {
                        if (value is long l && l > int.MaxValue
                            || value is ulong ul && ul > int.MaxValue
                            || value is uint ui && ui > int.MaxValue)
                        {
                            throw new Exception($"要素的属性{key}的值{value}大于Shapefile允许的最大值{int.MaxValue}");
                        }
                        value = Convert.ToInt32(value);
                    }
                    else if (value is string s)
                    {
                        if (s.Length > 254)
                        {
                            throw new Exception($"要素的属性{key}的值{value}长于Shapefile允许的最大长度254");
                        }
                    }

                    dic.Add(key.Length > 10 ? key[..10] : key, value);
                }
                var newFeature = shp.CreateFeature(dic, feature.Geometry);
                newFeatures.Add(newFeature);
            }
            await shp.AddFeaturesAsync(newFeatures);
            var extent = await shp.QueryExtentAsync(new QueryParameters());
            shp.Close();
            // 空图层查不到范围（null 或空 Envelope）：此时保持骨架里的全 0 包围盒。
            // 空 Envelope 的各坐标是 NaN，写进头部会把包围盒写坏（与 OpenLayers 的 D37 同理）。
            if (extent is { IsEmpty: false })
            {
                await UpdateExtentAsync(path, extent);
            }
        }

        /// <summary>
        /// 把图层字段整理成 shapefile 可用的字段表：排除 ID 字段、字段名截断到 10 个字符、
        /// 时间戳降级为日期。截断后若重名会抛异常——shapefile 的 .dbf 不允许同名字段。
        /// </summary>
        internal static List<FieldInfo> BuildExportFields(IEnumerable<FieldInfo> layerFields)
        {
            List<FieldInfo> fields = new List<FieldInfo>();
            foreach (var field in layerFields)
            {
                if (field.IsIdField())
                {
                    continue;
                }
                string fieldName = field.Name.Length > 10 ? field.Name[..10] : field.Name;
                var type = field.Type == FieldInfoType.DateTime ? FieldInfoType.Date : field.Type;
                if (fields.Any(p => p.Name == fieldName))
                {
                    throw new Exception($"截断至长度10后的字段名存在重复：{fieldName}");
                }
                fields.Add(new FieldInfo(fieldName, field.DisplayName, type));
            }
            return fields;
        }

        /// <summary>
        /// 重新计算并更新Shapefile的空间范围。
        /// shapefile 规范要求 .shp 与 .shx 的 100 字节头除文件长度字段外保持一致（含包围盒），
        /// 只回填 .shp 会让 GDAL/QGIS 等工具把图层范围读成 (0,0)（见台账 D61）。
        /// </summary>
        public static async Task UpdateExtentAsync(string path, Envelope extent)
        {
            byte[] extentBytes = new byte[32];
            //shapefile 的包围盒是小端 double，不是头部那种大端整数
            WriteDoubleLE(extent.XMin, extentBytes, 0);
            WriteDoubleLE(extent.YMin, extentBytes, 8);
            WriteDoubleLE(extent.XMax, extentBytes, 16);
            WriteDoubleLE(extent.YMax, extentBytes, 24);

            string shxPath = Path.ChangeExtension(path, ".shx");
            // 先把两个文件都打开、再一起写：任一个打不开就一个字节都不写，
            // 避免留下「.shp 已是新范围、.shx 还是旧范围」的不一致中间态
            using FileStream shpStream = OpenExtentStream(path);
            using FileStream shxStream = File.Exists(shxPath) ? OpenExtentStream(shxPath) : null;

            await shpStream.WriteAsync(extentBytes.AsMemory(0, 32));
            if (shxStream != null)
            {
                await shxStream.WriteAsync(extentBytes.AsMemory(0, 32));
            }
        }

        private static FileStream OpenExtentStream(string path)
        {
            var stream = new FileStream(path, FileMode.Open, FileAccess.ReadWrite);
            try
            {
                stream.Seek(36, SeekOrigin.Begin);
                return stream;
            }
            catch
            {
                stream.Dispose();
                throw;
            }
        }

        public ValueTask<IEnumerable<FeatureTable>> GetFeatureTablesAsync(string path)
        {
            return ValueTask.FromResult<IEnumerable<FeatureTable>>([new ShapefileFeatureTable(path)]);
        }

        public string GetLayerName(FeatureTable featureTable)
        {
            return Path.GetFileNameWithoutExtension(((ShapefileFeatureTable)featureTable).Path);
        }

        public void OnLayerImported(FeatureTable featureTable, IMapLayerInfo layer)
        {
        }

        private static void WriteDoubleLE(double value, byte[] buffer, int offset)
        {
            byte[] little = BitConverter.GetBytes(value);
            Buffer.BlockCopy(little, 0, buffer, offset, 8);
        }
    }
}
