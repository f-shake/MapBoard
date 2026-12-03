using Esri.ArcGISRuntime.Geometry;
using MapBoard.Logging;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Xml;
using System.Xml.Linq;

namespace MapBoard.IO.Formats.Gps
{
    public static class GpxSerializer
    {
        public const string GpxTimeFormat = "yyyy-MM-ddTHH:mm:ss.fffZ";

        #region 文件读写

        /// 从文件加载GPX
        /// </summary>
        /// <param name="path"></param>
        /// <returns></returns>
        public static async Task<GpxDocument> FromFileAsync(string path)
        {
            GpxDocument gpx = null;
            await Task.Run(() =>
            {
                var xmlString = File.ReadAllText(path);
                gpx = LoadFromString(xmlString, path);
            });
            return gpx;
        }

        /// <summary>
        /// 保存到原始位置
        /// </summary>
        /// <param name="path"></param>
        public static void Save(this GpxDocument gpx, string path)
        {
            File.WriteAllText(path, gpx.ToXmlString());
        }
        #endregion

        #region Metadata

        /// <summary>
        /// 只读取 GPX 的文档级元数据（不解析轨迹点），供轨迹列表展示名称/时间等。
        /// </summary>
        /// <remarks>
        /// 原来用 <c>ReadStartElement("gpx")</c> 直接进内容，再用 <c>ReadAsync</c> 判断元素：
        /// 这个组合会**跳过 gpx 起始标签后的第一个节点**，所以紧凑写法
        /// <c>&lt;gpx&gt;&lt;metadata&gt;</c> 会漏掉 metadata；同一状态机还会跳过 metadata 内部相邻的
        /// 子元素、读不到 <c>creator</c> 属性、遇到自闭合 <c>&lt;metadata/&gt;</c> 会把后续 trk 的内容
        /// 当作文档级元数据（D86 及其同源缺陷）。
        /// 现在改为：定位到 gpx 元素 → 取属性和元素名都按 <see cref="System.Xml.XmlReader.LocalName"/>
        /// 判断（兼容默认命名空间）→ 命中 metadata 后只把这一棵子树读成 <see cref="XElement"/>
        /// 再按元素名取值。metadata 子树很小，用 DOM 不会像整文件 DOM 那样把轨迹点读进内存。
        /// </remarks>
        public static async Task<GpxDocument> LoadMetadatasFromFileAsync(string file)
        {
            if (string.IsNullOrEmpty(file) || !File.Exists(file))
            {
                throw new ArgumentException("Invalid file path or file not found.");
            }

            GpxDocument gpx = new GpxDocument();

            using (XmlReader reader = XmlReader.Create(file, new XmlReaderSettings()
            {
                Async = true,
            }))
            {
                // 不能越过根元素：位置停在 <gpx> 上，属性才读得到
                await reader.MoveToContentAsync();
                if (reader.NodeType != XmlNodeType.Element || reader.LocalName != "gpx")
                {
                    throw new XmlException("没有找到gpx元素");
                }
                gpx.Creator = reader.GetAttribute("creator");

                while (await reader.ReadAsync())
                {
                    if (reader.NodeType == XmlNodeType.Element && reader.LocalName == "metadata")
                    {
                        using XmlReader subtree = reader.ReadSubtree();
                        ReadMetadataElement(XElement.Load(subtree), gpx);
                        break;
                    }
                }
            }

            return gpx;
        }

        /// <summary>
        /// 从 metadata 子树取文档级元数据。字段映射复用 <see cref="xml2GpxProperty"/>，避免两套解析漂移。
        /// </summary>
        private static void ReadMetadataElement(XElement metadata, GpxDocument gpx)
        {
            foreach (XElement element in metadata.Elements())
            {
                string name = element.Name.LocalName;
                if (name == "extensions")
                {
                    ReadMetadataExtensions(element, gpx);
                    continue;
                }
                if (name == "bounds")
                {
                    // 只写不读的字段（与 LoadFromString 的 HiddenElements 口径一致）
                    continue;
                }
                // author 在 GPX 1.1 里是复合元素（子元素往往叫 name），element.Value 会拼出其中文本；
                // 原来用 ReadElementContentAsString 遇到子元素直接抛 XmlException。
                // 只有 time 保持“格式不对就抛”的契约（原来这条路径就读 time 且会抛）；
                // 其余字段（含非标准的直属 distance/duration）走 SetGpxValue 的容错映射，
                // 与 LoadFromString 的元数据解析口径一致——不能因为一个非标准字段让整条轨迹无法读取。
                if (name == "time")
                {
                    gpx.Time = ParseTime(element.Value);
                }
                else
                {
                    SetGpxValue(gpx, name, element.Value);
                }
            }
        }

