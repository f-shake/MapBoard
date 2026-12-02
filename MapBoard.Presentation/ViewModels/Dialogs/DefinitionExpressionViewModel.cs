using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using System;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 定义表达式（筛选显示图形）。表达式直接写回图层的 <c>DefinitionExpression</c>，
    /// 写回即落盘——没有“保存”这一步。
    /// </summary>
    public class DefinitionExpressionViewModel : ViewModelBase
    {
        private readonly IMapLayerInfo layer;
        private readonly IDialogService dialog;
        private string expression;

        public DefinitionExpressionViewModel(IMapLayerInfo layer, IDialogService dialog)
        {
            this.layer = layer ?? throw new ArgumentNullException(nameof(layer));
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            expression = layer.DefinitionExpression;
        }

        /// <summary>
        /// 表达式。
        /// </summary>
        public string Expression
        {
            get => expression;
            set => SetProperty(ref expression, value);
        }

        /// <summary>
        /// 把表达式写回图层。
        /// </summary>
        public void Apply()
        {
            layer.DefinitionExpression = Expression;
        }

        /// <summary>
        /// 清空图层上的表达式。
        /// </summary>
        /// <remarks>
        /// 与原实现一致：只清白图层的表达式，不动输入框里的文本（用户点“取消”不会回滚已经应用的内容）。
        /// </remarks>
        public void Clear()
        {
            layer.DefinitionExpression = "";
        }

        /// <summary>
        /// 弹出 SQL 构造对话框，把结果填进表达式。
        /// </summary>
        public async Task BuildSqlAsync()
        {
            if (layer.Fields.Length == 0)
            {
                await dialog.ShowErrorAsync("该图层不含任何字段");
                return;
            }
            string sql = await dialog.ShowQuerySqlBuilderAsync(layer);
            if (sql != null)
            {
                Expression = sql;
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }
}
