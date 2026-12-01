using Esri.ArcGISRuntime.Geometry;
using MapBoard.Model;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;

namespace MapBoard.IO.Formats
{
    /// <summary>
    /// 只写“空骨架”的 shapefile 写入器。
    /// <para>
    /// EGIS 内化后由本类替代 <c>EGIS.ShapeFileLib.ShapeFileWriter</c>：只产出只含文件头与字段表的
    /// .shp/.shx/.dbf（不含任何要素记录），并写 .prj/.cpg。要素由 Esri 的
    /// <c>ShapefileFeatureTable.AddFeaturesAsync</c> 写入，本类既不读回也不校验要素。
    /// </para>
    /// <para>
    /// 字段名按 ASCII 编码写入（非 ASCII 字符落为 <c>?</c>），随后补 0 至 11 字节；.dbf 头里的
    /// 日期字节固定为 <c>0x95/0x01/0x01</c>（沿用旧实现按 <c>DateTime.MinValue</c> 算出的值），
    /// 不写当天日期——这样产物可复现，golden 测试才有意义。
    /// </para>
    /// </summary>
    internal static class ShapefileSkeletonWriter
    {
        /// <summary>shapefile 主文件与索引文件的头部长度</summary>
        private const int FileHeaderLength = 100;

        /// <summary>.dbf 头去掉字段描述符后的固定长度（含 0x0D 头结束符）</summary>
        private const int DbfHeaderBaseLength = 33;

        private const int DbfFieldDescriptorLength = 32;

        /// <summary>DBF 规定字段名最长 10 个字符</summary>
        private const int MaxFieldNameLength = 10;

        /// <summary>DBF 头长度与记录长度都是 16 位有符号整数</summary>
        private const short MaxDbfShortValue = short.MaxValue;

        /// <summary>shapefile 格式规定的文件码（“9994”的十进制值）</summary>
        private const int FileCode = 9994;

        /// <summary>shapefile 格式版本号</summary>
        private const int ShapefileVersion = 1000;

        /// <summary>
        /// 写出空骨架的五个文件（.shp/.shx/.dbf/.prj/.cpg）。
        /// </summary>
        /// <param name="geometryType">几何类型，只支持点、折线、多边形、多点</param>
        /// <param name="directory">目标目录，必须已存在</param>
        /// <param name="name">文件名（不含扩展名）</param>
        /// <param name="fields">属性字段表，可为空集合</param>
        /// <param name="prjWkt">.prj 文件内容（WKT），由调用方提供</param>
        /// <exception cref="ArgumentException">字段名非法</exception>
        /// <exception cref="InvalidOperationException">字段表超出 DBF 长度上限</exception>
        /// <exception cref="NotSupportedException">几何类型或字段类型不受支持</exception>
        public static void Write(GeometryType geometryType, string directory, string name,
            IEnumerable<FieldInfo> fields, string prjWkt)
        {
            ArgumentException.ThrowIfNullOrEmpty(directory);
            ArgumentException.ThrowIfNullOrEmpty(name);
            ArgumentNullException.ThrowIfNull(fields);
            ArgumentNullException.ThrowIfNull(prjWkt);

            int shapeType = GetShapeType(geometryType);
            DbfFieldDescriptor[] descriptors = fields.Select(ToDbfField).ToArray();
            // 先把 .dbf 头长度/记录长度算完并校验：校验失败时一个文件都不写，
            // 不能留下“新 .shp 骨架 + 旧 .dbf”这种对不上的混合文件集
            (int headerLength, int recordLength) = GetDbfLengths(descriptors);

            string path = Path.Combine(directory, name);
            WriteShapeFile(path + ".shp", shapeType);
            WriteShapeFile(path + ".shx", shapeType);
            WriteDbfFile(path + ".dbf", descriptors, headerLength, recordLength);

            // .prj/.cpg 与旧实现相同：UTF-8 无 BOM
            var utf8WithoutBom = new UTF8Encoding(false);
            File.WriteAllText(path + ".prj", prjWkt, utf8WithoutBom);
            File.WriteAllText(path + ".cpg", "UTF-8", utf8WithoutBom);
        }

        /// <summary>
        /// 几何类型映射为 shapefile 的类型码：1 点、3 折线、5 多边形、8 多点。
        /// </summary>
        private static int GetShapeType(GeometryType geometryType)
        {
            return geometryType switch
            {
                GeometryType.Point => 1,
                GeometryType.Polyline => 3,
                GeometryType.Polygon => 5,
                GeometryType.Multipoint => 8,
                _ => throw new NotSupportedException($"Shapefile 不支持几何类型 “{geometryType}”。"),
            };
        }

        /// <summary>
        /// 写 .shp 或 .shx 的空骨架：只有一个 100 字节的文件头，没有记录。
        /// 包围盒与 Z/M 范围在空文件中没有意义，全部留 0。
        /// </summary>
        private static void WriteShapeFile(string path, int shapeType)
        {
            var header = new byte[FileHeaderLength];
            // 文件码（大端）：0x00 0x00 0x27 0x0A
            WriteInt32BigEndian(header, 0, FileCode);
            // 文件长度以 16 位字为单位（大端）：空骨架只有头部，100 / 2 = 50
            WriteInt32BigEndian(header, 24, FileHeaderLength / 2);
            // 版本（小端）：1000
            WriteInt32LittleEndian(header, 28, ShapefileVersion);
            // 几何类型（小端）
            WriteInt32LittleEndian(header, 32, shapeType);
            File.WriteAllBytes(path, header);
        }

