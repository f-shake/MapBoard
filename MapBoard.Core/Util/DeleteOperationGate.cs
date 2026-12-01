using System.Threading;

namespace MapBoard.Util
{
    /// <summary>
    /// 要素删除的串行闸。删除期间连续点删除按钮、按 Delete 或执行“复制并移动”等同样会删要素的操作时，
    /// 保证同一时刻只有一次删除在跑，避免并发事务互相干扰。
    /// </summary>
    public static class DeleteOperationGate
    {
        private static readonly SemaphoreSlim Semaphore = new SemaphoreSlim(1, 1);

        public static bool TryEnter()
        {
            return Semaphore.Wait(0);
        }

        public static void Exit()
        {
            Semaphore.Release();
        }
    }
}