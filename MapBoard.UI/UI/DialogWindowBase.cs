using iNKORE.UI.WPF.Modern.Controls.Helpers;
using System;
using System.ComponentModel;
using System.Linq;
using System.Windows;
using System.Windows.Input;

namespace MapBoard.UI
{
    /// <summary>
    /// 基于<see cref="Window"/>的对话框基类
    /// </summary>
    public class DialogWindowBase : WindowBase
    {
        public DialogWindowBase(Window owner)
        {
            Owner = owner;
            WindowHelper.SetUseModernWindowStyle(this, true);
            WindowStartupLocation = WindowStartupLocation.CenterOwner;
            ResizeMode = ResizeMode.NoResize;
            WindowStyle = WindowStyle.ToolWindow;
            ShowInTaskbar = false;
            KeyDown += DialogWindowBase_KeyDown;
            if (Owner != null)
            {
                Owner.Closing += Owner_Closing;
            }
        }

        protected override void OnClosed(EventArgs e)
        {
            base.OnClosed(e);
            // 退订：主窗口比对话框活得久，不退订的话每个关掉的对话框都会被主窗口的 Closing 钉住（B7）
            KeyDown -= DialogWindowBase_KeyDown;
            if (Owner != null)
            {
                Owner.Closing -= Owner_Closing;
            }
            (Owner as Window)?.Activate();
        }

        private void DialogWindowBase_KeyDown(object sender, KeyEventArgs e)
        {
            if (e.Key == Key.Escape)
            {
                Close();
            }
        }

        private void Owner_Closing(object sender, CancelEventArgs e)
        {
            Close();
        }
    }
}