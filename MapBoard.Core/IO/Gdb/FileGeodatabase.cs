#if !RELEASEWITHOUTGDAL
using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO.Abstractions;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MaxRev.Gdal.Core;
using OSGeo.OGR;
using OSGeo.OSR;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Reflection.Emit;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Xml.Linq;
using AFeature = Esri.ArcGISRuntime.Data.Feature;
using AFieldInfo = Esri.ArcGISRuntime.Data.Field;
using AGeometry = Esri.ArcGISRuntime.Geometry.Geometry;
using APolygon = Esri.ArcGISRuntime.Geometry.Polygon;
using APolyline = Esri.ArcGISRuntime.Geometry.Polyline;
using ASR = Esri.ArcGISRuntime.Geometry.SpatialReference;
using FieldType = OSGeo.OGR.FieldType;
using OFeature = OSGeo.OGR.Feature;
using OGeometry = OSGeo.OGR.Geometry;
using OSR = OSGeo.OSR.SpatialReference;

namespace MapBoard.IO.Gdb;

public class FileGeodatabase : IMemoryLayerImporter
{
    private DataSource dataSource;

    private string gdbPath;

    private List<SimpleLayer> Convert(string path, CancellationToken cancellationToken = default)
    {
        gdbPath = Path.GetFullPath(path);

        cancellationToken.ThrowIfCancellationRequested();
        GdalBase.ConfigureAll();
        Driver driver = Ogr.GetDriverByName("OpenFileGDB");
        dataSource = driver.Open(gdbPath, 0);
        if(dataSource==null)
        {
            throw new Exception("无法读取GDB，数据可能已损坏");
        }
        var gdbItems = dataSource.ExecuteSQL("SELECT * FROM GDB_Items ", null, null);
        Dictionary<string, string> name2Alias = new Dictionary<string, string>();
        if (gdbItems != null)
        {
            gdbItems.ResetReading();
            OFeature feature;
            while ((feature = gdbItems.GetNextFeature()) != null)
            {
                try
                {
                    string name = feature.GetFieldAsString("Name");
                    string def = feature.GetFieldAsString("Definition");
                    if (!string.IsNullOrWhiteSpace(def))
                    {
                        XElement xDef = XElement.Parse(def);
                        var aliases = xDef.Elements("AliasName");
                        if (aliases.Any())
                        {
                            name2Alias.Add(name, aliases.First().Value);
                        }
                    }
                }
                catch (Exception ex)
                {
                    Debug.Assert(false);
                }
                feature.Dispose();
            }
        }

        var layers = new List<SimpleLayer>();

        try
        {
            for (int i = 0; i < dataSource.GetLayerCount(); i++)
            {
                cancellationToken.ThrowIfCancellationRequested();
                //获取图层
                Layer layer = dataSource.GetLayerByIndex(i);
                if (layer.GetSpatialRef() == null)
                {
                    continue;
                }
                try
                {
                    var importingLayer = GetTableDescription(layer);

                    if (name2Alias.TryGetValue(importingLayer.Name, out string value) && !string.IsNullOrWhiteSpace(value))
                    {
                        importingLayer.Name = value;
                    }
                    importingLayer.Features = ConvertFeatures(layer, importingLayer.SpatialReference);

                    layers.Add(importingLayer);
                }
                catch (Exception ex)
                {
                    throw new Exception($"无法创建图层{layer.GetNameUTF8()}：{ex.Message}");
                }
            }
        }
        finally
        {

        }

        return layers;
    }

    private static int GetEpsgId(OSR sr)
    {
        string authCode = sr.GetAuthorityCode("PROJCS") ?? sr.GetAuthorityCode("GEOGCS");
        if (authCode == null || !int.TryParse(authCode, out int epsgCode))
        {
            return 0;
        }

        return epsgCode;
    }

    private void Assert(bool value, string message)
    {
        if (!value)
        {
            throw new ArgumentException(message);
        }
    }