        /// <summary>
        /// 从 metadata/extensions 子树取 distance 与 duration（其它扩展保持原来“忽略”的行为）。
        /// </summary>
        private static void ReadMetadataExtensions(XElement extensions, GpxDocument gpx)
        {
            foreach (XElement element in extensions.Elements())
            {
                string name = element.Name.LocalName;
                if (name == "distance")
                {
                    gpx.Distance = ParseNumber(element.Value);
                }
                else if (name == "duration")
                {
                    gpx.Duration = ParseDuration(element.Value);
                }
            }
        }

        #endregion

        #region XML => Object

        private static readonly Dictionary<string, Action<GpxDocument, string>> xml2GpxProperty = new Dictionary<string, Action<GpxDocument, string>>()
        {
            ["creator"] = (g, v) => g.Creator = v,
            ["name"] = (g, v) => g.Name = v,
            ["author"] = (g, v) => g.Author = v,
            ["desc"] = (g, v) => g.Description = v,
            ["distance"] = (g, v) => { if (double.TryParse(v, NumberStyles.Float, CultureInfo.InvariantCulture, out double result)) g.Distance = result; },
            ["duration"] = (g, v) => { if (TimeSpan.TryParse(v, CultureInfo.InvariantCulture, out TimeSpan result)) g.Duration = result; },
            ["time"] = (g, v) => { if (DateTime.TryParse(v, CultureInfo.InvariantCulture, DateTimeStyles.AdjustToUniversal, out DateTime time)) g.Time = time; },
        };

        private static readonly Dictionary<string, Action<GpxTrack, string>> xml2TrackProperty = new Dictionary<string, Action<GpxTrack, string>>()
        {
            ["name"] = (g, v) => g.Name = v,
            ["desc"] = (g, v) => g.Description = v,
        };

        /// <summary>
        /// 从文件和读取后的内容加载GPX
        /// </summary>
        /// <param name="xmlString"></param>
        /// <param name="path"></param>
        /// <returns></returns>
        /// <exception cref="XmlException"></exception>
        public static GpxDocument LoadFromString(string xmlString, string path)
        {
            GpxDocument gpx = new GpxDocument();
            XmlDocument xmlDoc = new XmlDocument();
            xmlDoc.LoadXml(xmlString);
            XmlElement gpxNode = xmlDoc["gpx"] ?? throw new XmlException("没有找到gpx元素");
            gpx.FilePath = path;
            foreach (XmlAttribute attribute in gpxNode.Attributes)
            {
                SetGpxValue(gpx, attribute.Name, attribute.Value);
            }
            //老版本的GPX类错误地将metadata中的元数据放在了gpx节点下
            foreach (XmlElement element in gpxNode.ChildNodes)
            {
                SetGpxValue(gpx, element.Name, element.InnerText);
            }
            //读取元数据
            if (gpxNode["metadata"] != null)
            {
                var metadataNode = gpxNode["metadata"];
                foreach (XmlElement element in metadataNode.ChildNodes)
                {
                    SetGpxValue(gpx, element.Name, element.InnerText);
                }
                //扩展元数据
                if (metadataNode["extensions"] != null)
                {
                    var extensionNode = metadataNode["extensions"];
                    foreach (XmlElement extensionElement in extensionNode.ChildNodes)
                    {
                        //单独处理Distance
                        if (extensionElement.Name == "distance")
                        {
                            SetGpxValue(gpx, "distance", extensionElement.InnerText);
                        }
                        else if (extensionElement.Name == "duration")
                        {
                            SetGpxValue(gpx, "duration", extensionElement.InnerText);
                        }
                        else
                        {
                            gpx.Extensions.Add(extensionElement.Name, extensionElement.InnerText);
                        }
                    }
                }
            }
            // 每条 trk 都是一条独立轨迹，全部读取（此前只读第一条，导入多轨 GPX 会丢轨迹）
            foreach (XmlElement trackNode in gpxNode.GetElementsByTagName("trk"))
            {
                LoadTrack(gpx.CreateTrack(), trackNode);
            }
            return gpx;
        }

        private static void AppendElement(this XmlElement parent, string name, string value)
        {
            XmlElement child = parent.OwnerDocument.CreateElement(name);
            child.InnerText = value;
            parent.AppendChild(child);
        }

        /// <summary>
        /// 解析 GPX 里的数字。GPX 规范要求小数点用句点，因此先按不变文化解析；
        /// 解析不了再按当前区域试一次，兼容旧版本在其它区域下按本地格式写出的文件（D18）。
        /// </summary>
        private static double ParseNumber(string text)
        {
            if (double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out double value))
            {
                return value;
            }
            if (double.TryParse(text, NumberStyles.Float, CultureInfo.CurrentCulture, out value))
            {
                AppLogging.LogInfo($"GPX 数字“{text}”不是不变文化格式，已按当前区域解析");
                return value;
            }
            throw new FormatException($"无法解析 GPX 中的数字“{text}”");
        }

