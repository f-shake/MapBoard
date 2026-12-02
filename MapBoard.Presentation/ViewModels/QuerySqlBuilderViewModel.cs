using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Query;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;

namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// SQL 条件构造对话框的 ViewModel。
    /// </summary>
    public class QuerySqlBuilderViewModel : ViewModelBase
    {
        private readonly IList<FieldInfo> fields;

        public QuerySqlBuilderViewModel(ILayerInfo layer)
        {
            fields = layer.Fields;
        }

        /// <summary>
        /// 可选字段。
        /// </summary>
        public IList<FieldInfo> Fields => fields;

        /// <summary>
        /// 已添加的条件行。
        /// </summary>
        public ObservableCollection<SqlWhereClauseItem> Items { get; } = new ObservableCollection<SqlWhereClauseItem>();

        /// <summary>
        /// 初始化时先放一行条件。
        /// </summary>
        public void Initialize()
        {
            Items.Add(new SqlWhereClauseItem
            {
                IsFirstItem = true,
                Field = Fields.FirstOrDefault()
            });
        }

        /// <summary>
        /// 追加一行条件。
        /// </summary>
        public void AddCondition()
        {
            Items.Add(new SqlWhereClauseItem
            {
                LogicalOperator = SqlLogicalOperator.And,
                Field = Fields.FirstOrDefault()
            });
        }

        /// <summary>
        /// 删除一行条件。首行不可删（界面上那个按钮也是隐藏的）。
        /// </summary>
        public void RemoveCondition(SqlWhereClauseItem item)
        {
            if (item == null || item.IsFirstItem)
            {
                return;
            }
            Items.Remove(item);
        }

        /// <summary>
        /// 生成 SQL 条件。
        /// </summary>
        public string BuildSql()
        {
            return QuerySqlBuilder.Build(Items);
        }

        public override bool Validate()
        {
            return true;
        }
    }
}
