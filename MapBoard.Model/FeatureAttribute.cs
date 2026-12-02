using System;
using System.Diagnostics;
using System.Globalization;

namespace MapBoard.Model
{
    /// <summary>
    /// 单个要素属性
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody：原来的 `[AlsoNotifyFor(nameof(Value))]` 改成在 setter 里显式通知，
    /// 通知集合与迁移前一致，但因为不再叠加 Fody 的注入，同一属性只发一次。
    /// 五个 typed 值属性的 setter 带类型校验，不能机械换成 SetProperty，故保留字段赋值 + 显式通知。
    /// </remarks>
    public class FeatureAttribute : FieldInfo
    {
        private object attrValue;

        private DateTime? dateTimeValue;

        private DateOnly? dateValue;

        private double? floatValue;

        private long? intValue;

        private string textValue;

        public FeatureAttribute()
        {
        }

        /// <summary>
        /// 日期类型
        /// </summary>
        public static string DateFormat { get; set; } = "yyyy-MM-dd";

        /// <summary>
        /// 日期时间类型
        /// </summary>
        public static string DateTimeFormat { get; set; } = "yyyy-MM-dd HH:mm:ss";

        /// <summary>
        /// 日期时间型值
        /// </summary>
        public DateTime? DateTimeValue
        {
            get => dateTimeValue;
            set
            {
                if (Type != FieldInfoType.DateTime)
                {
                    throw new NotSupportedException();
                }
                attrValue = value;
                dateTimeValue = value;
                OnPropertyChanged(nameof(DateTimeValue));
                OnPropertyChanged(nameof(Value));
            }
        }

        /// <summary>
        /// 日期型值
        /// </summary>
        public DateOnly? DateValue
        {
            get => dateValue;
            set
            {
                if (Type != FieldInfoType.Date)
                {
                    throw new NotSupportedException();
                }
                attrValue = value;
                dateValue = value;
                OnPropertyChanged(nameof(DateValue));
                OnPropertyChanged(nameof(Value));
            }
        }

        /// <summary>
        /// 浮点型值
        /// </summary>
        public double? FloatValue
        {
            get => floatValue;
            set
            {
                if (Type != FieldInfoType.Float)
                {
                    throw new NotSupportedException();
                }
                attrValue = value;
                floatValue = value;
                OnPropertyChanged(nameof(FloatValue));
                OnPropertyChanged(nameof(Value));
            }
        }

        /// <summary>
        /// 整形值
        /// </summary>
        public long? IntValue
        {
            get => intValue;
            set
            {
                if (Type != FieldInfoType.Integer)
                {
                    throw new NotSupportedException();
                }
                attrValue = value;
                intValue = value;
                OnPropertyChanged(nameof(IntValue));
                OnPropertyChanged(nameof(Value));
            }
        }

        /// <summary>
        /// 文本型值
        /// </summary>
        public string TextValue
        {
            get => textValue;
            set
            {
                if (Type != FieldInfoType.Text)
                {
                    throw new NotSupportedException();
                }
                attrValue = value;
                textValue = value;
                OnPropertyChanged(nameof(TextValue));
                OnPropertyChanged(nameof(Value));
            }
        }

        /// <summary>
        /// 属性值
        /// </summary>
        public object Value
        {
            get => attrValue;
            set
            {
                if (IsCompatibleType(value, out object newValue))
                {
                    attrValue = newValue;
                    // 空值对任何类型都合法，但强转 null 会 NRE——属性表里“新增一行”时就是这种状态（D64）
                    switch (Type)
                    {
                        case FieldInfoType.Integer: intValue = attrValue == null ? null : (long)attrValue; break;
                        case FieldInfoType.Float: floatValue = attrValue == null ? null : (double)attrValue; break;
                        case FieldInfoType.Date: dateValue = attrValue == null ? null : (DateOnly)attrValue; break;
                        case FieldInfoType.DateTime: dateTimeValue = attrValue == null ? null : (DateTime)attrValue; break;
                        case FieldInfoType.Text: textValue = (string)attrValue; break;
                        default: throw new System.ComponentModel.InvalidEnumArgumentException();
                    };
                }
                else
                {
                    Debug.Assert(false);
                }
                OnPropertyChanged(nameof(Value));
            }
        }

        /// <summary>
        /// 根据ArcGIS字段和属性值，创建<see cref="FeatureAttribute"/>
        /// </summary>
        /// <param name="field"></param>
        /// <param name="value"></param>
        /// <returns></returns>
        public static FeatureAttribute FromFieldAndValue(FieldInfo field, object value = null)
        {
            FeatureAttribute attribute = new FeatureAttribute()
            {
                Name = field.Name,
                DisplayName = field.DisplayName,
                Type = field.Type,
            };
            try
            {
                attribute.Value = value;
            }
            catch (ArgumentException ex)
            {
                Debug.WriteLine(ex);
            }
            return attribute;
        }

        /// <summary>
        /// 获取属性值的字符串表达
        /// </summary>
        /// <returns></returns>
        public override string ToString()
        {
            if (Value == null)
            {
                return "";
            }
            if (Type == FieldInfoType.Date)
            {
                return DateValue.Value.ToShortDateString();
            }
            return Value.ToString();
        }
    }
}
