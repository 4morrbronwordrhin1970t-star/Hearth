Unicode true
Name "Hearth Offline"
OutFile "Hearth-Offline-Windows-x64.exe"
InstallDir "$LOCALAPPDATA\Programs\Hearth-Lightweight"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 16
ShowInstDetails show
ShowUninstDetails show
Page directory
Page instfiles
UninstPage uninstConfirm
UninstPage instfiles
Section "Hearth"
  SetOutPath "$INSTDIR"
  File /r "lightweight/Hearth/*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateDirectory "$SMPROGRAMS\Hearth Offline"
  CreateShortcut "$SMPROGRAMS\Hearth Offline\Hearth.lnk" "$INSTDIR\Hearth.exe"
  CreateShortcut "$SMPROGRAMS\Hearth Offline\Uninstall.lnk" "$INSTDIR\Uninstall.exe"
SectionEnd
Section "Uninstall"
  Delete "$SMPROGRAMS\Hearth Offline\Hearth.lnk"
  Delete "$SMPROGRAMS\Hearth Offline\Uninstall.lnk"
  RMDir "$SMPROGRAMS\Hearth Offline"
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\runtime"
  Delete "$INSTDIR\Hearth.exe"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
SectionEnd
