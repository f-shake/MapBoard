; 地图画板 NSIS 安装脚本（B12 重写）
; 编码约定：UTF-8 带 BOM + Unicode true —— 仓库其余文件均为 UTF-8，NSIS 3 默认 Unicode 构建，
; 若按 GBK 保存，在非中文代码页机器上编译会出现中文字面量乱码或解析失败。
Unicode true

; 自定义常量
!define MainWindow "MapBoard"
!define /date PRODUCT_TIME %Y%m%d%H%M
; 版本号来源：仓库根 Directory.Build.props 的 MapBoardReleaseVersion（字面量由 VersionConsistencyTests 守护）
!ifdef ClientVersion
!else
  !define ClientVersion 2026.12.5
!endif

; 安装程序初始定义常量
!define PRODUCT_NAME "MapBoard"
!define PRODUCT_VERSION ${ClientVersion}
!define PRODUCT_PUBLISHER "autodotua"
!define PRODUCT_WEB_SITE "https://github.com/f-shake/MapBoard"
!define PRODUCT_DIR_REGKEY "Software\Microsoft\Windows\CurrentVersion\App Paths\${MainWindow}"
!define PRODUCT_UNINST_KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\${PRODUCT_NAME}"
!define PRODUCT_UNINST_ROOT_KEY "HKLM"
!define PUBLISH_DIR "Generation\Publish"
!define PAYLOAD_DIR "${PUBLISH_DIR}\WPF_Contained"
!define VC_RUNTIME_KEY "SOFTWARE\Microsoft\VisualStudio\14.0\VC\Runtimes\x64"
!define VC_RUNTIME_URL "https://aka.ms/vs/17/release/vc_redist.x64.exe"

; 写 HKLM 与 Program Files 需要管理员权限。旧脚本没有声明，标准用户下会静默失败。
RequestExecutionLevel admin

SetCompressor lzma

; ------ MUI 现代界面定义 ------
!include "MUI2.nsh"

!define MUI_ABORTWARNING
!define MUI_ICON "MapBoard.UI\icon.ico"
!define MUI_UNICON "${NSISDIR}\Contrib\Graphics\Icons\modern-uninstall.ico"
!define MUI_WELCOMEPAGE_TEXT "本向导将安装 ${PRODUCT_NAME} ${PRODUCT_VERSION}（64 位桌面版）。$\r$\n$\r$\n安装包已内置 .NET 运行时，安装后无需再装 .NET；若系统缺少 Microsoft Visual C++ 2015-2022 运行库（x64），地图渲染可能失败，向导会提示下载。$\r$\n$\r$\n卸载不会删除 %LocalAppData%\MapBoard 中的用户数据；若你把程序目录当作便携数据目录（放 CONFIG_HERE），数据就在安装目录里，卸载前请自行备份。"

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
; 安装器是提权进程，完成页直接“运行”会让程序继承管理员令牌，从资源管理器拖文件会被 UIPI 拦截；
; 这里保留入口但默认不勾选，让用户从开始菜单以普通权限启动。
!define MUI_FINISHPAGE_RUN "$INSTDIR\${MainWindow}.exe"
!define MUI_FINISHPAGE_RUN_NOTCHECKED
!insertmacro MUI_PAGE_FINISH

ManifestDPIAware true

!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "SimpChinese"

Name "${PRODUCT_NAME} ${PRODUCT_VERSION}"
OutFile "${PUBLISH_DIR}\${PRODUCT_NAME}Setup_${ClientVersion}_${PRODUCT_TIME}.exe"
InstallDir "$PROGRAMFILES64\${PRODUCT_NAME}"
ShowInstDetails show
ShowUnInstDetails show

; 安装包自身的文件版本信息（否则在文件属性/软件清单里看不到版本）
VIProductVersion "${PRODUCT_VERSION}.0"
VIAddVersionKey "ProductName" "${PRODUCT_NAME}"
VIAddVersionKey "FileDescription" "${PRODUCT_NAME} 安装程序"
VIAddVersionKey "FileVersion" "${PRODUCT_VERSION}"
VIAddVersionKey "ProductVersion" "${PRODUCT_VERSION}"
VIAddVersionKey "CompanyName" "${PRODUCT_PUBLISHER}"
VIAddVersionKey "LegalCopyright" "Copyright © ${PRODUCT_PUBLISHER}"

; ------ 安装前检查 ------
Function .onInit
  ; 缺 VC++ 2015-2022 x64 运行库时给出提示（Esri/GDAL 原生库依赖它）。
  ; x64 运行库信息由 32 位的 redist 安装器写入 WOW6432Node，所以先看 32 位视图；同时兼容写进 64 位视图的版本。
  SetRegView 32
  ReadRegDWORD $0 HKLM "${VC_RUNTIME_KEY}" "Installed"
  SetRegView 64
  ReadRegDWORD $1 HKLM "${VC_RUNTIME_KEY}" "Installed"
  ${If} $0 != 1
  ${AndIf} $1 != 1
    MessageBox MB_ICONEXCLAMATION|MB_YESNO "未检测到 Microsoft Visual C++ 2015-2022 运行库（x64）。地图渲染与 FileGDB 导入可能失败，是否先打开下载页？" IDNO +2
    ExecShell "open" "${VC_RUNTIME_URL}"
  ${EndIf}

  ; 本安装器是 64 位程序的安装器：后续 App Paths / 卸载项统一写 64 位视图，
  ; 否则 64 位 shell 与进程看不到 App Paths（32 位安装器的默认视图是 WOW6432Node）。
  SetRegView 64

  ; 覆盖安装沿用上次选择的安装目录：NSIS 的 InstallDirRegKey 不受 SetRegView 影响（永远按 32 位视图读），
  ; 而我们把卸载项写在 64 位视图，所以这里显式读 InstallLocation；读不到就保留 InstallDir 的默认值。
  ReadRegStr $2 HKLM "${PRODUCT_UNINST_KEY}" "InstallLocation"
  ${If} $2 != ""
    StrCpy $INSTDIR $2
  ${EndIf}
