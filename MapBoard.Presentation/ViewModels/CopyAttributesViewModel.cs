using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;

namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// 字段赋值对话框的 ViewModel（类名沿用“复制属性”的历史叫法）。
    /// </summary>
    /// <remarks>
    /// 与迁移前相比有两处修正：校验通过后清空红字（原来会一直留着），
    /// 以及“确定”按钮的可用状态改由 <see cref="CanConfirm"/> 表达，不再直接改控件。
    /// </remarks>
    public class CopyAttributesViewModel : ViewModelBase
    {
        private readonly ILoggerAdapter logger;
        private FieldInfo sourceField;
        private FieldInfo targetField;
        private int tabIndex;
        private string text;
        private FieldAssignmentType type;
        private bool valid;

        public CopyAttributesViewModel(ILayerInfo layer, ILoggerAdapter logger)
        {
            this.logger = logger;
            Layer = layer;
            Fields = layer.Fields;
            UpdateMessage();
        }

        /// <summary>
        /// 所有字段。
        /// </summary>
        public FieldInfo[] Fields { get; }

        /// <summary>
        /// 图层。
        /// </summary>
        public ILayerInfo Layer { get; }

        /// <summary>
        /// 日期格式。
        /// </summary>
        public string DateFormat { get; set; } = Parameters.DateFormat;

        /// <summary>
        /// 常量文本。
        /// </summary>
        public string Text
        {
            get => text;
            set => SetProperty(ref text, value);
        }

        /// <summary>
        /// 字段赋值的类型。
        /// </summary>
        public FieldAssignmentType Type
        {
            get => type;
            set => SetProperty(ref type, value);
        }

        /// <summary>
        /// 当前选中的选项卡（0：字段到字段）。
        /// </summary>
        public int TabIndex
        {
            get => tabIndex;
            set
            {
                if (SetProperty(ref tabIndex, value))
                {
                    UpdateMessage();
                }
            }
        }

        /// <summary>
        /// 源字段。
        /// </summary>
        public FieldInfo SourceField
        {
            get => sourceField;
            set
            {
                if (SetProperty(ref sourceField, value))
                {
                    UpdateMessage();
                }
            }
        }

        /// <summary>
        /// 目标字段。
        /// </summary>
        public FieldInfo TargetField
        {
            get => targetField;
            set
            {
                if (SetProperty(ref targetField, value))
                {
                    UpdateMessage();
                }
            }
        }

        /// <summary>
        /// 是否可以确定（界面上直接绑到主按钮的可用状态）。
        /// </summary>
        public bool CanConfirm => valid;

        /// <summary>
        /// 按当前选项卡与字段组合重算提示信息。
        /// </summary>
        public void UpdateMessage()
        {
            try
            {
                if (TabIndex == 0)
                {
                    if (SourceField == null || TargetField == null)
                    {
                        throw new Exception("");
                    }
                    if (SourceField == TargetField)
                    {
                        throw new Exception("");
                    }
                    if (SourceField.Type != TargetField.Type)
                    {
                        if (SourceField.Type is FieldInfoType.Date or FieldInfoType.DateTime)
                        {
                            if (TargetField.Type == FieldInfoType.Integer || TargetField.Type == FieldInfoType.Float)
                            {
                                throw new Exception("数值与日期之间不可互转");
                            }
                        }
                        if (TargetField.Type is FieldInfoType.Date or FieldInfoType.DateTime)
                        {
                            if (SourceField.Type == FieldInfoType.Integer || SourceField.Type == FieldInfoType.Float)
                            {
                                throw new Exception("数值与日期之间不可互转");
                            }
                        }
                    }
                }
                else
                {
                    if (TargetField == null)
                    {
                        throw new Exception("");
                    }
                }
                // 校验通过：清掉红字（迁移前这里只把按钮点回来，红字会一直留着）
                valid = true;
                ClearError();
            }
            catch (Exception ex)
            {
                valid = false;
                // 只给“有话说”的失败留日志：字段没选/选成同一个属于正常操作过程中的中间态，
                // 每次都记一条 Error 会把日志刷成噪声（原来的 code-behind 构造函数根本不跑校验）
                if (!string.IsNullOrEmpty(ex.Message))
                {
                    logger?.Error("字段赋值校验未通过", ex);
                }
                SetError(ex.Message);
            }
            finally
            {
                OnPropertyChanged(nameof(CanConfirm));
            }
        }

        public override bool Validate()
        {
            UpdateMessage();
            if (!valid && string.IsNullOrEmpty(ErrorMessage))
            {
                // “字段没选/选成同一个”这些分支原来抛的是空消息，红字区是一片空白
                SetError("请检查所选的字段");
            }
            return valid;
        }
    }
}

