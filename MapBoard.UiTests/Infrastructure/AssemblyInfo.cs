using Xunit;

// UI 用例共用同一个程序副本、同一个单实例 IPC（TCP 23456）和同一份日志，必须串行。
// 本机内存常与用户其它任务共用（16 GB），也不允许并行起多个 Esri 运行时实例。
[assembly: CollectionBehavior(DisableTestParallelization = true)]
