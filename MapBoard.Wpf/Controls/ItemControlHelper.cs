using System;
using System.Collections;
using System.Collections.ObjectModel;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;

namespace MapBoard.Wpf.Controls
{
    public class ListViewHelper<T> : ItemControlHelper<ListView, ListViewItem, T>
    {
        public ListViewHelper(ListView view) : base(view)
        {
        }

        protected override IList GetSelectedItems()
        {
            return View.SelectedItems;
        }
    }

    public abstract class ItemControlHelper<TView, TViewItem, TModel> where TView : Selector where TViewItem : System.Windows.Controls.Control
    {
        public TView View { get; private set; }

        public ItemControlHelper(TView view)
        {
            if (!(view is MultiSelector
                || view is ListBox))
            {
                throw new Exception("不支持的View");
            }
            View = view;
        }

        public void EnableDragAndDropItem()
        {
            View.AllowDrop = true;
            View.MouseMove += SingleMouseMove;
            View.Drop += SingleDrop;
        }

        public void EnableDragAndDropItems()
        {
            View.AllowDrop = true;
            View.MouseMove += MultiMouseMove;
            View.Drop += MultiDrop;
        }

        public void DisableDragAndDropItems()
        {
            View.AllowDrop = true;
            View.MouseMove -= MultiMouseMove;
            View.Drop -= MultiDrop;
        }

        private void SingleMouseMove(object sender, MouseEventArgs e)
        {
            if (!CanDragDrop)
            {
                return;
            }
            TView listview = sender as TView;
            TModel select = (TModel)listview.SelectedItem;
            if (listview.SelectedIndex < 0)
            {
                return;
            }
            if (e.LeftButton == MouseButtonState.Pressed && IsMouseOverTarget(GetItem(listview.SelectedIndex), new GetPositionDelegate(e.GetPosition)))
            {
                DataObject data = new DataObject(typeof(TModel), select);

                DragDrop.DoDragDrop(listview, data, DragDropEffects.Move);
            }
        }

        public virtual bool CanDragDrop => true;

        private void SingleDrop(object sender, DragEventArgs e)
        {
            if (e.Data.GetDataPresent(typeof(TModel)))
            {
                TModel item = (TModel)e.Data.GetData(typeof(TModel));
                //index为放置时鼠标下元素项的索引
                int index = GetCurrentIndex(new GetPositionDelegate(e.GetPosition));
                if (index > -1)
                {
                    //拖动元素集合的第一个元素索引
                    int oldIndex = (View.ItemsSource as ObservableCollection<TModel>).IndexOf(item);
                    if (oldIndex == index)
                    {
                        return;
                    }
                    //下边那个循环要求数据源必须为ObservableCollection<T>类型，T为对象

                    (View.ItemsSource as ObservableCollection<TModel>).Move(oldIndex, index);
                    SingleItemDragDroped?.Invoke(this, new SingleItemDragDropedEventArgs(oldIndex, index));
                    // lvw.SelectedItems.Clear();
                    //ListView.SelectedIndex = index;
                }
            }
        }

        private void MultiMouseMove(object sender, MouseEventArgs e)
        {
            //TView listview = sender as TView;
            if (e.LeftButton == MouseButtonState.Pressed)
            {
                IList list = GetSelectedItems();
                DataObject data = new DataObject(typeof(IList), list);
                if (list.Count > 0)
                {
                    DragDrop.DoDragDrop(View, data, DragDropEffects.Move);
                }
            }
        }

        private void MultiDrop(object sender, DragEventArgs e)
        {
            if (e.Data.GetDataPresent(typeof(IList)))
            {
                IList peopleList = e.Data.GetData(typeof(IList)) as IList;
                //index为放置时鼠标下元素项的索引
                int index = GetCurrentIndex(new GetPositionDelegate(e.GetPosition));
                if (index > -1)
                {
                    TModel Logmess = (TModel)peopleList[0];
                    //拖动元素集合的第一个元素索引
                    int OldFirstIndex = (View.ItemsSource as ObservableCollection<TModel>).IndexOf(Logmess);
                    //下边那个循环要求数据源必须为ObservableCollection<T>类型，T为对象
                    for (int i = 0; i < peopleList.Count; i++)
                    {
                        (View.ItemsSource as ObservableCollection<TModel>).Move(OldFirstIndex, index);
                    }
                    GetSelectedItems().Clear();
                }
            }
        }

        private int GetCurrentIndex(GetPositionDelegate getPosition)
        {
            int index = -1;
            for (int i = 0; i < View.Items.Count; ++i)
            {
                TViewItem item = GetItem(i);
                if (item != null && IsMouseOverTarget(item, getPosition))
                {
                    index = i;
                    break;
                }
            }
            return index;
        }

        private bool IsMouseOverTarget(Visual target, GetPositionDelegate getPosition)
        {
            if (target == null)
            {
                return false;
            }
            Rect bounds = VisualTreeHelper.GetDescendantBounds(target);
            Point mousePos = getPosition((IInputElement)target);
            return bounds.Contains(mousePos);
        }

        private delegate Point GetPositionDelegate(IInputElement element);

        public TViewItem GetItem(int index)
        {
            if (View.ItemContainerGenerator.Status != GeneratorStatus.ContainersGenerated)
            {
                return null;
            }
            if (index < 0)
            {
                return null;
            }
            return View.ItemContainerGenerator.ContainerFromIndex(index) as TViewItem;
        }

        protected abstract IList GetSelectedItems();

        public delegate void SingleItemDragDropedEventHandler(object sender, SingleItemDragDropedEventArgs e);

        public event SingleItemDragDropedEventHandler SingleItemDragDroped;

        public class SingleItemDragDropedEventArgs : EventArgs
        {
            public SingleItemDragDropedEventArgs(int oldIndex, int newIndex)
            {
                OldIndex = oldIndex;
                NewIndex = newIndex;
            }

            public int OldIndex { get; private set; }
            public int NewIndex { get; private set; }
        }
    }
}