        /// <summary>
        /// 计算 .dbf 的头长度与记录长度，并校验它们不超 16 位有符号整形上限。
        /// 校验在这里做（而不是写文件时），是为了任何一条校验失败都不落盘半个文件集。
        /// </summary>
        private static (int HeaderLength, int RecordLength) GetDbfLengths(DbfFieldDescriptor[] fields)
        {
            int headerLength = DbfHeaderBaseLength + (fields.Length * DbfFieldDescriptorLength);
            // 记录首字节是删除标记，所以记录长度 = 1 + 各字段长度之和
            int recordLength = 1 + fields.Sum(p => p.Length);

            if (headerLength > MaxDbfShortValue)
            {
                throw new InvalidOperationException(
                    $"DBF 头长度 {headerLength}（字段数 {fields.Length}）超过允许的最大值 {MaxDbfShortValue}，无法创建 Shapefile。");
            }
            if (recordLength > MaxDbfShortValue)
            {
                throw new InvalidOperationException(
                    $"DBF 记录长度 {recordLength}（字段总宽度 {recordLength - 1}）超过允许的最大值 {MaxDbfShortValue}，无法创建 Shapefile。");
            }
            return (headerLength, recordLength);
        }

        /// <summary>
        /// 写 .dbf 的空表：文件头 + 字段描述符 + 头结束符 0x0D + 文件结束符 0x1A。
        /// </summary>
        private static void WriteDbfFile(string path, DbfFieldDescriptor[] fields, int headerLength, int recordLength)
        {
            using var stream = new FileStream(path, FileMode.Create, FileAccess.Write);
            using var writer = new BinaryWriter(stream, Encoding.ASCII);
            writer.Write((byte)0x03); // dBASE III
            // 最后更新日期：沿用旧实现的 DateTime.MinValue 编码（1 年 1 月 1 日偏移 1900），不写当天日期
            writer.Write((byte)0x95);
            writer.Write((byte)0x01);
            writer.Write((byte)0x01);
            writer.Write(0); // 记录数：空表为 0
            writer.Write((short)headerLength);
            writer.Write((short)recordLength);
            writer.Write(0); // 2 字节保留 + 未完成事务标志 + 加密标志
            writer.Write(0); // 自由记录线程
            writer.Write(0); // 多用户（8 字节中的前 4 字节）
            writer.Write(0); // 多用户（8 字节中的后 4 字节）
            writer.Write((byte)0); // MDX 标志
            writer.Write((byte)0); // 语言驱动：留空，编码由 .cpg 声明
            writer.Write((short)0); // 2 字节保留

            foreach (var field in fields)
            {
                WriteFieldDescriptor(writer, field);
            }

            writer.Write((byte)0x0D); // 头结束符
            writer.Write((byte)0x1A); // 文件结束符
        }

        /// <summary>
        /// 写一个 32 字节的 DBF 字段描述符。
        /// </summary>
        private static void WriteFieldDescriptor(BinaryWriter writer, DbfFieldDescriptor field)
        {
            byte[] nameBytes = Encoding.ASCII.GetBytes(field.Name);
            writer.Write(nameBytes);
            // 名字区固定 11 字节，其余补 0
            for (int i = nameBytes.Length; i < 11; i++)
            {
                writer.Write((byte)0);
            }
            writer.Write((byte)field.Type);
            writer.Write(0); // 字段数据地址，写读时按顺序计算，这里写 0
            writer.Write(field.Length);
            writer.Write(field.DecimalCount);
            writer.Write((short)0); // 2 字节保留
            writer.Write((byte)0x01); // work area id，沿用旧实现写的 1
            writer.Write((short)0); // 2 字节保留
            writer.Write((byte)0); // 1 字节保留
            writer.Write(0L); // 8 字节保留
        }

        /// <summary>
        /// 把一个属性字段转换为 DBF 字段描述符。
        /// 类型映射与字段默认长度沿用旧实现（整数 N/9、小数 N/13.6、日期 D/9、文本 C/254、时间戳 C/20）。
        /// </summary>
        private static DbfFieldDescriptor ToDbfField(FieldInfo field)
        {
            if (string.IsNullOrEmpty(field.Name))
            {
                throw new ArgumentException("Shapefile 的字段名不能为空。");
            }
            if (field.Name.Length > MaxFieldNameLength)
            {
                throw new ArgumentException(
                    $"字段名 “{field.Name}” 超过 Shapefile 允许的 {MaxFieldNameLength} 个字符。");
            }

            (char type, byte length, byte decimalCount) = field.Type switch
            {
                FieldInfoType.Integer => ('N', (byte)9, (byte)0),
                FieldInfoType.Float => ('N', (byte)13, (byte)6),
                FieldInfoType.Date => ('D', (byte)9, (byte)0),
                FieldInfoType.Text => ('C', (byte)254, (byte)0),
                FieldInfoType.DateTime => ('C', (byte)20, (byte)0),
                _ => throw new NotSupportedException($"Shapefile 不支持字段类型 “{field.Type}”。"),
            };
            return new DbfFieldDescriptor(field.Name, type, length, decimalCount);
        }

        private static void WriteInt32BigEndian(byte[] buffer, int offset, int value)
        {
            buffer[offset] = (byte)(value >> 24);
            buffer[offset + 1] = (byte)(value >> 16);
            buffer[offset + 2] = (byte)(value >> 8);
            buffer[offset + 3] = (byte)value;
        }

        private static void WriteInt32LittleEndian(byte[] buffer, int offset, int value)
        {
            buffer[offset] = (byte)value;
            buffer[offset + 1] = (byte)(value >> 8);
            buffer[offset + 2] = (byte)(value >> 16);
            buffer[offset + 3] = (byte)(value >> 24);
        }

        /// <summary>写进 .dbf 头的字段描述符所需的最小信息。</summary>
        private readonly record struct DbfFieldDescriptor(string Name, char Type, byte Length, byte DecimalCount);
    }
}
