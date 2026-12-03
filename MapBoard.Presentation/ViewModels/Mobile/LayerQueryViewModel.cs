using CommunityToolkit.Mvvm.Input;
using MapBoard.Model;
using MapBoard.Query;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Collections.Specialized;
using System.Linq;
using System.Threading;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 图层查询的条件行：逻辑运算符、字段、操作符与值。
    /// </summary>
    /// <remarks>
    /// 只负责“拼出查询条件”，执行查询与在地图上显示结果仍归视图（那是地图控件的操作）。
    /// 原实现用 MAUI 的 <c>Dispatcher.GetForCurrentThread().Dispatch</c> 延迟重置 Picker 的选择，
    /// 这里改成捕获构造时的 <see cref="SynchronizationContext"/>：共享层不引 MAUI；
    /// 在 UI 线程构造时捕获到的就是 UI 上下文，<see cref="SynchronizationContext.Post"/> 与原来的
    /// <c>Dispatch</c> 等价。捕获不到（单测、后台线程）时同步执行——没有消息循环，Post 也没人执行。
    /// </remarks>
    public sealed class LayerQueryViewModel : MobileViewModelBase
    {
        private readonly SynchronizationContext synchronizationContext;

        private string sql;

        private bool useSql;

        public LayerQueryViewModel(ILayerInfo layer)
        {
            ArgumentNullException.ThrowIfNull(layer);

            // 必须在构造时取：等到集合变更事件里再取，可能已经不在 UI 线程上了。
            synchronizationContext = SynchronizationContext.Current;

            Fields = new ObservableCollection<FieldInfo>(layer.Fields);
            SqlLogicalOperators = new ObservableCollection<SqlLogicalOperator>(Enum.GetValues<SqlLogicalOperator>());
            Items = new ObservableCollection<SqlWhereClauseItem>();
            Items.CollectionChanged += Items_CollectionChanged;
            Items.Add(new SqlWhereClauseItem
            {
                IsFirstItem = true,
            });

            AddConditionCommand = new RelayCommand(AddCondition);
            RemoveItemCommand = new RelayCommand<SqlWhereClauseItem>(RemoveItem);
        }

        /// <summary>
        /// 添加一行条件。
        /// </summary>
        public IRelayCommand AddConditionCommand { get; }

        /// <summary>
        /// 可选的字段。
        /// </summary>
        public IReadOnlyList<FieldInfo> Fields { get; }

        /// <summary>
        /// 条件行。
        /// </summary>
        public ObservableCollection<SqlWhereClauseItem> Items { get; }

        /// <summary>
        /// 删除一行条件。
        /// </summary>
        public IRelayCommand<SqlWhereClauseItem> RemoveItemCommand { get; }

        /// <summary>
        /// 自定义 SQL 文本（仅在 <see cref="UseSql"/> 为 true 时使用）。
        /// </summary>
        public string Sql
        {
            get => sql;
            set => SetProperty(ref sql, value);
        }

        /// <summary>
        /// 逻辑运算符候选。
        /// </summary>
        public IReadOnlyList<SqlLogicalOperator> SqlLogicalOperators { get; }

        /// <summary>
        /// 是否使用自定义 SQL。
        /// </summary>
        public bool UseSql
        {
            get => useSql;
            set => SetProperty(ref useSql, value);
        }

        /// <summary>
        /// 得到最终要执行的 WHERE 子句。图层没有字段时返回 null 并写入错误文案。
        /// </summary>
        /// <remarks>
        /// 无字段的图层（例如查询结果为空壳）不可能拼出 `字段 运算符 值`，
        /// 原实现会在拼条件时空引用崩溃，这里改成可读的失败。
        /// </remarks>
        public string BuildSql()
        {
            if (UseSql)
            {
                if (string.IsNullOrWhiteSpace(Sql))
                {
                    SetError("请输入查询SQL");
                    return null;
                }
                return Sql;
            }
            if (Fields == null || Fields.Count == 0)
            {
                SetError("当前图层没有可查询的字段");
                return null;
            }
            return QuerySqlBuilder.Build(Items);
        }

        /// <summary>
        /// 查询失败时把原因写进正文红字（视图绑 <see cref="MobileViewModelBase.ErrorMessage"/>）。
        /// </summary>
        public void ReportQueryError(string message)
        {
            SetError(message);
        }

        /// <summary>
        /// 每次开始查询前清掉上一次的错误。
        /// </summary>
        public void ClearQueryError()
        {
            ClearError();
        }

        /// <inheritdoc />
        public override bool Validate() => true;

        private void AddCondition()
        {
            Items.Add(new SqlWhereClauseItem
            {
                LogicalOperator = SqlLogicalOperator.And,
                Field = Fields.FirstOrDefault(),
            });
        }

        private void Items_CollectionChanged(object sender, NotifyCollectionChangedEventArgs e)
        {
            // 疑似 MAUI 的 BUG：Picker 在弹出选择器后会把 SelectedItem 置回 null。
            // 原实现用 Dispatcher.Post 把选择推迟到下一轮消息，这里保持同样的时机。
            if (e.Action != NotifyCollectionChangedAction.Add)
            {
                return;
            }

            void ResetPickers()
            {
                foreach (SqlWhereClauseItem item in e.NewItems)
                {
                    item.Field = Fields.FirstOrDefault();
                    item.LogicalOperator = SqlLogicalOperator.Or;
                    item.LogicalOperator = SqlLogicalOperator.And;
                }
            }

            if (synchronizationContext == null)
            {
                ResetPickers();
            }
            else
            {
                synchronizationContext.Post(_ => ResetPickers(), null);
            }
        }

        private void RemoveItem(SqlWhereClauseItem item)
        {
            if (item != null)
            {
                Items.Remove(item);
            }
        }
    }
}