        /// <summary>
        /// 解析 GPX 里的时间。规范是 ISO 8601，同样先按不变文化；失败再按当前区域试一次。
        /// </summary>
        private static DateTime ParseTime(string text)
        {
            if (DateTime.TryParse(text, CultureInfo.InvariantCulture, DateTimeStyles.AdjustToUniversal, out DateTime value))
            {
                return value;
            }
            if (DateTime.TryParse(text, CultureInfo.CurrentCulture, DateTimeStyles.AdjustToUniversal, out value))
            {
                AppLogging.LogInfo($"GPX 时间“{text}”不是不变文化格式，已按当前区域解析");
                return value;
            }
            throw new FormatException($"无法解析 GPX 中的时间“{text}”");
        }

        /// <summary>
        /// 解析 GPX 扩展里的时长，按不变文化（写出侧也用它）。
        /// </summary>
        private static TimeSpan ParseDuration(string text)
        {
            if (TimeSpan.TryParse(text, CultureInfo.InvariantCulture, out TimeSpan value))
            {
                return value;
            }
            throw new FormatException($"无法解析 GPX 中的时长“{text}”");
        }

        private static void LoadSegment(GpxSegment seg, XmlElement segmentNode)
        {
            foreach (XmlElement pointElement in segmentNode.GetElementsByTagName("trkpt"))
            {
                if (pointElement.Attributes["lon"] == null || pointElement.Attributes["lat"] == null)
                {
                    throw new FormatException("缺少必要属性lon或lat");
                }
                double x = ParseNumber(pointElement.Attributes["lon"].Value);
                double y = ParseNumber(pointElement.Attributes["lat"].Value);
                DateTime? time = null;
                double? z = null;
                Dictionary<string, string> extensions = new Dictionary<string, string>();
                foreach (XmlElement child in pointElement.ChildNodes)
                {
                    switch (child.Name)
                    {
                        case "time" when !string.IsNullOrWhiteSpace(child.InnerText):
                            time = ParseTime(child.InnerText);
                            break;
                        case "ele" when !string.IsNullOrWhiteSpace(child.InnerText):
                            z = ParseNumber(child.InnerText);
                            break;
                        default:
                            extensions.Add(child.Name, child.InnerText);
                            break;
                    }
                }
                GpxPoint point = new GpxPoint(x, y, z, time);
                point.Extensions = extensions;
                seg.Points.Add(point);
            }
        }

        private static void LoadTrack(GpxTrack track, XmlElement trackNode)
        {
            foreach (XmlElement element in trackNode.Attributes)
            {
                SetTrackValue(track, element.Name, element.Value);
            }
            // name/desc 在 GPX 1.1 里是 trk 的子元素而不是属性，之前只读属性导致这两个字段读不回来。
            // 子节点里可能有注释/处理指令，必须只处理元素节点
            foreach (XmlNode node in trackNode.ChildNodes)
            {
                if (node is XmlElement element && element.Name is "name" or "desc")
                {
                    SetTrackValue(track, element.Name, element.InnerText);
                }
            }
            foreach (XmlElement segmentElement in trackNode.GetElementsByTagName("trkseg"))
            {
                LoadSegment(track.CreateSegment(), segmentElement);
            }
        }

        private static void SetGpxValue(GpxDocument gpx, string key, string value)
        {
            if (xml2GpxProperty.TryGetValue(key, out Action<GpxDocument, string> func))
            {
                func(gpx, value);
            }
        }

        private static void SetTrackValue(GpxTrack track, string key, string value)
        {
            if (xml2TrackProperty.TryGetValue(key, out Action<GpxTrack, string> func))
            {
                func(track, value);
            }
        }
        #endregion

        #region Object => XML