    private List<SimpleFeature> ConvertFeatures(Layer layer, ASR sr)
    {
        List<SimpleFeature> newFeatures = new List<SimpleFeature>();
        while (true)
        {
            OFeature feature = layer.GetNextFeature();
            if (null == feature)
            {
                break;
            }
            var attr = GetAttributes(layer.GetFIDColumn(), feature);
            AGeometry geom = layer.GetGeomType() == wkbGeometryType.wkbNone ? null : GetGeometry(feature, sr);
            newFeatures.Add(new SimpleFeature(attr, geom));
        }
        return newFeatures;
    }

    private APolyline ConvertMultiCurve(OGeometry geom, ASR sr)
    {
        Assert(geom.GetGeometryType() is wkbGeometryType.wkbMultiCurve or wkbGeometryType.wkbMultiCurveZ
            or wkbGeometryType.wkbMultiCurveZM or wkbGeometryType.wkbMultiCurveM, "不是MultiCurve");
        return ConvertMultiPolyline(geom.GetLinearGeometry(1, []), sr);
    }

    private APolygon ConvertMultiPolygon(OGeometry geom, ASR sr)
    {
        Assert(geom.GetGeometryType() is wkbGeometryType.wkbMultiPolygon
            or wkbGeometryType.wkbMultiPolygon25D
            or wkbGeometryType.wkbMultiPolygonM
            or wkbGeometryType.wkbMultiPolygonZM
            , "不是MultiPolygon");

        List<IList<MapPoint>> list = new List<IList<MapPoint>>();
        for (int i = 0; i < geom.GetGeometryCount(); i++)
        {
            list.AddRange(GetPoints3(geom.GetGeometryRef(i), sr));
        }
        var polygon = new APolygon(list);
        return polygon;
    }

    private APolyline ConvertMultiPolyline(OGeometry geom, ASR sr)
    {
        Assert(geom.GetGeometryType() is wkbGeometryType.wkbMultiLineString
            or wkbGeometryType.wkbMultiLineStringM
            or wkbGeometryType.wkbMultiLineStringZM, "不是MultiPolyline");

        var polyline = new APolyline(GetPoints3(geom, sr));
        return polyline;
    }

    private APolygon ConvertMultiSurface(OGeometry geom, ASR sr)
    {
        Assert(geom.GetGeometryType() is wkbGeometryType.wkbMultiSurface or wkbGeometryType.wkbMultiSurfaceZ, "不是MultiSurface");
        return ConvertMultiPolygon(geom.GetLinearGeometry(1, []), sr);
    }

    private MapPoint ConvertPoint(OGeometry geom, ASR sr)
    {
        Assert(geom.GetGeometryType() is wkbGeometryType.wkbPoint
            or wkbGeometryType.wkbPointM
            or wkbGeometryType.wkbPointZM, "不是Point");
        return GetPoint(geom, 0, sr);
    }

    private APolygon ConvertPolygon(OGeometry geom, ASR sr)
    {
        Assert(geom.GetGeometryType() is wkbGeometryType.wkbPolygon
            or wkbGeometryType.wkbPolygonM
            or wkbGeometryType.wkbPolygonZM
            or wkbGeometryType.wkbSurface, "不是Polygon");

        var polygon = new APolygon(GetPoints3(geom, sr));
        return polygon;
    }

    private APolyline ConvertPolyline(OGeometry geom, ASR sr)
    {
        Assert(geom.GetGeometryType() is wkbGeometryType.wkbLineString, "不是LineString");
        var line = new APolyline(GetPoints2(geom, sr));
        return line;
    }

    public static readonly object UnknownFieldType = new object();

    private Dictionary<string, object> GetAttributes(string idFieldName, OFeature feature)
    {
        Dictionary<string, object> dic = new Dictionary<string, object>();
        var id = feature.GetFID();
        dic.Add(idFieldName, id);
        for (int i = 0; i < feature.GetFieldCount(); i++)
        {
            var fieldDef = feature.GetFieldDefnRef(i);
            string name = fieldDef.GetNameUTF8();
            object value = fieldDef.GetFieldType() switch
            {
                FieldType.OFTInteger => feature.GetFieldAsInteger(i),
                FieldType.OFTReal => feature.GetFieldAsDouble(i),
                FieldType.OFTString => feature.GetFieldAsStringUTF8(i),
                FieldType.OFTWideString => feature.GetFieldAsStringUTF8(i),
                FieldType.OFTDate => GetDatetime(feature, i) == null ? null : DateOnly.FromDateTime(GetDatetime(feature, i).Value),
                FieldType.OFTInteger64 => feature.GetFieldAsInteger64(i),
                FieldType.OFTDateTime => GetDatetime(feature, i),
                _ => UnknownFieldType
            };

            if (value == UnknownFieldType)
            {
                continue;
            }

            dic.Add(name, value);
        }
        return dic;

        DateTime? GetDatetime(OFeature feature, int index)
        {
            feature.GetFieldAsDateTime(index, out int year, out int month, out int day, out int hour, out int minute, out float second, out _);
            return year == 0 ? null : new DateTime(year, month, day, hour, minute, (int)second, (int)(1000 * (second - (int)second)));
        }
    }

