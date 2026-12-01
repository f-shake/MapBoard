using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using System.Windows;
using iNKORE.UI.WPF.Modern;

namespace MapBoard.Wpf
{
    public static class Theme
    {
        public static void SetTheme(int mode, FrameworkElement element = null)
        {
            ElementTheme theme = mode switch
            {
                0 => ElementTheme.Default,
                1 => ElementTheme.Light,
                2 => ElementTheme.Dark,
                _ => ElementTheme.Default
            };

            if (element == null)
            {
                foreach (var win in Application.Current.Windows)
                {
                    ThemeManager.SetRequestedTheme(win as Window, theme);
                }
            }
            else
            {
                ThemeManager.SetRequestedTheme(element, theme);
            }
        }
    }
}