        /// <summary>
        /// 获取GPX的XML字符串
        /// </summary>
        /// <returns></returns>
        public static string ToXmlString(this GpxDocument gpx)
        {
            XmlDocument doc = new XmlDocument();
            XmlDeclaration dec = doc.CreateXmlDeclaration("1.0", "utf-8", "no");
            doc.AppendChild(dec);

            XmlElement gpxElement = doc.CreateElement("gpx");
            doc.AppendChild(gpxElement);
            XmlElement metadataElement = doc.CreateElement("metadata");
            gpxElement.AppendChild(metadataElement);

            gpxElement.SetAttribute("version", "1.1");
            gpxElement.SetAttribute("creator", gpx.Creator);
            metadataElement.AppendElement("name", gpx.Name);
            metadataElement.AppendElement("author", gpx.Author);
            if (!string.IsNullOrEmpty(gpx.Description))
            {
                metadataElement.AppendElement("desc", gpx.Description);
            }
            metadataElement.AppendElement("time", gpx.Time.ToString(GpxTimeFormat, CultureInfo.InvariantCulture));

            var boundsElement = doc.CreateElement("bounds");
            var extent = gpx.GetPoints().GetExtent();
            boundsElement.AppendElement("minlat", extent.YMin.ToString(CultureInfo.InvariantCulture));
            boundsElement.AppendElement("minlon", extent.XMin.ToString(CultureInfo.InvariantCulture));
            boundsElement.AppendElement("maxlat", extent.YMax.ToString(CultureInfo.InvariantCulture));
            boundsElement.AppendElement("maxlon", extent.XMax.ToString(CultureInfo.InvariantCulture));
            metadataElement.AppendChild(boundsElement);

            var metadataExtensionsElement = doc.CreateElement("extensions");
            metadataExtensionsElement.AppendElement("distance", Math.Round(gpx.Tracks.Sum(p => p.GetPoints().GetDistance()), 2).ToString(CultureInfo.InvariantCulture));
            var durations = gpx.Tracks.Select(p => p.GetPoints().GetDuration());
            if (durations.All(p => p.HasValue))
            {
                metadataExtensionsElement.AppendElement("duration", durations.Select(p => p.Value)
                    .Aggregate(TimeSpan.Zero, (current, duration) => current.Add(duration)).ToString("c", CultureInfo.InvariantCulture));
            }
            foreach (var item in gpx.Extensions)
            {
                if (gpx.HiddenElements.Contains(item.Key))
                {
                    metadataElement.AppendElement(item.Key, item.Value);
                }
                else
                {
                    metadataExtensionsElement.AppendElement(item.Key, item.Value);
                }
            }
            metadataElement.AppendChild(metadataExtensionsElement);
            foreach (var trk in gpx.Tracks)
            {
                XmlElement node = doc.CreateElement("trk");
                trk.WriteTrackXml(node);
                gpxElement.AppendChild(node);
            }

            using var stringWriter = new StringWriter();
            XmlWriterSettings xmlSettingsWithIndentation = new XmlWriterSettings
            {
                Indent = true,
                IndentChars = "\t",
            };
            using var xmlTextWriter = XmlWriter.Create(stringWriter, xmlSettingsWithIndentation);
            doc.WriteTo(xmlTextWriter);
            xmlTextWriter.Flush();
            return stringWriter.GetStringBuilder().ToString();
        }

        private static void AppendExtensions(IGpxElement gpxObj, XmlElement parentElement)
        {
            if (gpxObj.Extensions != null || gpxObj.Extensions.Count > 0)
            {
                XmlElement extensionElement = null;
                foreach (var extension in gpxObj.Extensions)
                {
                    if (gpxObj.HiddenElements.Contains(extension.Key))
                    {
                        parentElement.AppendElement(extension.Key, extension.Value);
                    }
                    else
                    {
                        if (extensionElement == null)
                        {
                            extensionElement = parentElement.OwnerDocument.CreateElement("extensions");
                            parentElement.AppendChild(extensionElement);
                        }
                        extensionElement.AppendElement(extension.Key, extension.Value);
                    }
                }
            }
        }

        private static void WriteSegmentXml(this GpxSegment seg, XmlElement segElement)
        {
            foreach (var point in seg.Points)
            {
                var pointElement = segElement.OwnerDocument.CreateElement("trkpt");
                segElement.AppendChild(pointElement);
                pointElement.SetAttribute("lon", point.X.ToString(CultureInfo.InvariantCulture));
                pointElement.SetAttribute("lat", point.Y.ToString(CultureInfo.InvariantCulture));
                if (point.Z.HasValue)
                {
                    pointElement.AppendElement("ele", point.Z.Value.ToString(CultureInfo.InvariantCulture));
                }
                if (point.Time.HasValue)
                {
                    pointElement.AppendElement("time", point.Time.Value.ToString(GpxTimeFormat, CultureInfo.InvariantCulture));
                }
                AppendExtensions(point, pointElement);
            }
            AppendExtensions(seg, segElement);
        }

        private static void WriteTrackXml(this GpxTrack track, XmlElement trackElement)
        {
            trackElement.AppendElement("name", track.Name);
            trackElement.AppendElement("desc", track.Description);

            AppendExtensions(track, trackElement);
            foreach (var seg in track.Segments)
            {
                var segElement = trackElement.OwnerDocument.CreateElement("trkseg");
                trackElement.AppendChild(segElement);
                WriteSegmentXml(seg, segElement);
            }

        }
        #endregion
    }
}

