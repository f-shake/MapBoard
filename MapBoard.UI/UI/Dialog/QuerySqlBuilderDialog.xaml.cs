using MapBoard.Model;
using MapBoard.Query;
using MapBoard.Presentation.ViewModels;
using MapBoard.Wpf.CommonDialog;
using System.Windows;
using System.Windows.Controls;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// SQL 条件构造对话框。条件集合与增删在 <see cref="QuerySqlBuilderViewModel"/>；
    /// 删除按钮要从控件树取 DataContext，这一句留在 code-behind。
    /// </summary>
    public partial class QuerySqlBuilderDialog : CommonDialog
    {
        public QuerySqlBuilderDialog(ILayerInfo layer)
        {
            ViewModel = new QuerySqlBuilderViewModel(layer);
            ViewModel.Initialize();
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public QuerySqlBuilderViewModel ViewModel { get; }

        private void AddCondition_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.AddCondition();
        }

        private void RemoveItemButton_Click(object sender, RoutedEventArgs e)
        {
            if ((sender as Button)?.DataContext is SqlWhereClauseItem item)
            {
                ViewModel.RemoveCondition(item);
            }
        }
    }
}

