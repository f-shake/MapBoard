using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Model;
using MapBoard.Mapping;
using MapBoard.Util;
using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using MapBoard.Mapping.Model;
using MetadataExtractor;
using System.Diagnostics;
using ImageMagick;
using Rational = MetadataExtractor.Rational;
using MapBoard.IO.Abstractions;

namespace MapBoard.IO.Formats
{
    public class Photo : IMemoryLayerImporter
    {
        /// <summary>
        /// 照片日期字段名
        /// </summary>
        public static readonly string DateField = "Date";

        public static readonly HashSet<string> ImageExtensions = [".jpg", ".jpeg", ".heif", ".heic", ".dng"];

        /// <summary>
        /// 照片位置字段名
        /// </summary>
        public static readonly string ImagePathField = "ImagePath";

        /// <summary>
        /// 照片名字段名 
        /// </summary>
        public static readonly string NameField = "name";

        /// <summary>
        /// 照片时间字段名
        /// </summary>
        public static readonly string TimeField = "Time";

        /// <summary>
        /// 将照片转换为jpg格式，以确保可以显示
        /// </summary>
        /// <param name="imagePath"></param>
        /// <param name="maxLength"></param>
        /// <returns></returns>
        public static async Task<string> GetDisplayableImage(string imagePath, uint maxLength)
        {
            // D45：GetTempFileName 会顺手建一个 0 字节的基文件且没人删，改用随机名只留一个可显示文件。
            // 临时文件的删除责任在调用方（ShowImageDialog 关闭时清理）。
            string tempPath = Path.Combine(Path.GetTempPath(), Path.GetRandomFileName() + ".jpg");
            await Task.Run(() =>
            {
                using MagickImage image = new MagickImage(imagePath);
                image.AdaptiveResize(maxLength, maxLength);
                image.Write(tempPath);
            });
            return tempPath;
        }


        public async ValueTask<IEnumerable<SimpleLayer>> GetLayersAsync(string path)
        {
            var fields = new[]
            {
                new FieldInfo(NameField,"名称",FieldInfoType.Text),
                new FieldInfo(ImagePathField,"路径",FieldInfoType.Text),
                new FieldInfo(TimeField,"拍摄时间",FieldInfoType.DateTime),
            };

            ConcurrentBag<SimpleFeature> features = new ConcurrentBag<SimpleFeature>();
            await Task.Run(() =>
            {
                var files = new DirectoryInfo(path).EnumerateFiles("*", SearchOption.AllDirectories)
                .Where(p => ImageExtensions.Contains(p.Extension, StringComparer.OrdinalIgnoreCase));
                Parallel.ForEach(files, new ParallelOptions() { MaxDegreeOfParallelism = 4, }, file =>
                {
                    try
                    {
                        var info = GetImageExifInfo(file.FullName);
                        if (info != null)
                        {
                            MapPoint point = new MapPoint(info.Value.lng, info.Value.lat, SpatialReferences.Wgs84);
                            Dictionary<string, object> attr = new Dictionary<string, object>();
                            if (info.Value.time.HasValue)
                            {
                                attr.Add(DateField, info.Value.time.Value);
                                attr.Add(TimeField, info.Value.time.Value.ToString(Parameters.TimeFormat));
                            }
                            attr.Add(NameField, file.Name);
                            attr.Add(ImagePathField, file.FullName);
                            var feature = new SimpleFeature(attr, point);
                            features.Add(feature);
                        }
                    }
                    catch (Exception ex)
                    {
                        Debug.WriteLine($"照片{file}解析失败：" + ex.Message);
                    }
                });
            });
            if (features.IsEmpty)
            {
                throw new Exception("指定的目录中不存在包含坐标信息的图片");
            }
            var layer = new SimpleLayer(Path.GetFileName(path), GeometryType.Point, fields, SpatialReferences.Wgs84, features);
            return [layer];
        }

        /// <summary>
        /// 从照片元数据提取经纬度信息
        /// </summary>
        /// <param name="rationals"></param>
        /// <returns></returns>
        /// <exception cref="ArgumentException"></exception>
        private static double GetDegree(Rational[] rationals)
        {
            if (rationals == null || rationals.Length != 3)
            {
                throw new ArgumentException();
            }

            // D12：度、分、秒都要按分子除以分母算；原来度、分只取分子，遇到分母不为 1 的 EXIF 会算错
            double d = ToDouble(rationals[0]);
            double m = ToDouble(rationals[1]);
            double s = ToDouble(rationals[2]);
            return d + m / 60 + s / 3600;
        }

        /// <summary>
        /// 把一个 EXIF 有理数转成 double；分母为 0 时按 0 处理，避免算出 Infinity 污染坐标。
        /// </summary>
        private static double ToDouble(Rational rational)
        {
            return rational.Denominator == 0 ? 0 : 1.0 * rational.Numerator / rational.Denominator;
        }

        /// <summary>
        /// 判断 EXIF 的方向引用是否表示负值（南纬 S / 西经 W）。缺失或无法识别时按正值处理。
        /// </summary>
        private static bool IsNegativeReference(string reference)
        {
            if (string.IsNullOrWhiteSpace(reference))
            {
                return false;
            }
            char c = char.ToUpperInvariant(reference.Trim()[0]);
            return c is 'S' or 'W';
        }

        /// <summary>
        /// 获取照片的经纬度和拍摄时间
        /// </summary>
        /// <param name="path"></param>
        /// <returns></returns>
        private static (double lng, double lat, DateTime? time)? GetImageExifInfo(string path)
        {
            double latDegree = double.NaN;
            double lngDegree = double.NaN;

            DateTime? time = null;
            var directories = ImageMetadataReader.ReadMetadata(path).ToList();
            var gps = directories.FirstOrDefault(p => p.Name == "GPS");
            if (gps != null && !gps.HasError)
            {
                var lat = gps.GetRationalArray(2);
                var lng = gps.GetRationalArray(4);
                if (lat != null && lng != null)
                {
                    latDegree = GetDegree(lat);
                    lngDegree = GetDegree(lng);
                    // D12：EXIF 的度分量恒为正数，南纬/西经靠 tag 1/3 的 S/W 表达。
                    // 原来不读这两个 tag，南半球和西半球的照片会被当成北纬/东经。
                    if (IsNegativeReference(gps.GetString(1)))
                    {
                        latDegree = -latDegree;
                    }
                    if (IsNegativeReference(gps.GetString(3)))
                    {
                        lngDegree = -lngDegree;
                    }

                    var main = directories.FirstOrDefault(p => p.Name == "Exif IFD0");
                    if (main != null && !main.HasError)
                    {
                        time = main.GetDateTime(306);
                    }
                }
            }

            if (!double.IsNaN(latDegree) && !double.IsNaN(lngDegree))
            {
                return (lngDegree, latDegree, time);
            }
            return null;
        }
    }
}