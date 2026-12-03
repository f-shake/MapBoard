# 2026-12 依赖漏洞审计（B12）

> 目的：给“本轮重构后到底还有没有已知漏洞依赖”留一份可复现的记录。
> 日期：**2026-12-03**（B12 阶段二）。执行人：AI（主代理），命令与输出见下。

## 1. 命令与口径

```powershell
dotnet list <工程> package --vulnerable --include-transitive
```

- **`--include-transitive` 必须带**：传递依赖（例如 EF Core 带进来的 `SQLitePCLRaw`）不列出来会漏报。
- 只扫描**可构建**的四个工程：`MapBoard.UI`、`MapBoard.MAUI`、`MapBoard.Tests`、`MapBoard.UiTests`。`MapBoard.Extension` / `MapBoard.Extension.AMap` 是纯接口与实现类库，依赖随 UI 一起被扫到。
- `scripts/verify.ps1` 的警告基线**不统计** `NU*` 漏洞告警（那是编译警告口径），所以漏洞只能靠本文件单独跟踪。

## 2. 结果（2026-12-03）

| 工程 | 结论 |
|---|---|
| `MapBoard.UI` | **没有易受攻击的包**（含传递依赖） |
| `MapBoard.MAUI` | **没有易受攻击的包**（含传递依赖） |
| `MapBoard.Tests` | **没有易受攻击的包**（含传递依赖） |
| `MapBoard.UiTests` | **没有易受攻击的包**（含传递依赖） |

NuGet 源：`https://api.nuget.org/v3/index.json` 与 `C:\Program Files (x86)\Microsoft SDKs\NuGetPackages\`（本机配置）。

## 3. 与历史记录的对照

| 历史问题 | 现状 |
|---|---|
| `SixLabors.ImageSharp 3.1.12`（B1 记录，高危/中危多条，因许可证不能升 3.2+） | **已不存在**：B2 移除 ImageSharp，改用平台钩子 `MapBoard.Mapping.TileImageConverter`（桌面 Magick、安卓系统 Bitmap） |
| `SQLitePCLRaw.lib.e_sqlite3 2.1.11`（EF Core 传递依赖，高危 GHSA-2m69-gcr7-jv3q） | **已消除**：中央包管理传递固定到 `2.1.14`（`Directory.Packages.props` 有注释说明），本次扫描无告警 |
| `Magick.NET-Q8-AnyCPU 14.9.1` 的 NU1901/1902/1903（B0/B1 记录） | **已消除**：现为 `Magick.NET-Q8-AnyCPU 15.1.1`，本次扫描无告警 |
| `FzStandardLib`（B4 前）内嵌的 Newtonsoft 13 / CsvHelper 27 / AutoMapper 10 / System.Data.SQLite 1.0.113 | **已随闭源 DLL 删除而消失**（B5） |

## 4. 已知“不升级”的决定（不是漏洞，但记在这里免得以后重复讨论）

- **Esri ArcGIS Runtime 停在 `200.8.3`**：只升补丁、不升 300.x（重构总规划已拍板，授权/水印问题本轮不处理）。
- **`FzLib` 锁 `3.3.6`**：核心用到的 API 在该版本稳定，升级需回归全部 call site（B4 已迁移完毕）。
- **`Xamarin.AndroidX.*` 系列与 MAUI workload 版本绑定**（`10.0.110`），不单独拔高。

## 5. 复跑方式

```powershell
# 在仓库根执行；有漏洞时命令会列出“has the following vulnerable packages”
foreach ($p in 'MapBoard.UI','MapBoard.MAUI','MapBoard.Tests','MapBoard.UiTests') {
    Write-Output "===== $p ====="
    dotnet list $p package --vulnerable --include-transitive
}
```

> 说明：本文件只在“审计结论有变化”时更新，不随每次依赖小版本升级改写；换基线时把日期与结果一起更新。