    private List<FieldInfo> GetFields(FeatureDefn layerDef)
    {
        int fieldCount = layerDef.GetFieldCount();
        List<FieldInfo> fields = new List<FieldInfo>();
        for (int j = 0; j < fieldCount; j++)
        {
            var fieldDef = layerDef.GetFieldDefn(j);
            string name = fieldDef.GetNameUTF8();
            FieldInfoType? type = fieldDef.GetFieldType() switch
            {
                FieldType.OFTInteger => FieldInfoType.Integer,
                FieldType.OFTReal => FieldInfoType.Float,
                FieldType.OFTString => FieldInfoType.Text,
                FieldType.OFTWideString => FieldInfoType.Text,
                FieldType.OFTDate => FieldInfoType.Date,
                FieldType.OFTTime => FieldInfoType.DateTime,
                FieldType.OFTInteger64 => FieldInfoType.Integer,
                FieldType.OFTDateTime => FieldInfoType.DateTime,
                _ => null
            };
            if (type == null)
            {
                continue;
            }

            string alias = fieldDef.GetFieldAliasAsStringUTF8();
            fields.Add(new FieldInfo()
            {
                Name = name,
                Type = type.Value,
                DisplayName = string.IsNullOrWhiteSpace(alias) ? name : alias,
            });
        }
        return fields;
    }

    private AGeometry GetGeometry(OFeature feature, ASR sr)
    {
        var geom = feature.GetGeometryRef();

        AGeometry newGeom = geom.GetGeometryType() switch
        {
            wkbGeometryType.wkbPoint
            or wkbGeometryType.wkbPointM
            or wkbGeometryType.wkbPointZM => ConvertPoint(geom, sr),

            wkbGeometryType.wkbLineString
            or wkbGeometryType.wkbLineStringM
            or wkbGeometryType.wkbLineStringZM => ConvertPolyline(geom, sr),

            wkbGeometryType.wkbMultiLineString
           or wkbGeometryType.wkbMultiLineStringM
           or wkbGeometryType.wkbMultiLineStringZM => ConvertMultiPolyline(geom, sr),

            wkbGeometryType.wkbPolygon
            or wkbGeometryType.wkbPolygonZM
            or wkbGeometryType.wkbPolygonM => ConvertPolygon(geom, sr),

            wkbGeometryType.wkbMultiPolygonM
            or wkbGeometryType.wkbMultiPolygon
            or wkbGeometryType.wkbMultiPolygonZM
            or wkbGeometryType.wkbMultiPolygon25D => ConvertMultiPolygon(geom, sr),

            wkbGeometryType.wkbMultiSurface
            or wkbGeometryType.wkbMultiSurfaceZ
            or wkbGeometryType.wkbMultiSurfaceZM => ConvertMultiSurface(geom, sr),

            wkbGeometryType.wkbMultiCurve
            or wkbGeometryType.wkbMultiCurveM
            or wkbGeometryType.wkbMultiCurveZM => ConvertMultiCurve(geom, sr),

            // D09：多点图层原来在这里显式返回 null，导致多点要素进 Importer 后被整批丢弃，
            // 最后建出一个 0 要素的图层（导入“成功”但什么都没有）
            wkbGeometryType.wkbMultiPoint
            or wkbGeometryType.wkbMultiPointM
            or wkbGeometryType.wkbMultiPointZM => ConvertMultiPoint(geom, sr),
            _ => null
        };

        return newGeom;

    }

