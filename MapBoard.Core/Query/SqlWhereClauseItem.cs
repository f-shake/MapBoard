using MapBoard.Model;
using System;
using System.ComponentModel;
using System.Reflection;
using System.Runtime.CompilerServices;
using FieldInfo = MapBoard.Model.FieldInfo;

namespace MapBoard.Query
{
    public class SqlWhereClauseItem : INotifyPropertyChanged
    {
        private FieldInfo fieldValue;
        private bool isFirstItem;
        private SqlLogicalOperator? logicalOperator = SqlLogicalOperator.And;
        private string value;
        private Enum valueOperator;

        public event PropertyChangedEventHandler PropertyChanged;

        public FieldInfo Field
        {
            get => fieldValue;
            set
            {
                fieldValue = value;
                OnPropertyChanged();
                OnPropertyChanged(nameof(ValueType));
                ValueOperator = GetDefaultOperatorForField();
                Value = GetDefaultValueForField();
            }
        }

        public bool IsFirstItem
        {
            get => isFirstItem;
            set
            {
                if (isFirstItem != value)
                {
                    isFirstItem = value;
                    OnPropertyChanged();
                }
            }
        }

        /// <summary>
        /// 与上一条件之间的逻辑运算符。可空是为了接住 MAUI Picker 的 null 写回。
        /// </summary>
        /// <remarks>
        /// MAUI 的 Picker 在弹出选择器后会把 <c>SelectedItem</c> 置回 null。如果属性声明为非空枚举，
        /// 这次写回会因类型转换失败而记一条绑定失败；如果允许 null 覆盖，用户已选的“或”又会被静默改掉。
        /// 所以这里忽略 null 写回，并主动通知一次，让绑定把当前值重新推回 Picker。
        /// 拼接 SQL 时 null 按“且”处理（见 <see cref="QuerySqlBuilder"/>）。
        /// </remarks>
        public SqlLogicalOperator? LogicalOperator
        {
            get => logicalOperator;
            set
            {
                if (value is null)
                {
                    OnPropertyChanged();
                    return;
                }

                if (logicalOperator == value)
                {
                    return;
                }

                logicalOperator = value;
                OnPropertyChanged();
            }
        }

        public string Value
        {
            get => value;
            set
            {
                if (Equals(this.value, value)) return;

                this.value = value;
                OnPropertyChanged();
            }
        }

        public Enum ValueOperator
        {
            get => valueOperator;
            set
            {
                if (Equals(valueOperator, value)) return;

                ValidateOperatorType(value?.GetType());

                valueOperator = value;
                OnPropertyChanged();
            }
        }

        public SqlWhereClauseItemValueType ValueType => Field?.Type switch
        {
            FieldInfoType.Integer or FieldInfoType.Float => SqlWhereClauseItemValueType.Number,
            FieldInfoType.Date or FieldInfoType.DateTime => SqlWhereClauseItemValueType.Datetime,
            _ => SqlWhereClauseItemValueType.String,
        };

        protected virtual void OnPropertyChanged([CallerMemberName] string propertyName = null)
        {
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));
        }

        private Enum GetDefaultOperatorForField()
        {
            return ValueType switch
            {
                SqlWhereClauseItemValueType.Number => (NumberSqlOperator)0,
                SqlWhereClauseItemValueType.Datetime => (DateTimeSqlOperator)0,
                SqlWhereClauseItemValueType.String => (StringSqlOperator)0,
                _ => throw new NotImplementedException(),
            };
        }

        private string   GetDefaultValueForField()
        {
            return ValueType switch
            {
                SqlWhereClauseItemValueType.Number => "0",
                SqlWhereClauseItemValueType.Datetime => DateTime.Now.ToString(),
                SqlWhereClauseItemValueType.String => "",
                _ => throw new NotImplementedException(),
            };
        }
        private void ValidateOperatorType(Type operatorType)
        {
            if (operatorType == null) return;

            var validTypes = new[]
            {
                typeof(NumberSqlOperator),
                typeof(StringSqlOperator),
                typeof(DateTimeSqlOperator)
            };

            if (Array.IndexOf(validTypes, operatorType) < 0)
            {
                throw new ArgumentException($"无效的操作符类型: {operatorType.Name}");
            }
        }

    }
}