FunctionEnd

Section "MainSection" SEC01
  ExecWait "taskkill /f /im ${MainWindow}.exe"
  SetOutPath "$INSTDIR"
  ; 用 on 而不是 ifnewer：降级安装/目录里有更新自测构建时也能让实际文件与安装包版本一致。
  SetOverwrite on
  CreateDirectory "$SMPROGRAMS\${PRODUCT_NAME}"
  CreateShortCut "$SMPROGRAMS\${PRODUCT_NAME}\${PRODUCT_NAME}.lnk" "$INSTDIR\${MainWindow}.exe"
  CreateShortCut "$DESKTOP\${PRODUCT_NAME}.lnk" "$INSTDIR\${MainWindow}.exe"
  File /r "${PAYLOAD_DIR}\*.*"
SectionEnd

Section -AdditionalIcons
  WriteIniStr "$INSTDIR\${PRODUCT_NAME}.url" "InternetShortcut" "URL" "${PRODUCT_WEB_SITE}"
  CreateShortCut "$SMPROGRAMS\${PRODUCT_NAME}\Website.lnk" "$INSTDIR\${PRODUCT_NAME}.url"
  CreateShortCut "$SMPROGRAMS\${PRODUCT_NAME}\Uninstall.lnk" "$INSTDIR\uninst.exe"
SectionEnd

Section -Post
  WriteUninstaller "$INSTDIR\uninst.exe"
  WriteRegStr HKLM "${PRODUCT_DIR_REGKEY}" "" "$INSTDIR\${MainWindow}.exe"
  WriteRegStr ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}" "DisplayName" "$(^Name)"
  WriteRegStr ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}" "UninstallString" "$INSTDIR\uninst.exe"
  WriteRegStr ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}" "DisplayIcon" "$INSTDIR\${MainWindow}.exe"
  WriteRegStr ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}" "DisplayVersion" "${PRODUCT_VERSION}"
  WriteRegStr ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}" "URLInfoAbout" "${PRODUCT_WEB_SITE}"
  WriteRegStr ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}" "Publisher" "${PRODUCT_PUBLISHER}"

  ; 清掉旧版本可能写在 32 位视图里的卸载项，避免“应用和功能”里出现两条同名条目。
  SetRegView 32
  DeleteRegKey ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}"
  SetRegView 64
SectionEnd

/******************************
 *  以下是安装程序的卸载部分  *
 ******************************/

Section Uninstall
  SetRegView 64
  ExecWait "taskkill /f /im ${MainWindow}.exe"
  Delete "$INSTDIR\${PRODUCT_NAME}.url"
  Delete "$INSTDIR\uninst.exe"
  Delete "$INSTDIR\*.*"

  Delete "$SMPROGRAMS\${PRODUCT_NAME}\Uninstall.lnk"
  Delete "$SMPROGRAMS\${PRODUCT_NAME}\website.lnk"
  Delete "$DESKTOP\${PRODUCT_NAME}.lnk"
  Delete "$SMPROGRAMS\${PRODUCT_NAME}\${PRODUCT_NAME}.lnk"

  RMDir "$SMPROGRAMS\${PRODUCT_NAME}"

  RMDir /r "$INSTDIR"

  DeleteRegKey ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}"
  DeleteRegKey HKLM "${PRODUCT_DIR_REGKEY}"
  ; 兼容旧版本写在 32 位视图里的键
  SetRegView 32
  DeleteRegKey ${PRODUCT_UNINST_ROOT_KEY} "${PRODUCT_UNINST_KEY}"
  DeleteRegKey HKLM "${PRODUCT_DIR_REGKEY}"
  SetAutoClose true
  ; 默认用户数据（工程、备份、日志、缓存）在 %LocalAppData%\MapBoard，卸载时有意保留；
  ; 便携模式（程序目录放 CONFIG_HERE）的数据在 $INSTDIR，会被 RMDir /r 一并删除（欢迎页/卸载确认里有提示）。
SectionEnd

#-- 根据 NSIS 脚本编辑规则，所有 Function 区段必须放置在 Section 区段之后编写，以避免安装程序出现未可预知的问题。--#

Function un.onInit
  SetRegView 64
  MessageBox MB_ICONQUESTION|MB_YESNO|MB_DEFBUTTON2 "您确实要完全移除 $(^Name) ，及其所有的组件？$\r$\n（%LocalAppData%\MapBoard 中的用户数据不会被删除；若你把程序目录当作便携数据目录使用，卸载会删除该目录，请先备份）" IDYES +2
  Abort
FunctionEnd

Function un.onUninstSuccess
  HideWindow
  MessageBox MB_ICONINFORMATION|MB_OK "$(^Name) 已成功地从您的计算机移除。"
FunctionEnd