    /// <summary>
    /// 转换多点几何（D09）。
    /// </summary>
    private Multipoint ConvertMultiPoint(OGeometry geom, ASR sr)
    {
        Assert(geom.GetGeometryType() is wkbGeometryType.wkbMultiPoint
            or wkbGeometryType.wkbMultiPointM
            or wkbGeometryType.wkbMultiPointZM, "不是MultiPoint");
        return new Multipoint(GetPoints2(geom, sr));
    }

    private MapPoint GetPoint(OGeometry geom, int i, ASR sr)
    {
        double x = geom.GetX(i);
        double y = geom.GetY(i);
        return new MapPoint(x, y, sr);
    }

    /// <summary>
    /// 获取一系列的点的集合
    /// </summary>
    /// <param name="geom"></param>
    /// <returns></returns>
    private IList<MapPoint> GetPoints2(OGeometry geom, ASR sr)
    {
        List<MapPoint> results = new List<MapPoint>();
        for (int i = 0; i < geom.GetPointCount(); i++)
        {
            MapPoint point = GetPoint(geom, i, sr);
            results.Add(point);
        }
        return results;
    }

    /// <summary>
    /// 获取点集合的集合
    /// </summary>
    /// <param name="geom"></param>
    /// <returns></returns>
    private IList<IList<MapPoint>> GetPoints3(OGeometry geom, ASR sr)
    {
        List<IList<MapPoint>> results = new List<IList<MapPoint>>();
        for (int i = 0; i < geom.GetGeometryCount(); i++)
        {
            results.Add(GetPoints2(geom.GetGeometryRef(i), sr));
        }
        return results;
    }
    private SimpleLayer GetTableDescription(Layer layer)
    {
        string name = layer.GetNameUTF8();

        var srid = GetEpsgId(layer.GetSpatialRef());
        ASR sr = srid == 0 ? null : ASR.Create(srid);

        List<FieldInfo> fields = GetFields(layer.GetLayerDefn());

        var type = layer.GetGeomType();
        var geometryType = type switch
        {
            wkbGeometryType.wkbPoint
            or wkbGeometryType.wkbPointM
            or wkbGeometryType.wkbPointZM => GeometryType.Point,

            wkbGeometryType.wkbLineString
            or wkbGeometryType.wkbMultiLineString
            or wkbGeometryType.wkbLineStringM
            or wkbGeometryType.wkbMultiLineStringM
            or wkbGeometryType.wkbLineStringZM
            or wkbGeometryType.wkbMultiLineStringZM => GeometryType.Polyline,

            wkbGeometryType.wkbPolygon
            or wkbGeometryType.wkbMultiPolygon
            or wkbGeometryType.wkbPolygonM
            or wkbGeometryType.wkbMultiPolygonM
            or wkbGeometryType.wkbPolygonZM
            or wkbGeometryType.wkbMultiPolygonZM
            or wkbGeometryType.wkbMultiPolygon25D => GeometryType.Polygon,

            wkbGeometryType.wkbMultiPoint
            or wkbGeometryType.wkbMultiPointM
            or wkbGeometryType.wkbMultiPointZM => GeometryType.Multipoint,

            wkbGeometryType.wkbNone => GeometryType.Unknown,

            _ => throw new ArgumentOutOfRangeException($"图层的几何类型{type}不在可处理范围内"),
        };
        return new SimpleLayer(name, geometryType, fields, sr);
    }

    public ValueTask<IEnumerable<SimpleLayer>> GetLayersAsync(string path)
    {
        // ApplicationInfo.ProgramDirectoryPath 带尾随分隔符（旧 FzLib.Program.App 不带），这里统一去掉，保证文案与旧版一致
        string appDirectory = Path.TrimEndingDirectorySeparator(FzLib.Application.ApplicationInfo.ProgramDirectoryPath);
        if (!appDirectory.All(char.IsAscii))
        {
            throw new InvalidOperationException($"当使用GDAL相关功能时，程序所在目录应当仅包含ASCII字符。当前目录{appDirectory}不满足条件。");
        }
        return new ValueTask<IEnumerable<SimpleLayer>>(Task.Run(() => Convert(path).Cast<SimpleLayer>()));
    }
}
#endif