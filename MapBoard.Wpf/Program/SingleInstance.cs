using System;
using System.Threading;

namespace MapBoard.Wpf.Program
{
    /// <summary>
    /// 基于命名互斥量的单实例检测
    /// </summary>
    /// <remarks>
    /// 用 <c>Local\</c> 前缀，作用域是当前登录会话：同一用户重复启动会被识别，不同用户各开各的。
    /// 互斥量由操作系统在内核里维护，进程异常退出时句柄随之回收，不会留下需要清理的残留文件。
    /// 这里不申请所有权（<c>initiallyOwned: false</c>）：只需要“这个内核对象是否已经存在”，
    /// 申请所有权会把线程退出/异常终止卷进“被遗弃的互斥量”语义，而本项目不需要那层语义。
    /// </remarks>
    public class SingleInstance : IDisposable
    {
        private readonly Mutex mutex;

        /// <summary>
        /// 创建一个单实例检测器
        /// </summary>
        /// <param name="name">互斥量名称，同一会话内同名即为同一实例</param>
        public SingleInstance(string name)
        {
            if (string.IsNullOrEmpty(name))
            {
                throw new ArgumentNullException(nameof(name), "单实例名称不能为空");
            }

            Name = name;
            // 句柄必须一直活着：本对象由调用方（App）持有，字段不能是局部的
            mutex = new Mutex(false, @"Local\" + name, out bool createdNew);
            ExistAnotherInstance = !createdNew;
        }

        /// <summary>
        /// 互斥量名称
        /// </summary>
        public string Name { get; }

        /// <summary>
        /// 是否已经存在另一个实例
        /// </summary>
        public bool ExistAnotherInstance { get; }

        public void Dispose()
        {
            mutex.Dispose();
        }
    }
}
