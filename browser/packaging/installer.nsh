; Custom NSIS rules for Router Page (Modern x64 and Legacy ia32 / Windows 7 SP1+).
; Users never see the word "Legacy" (they read it as "an old version"): that build is "32-bit" to them.
; - The x64 installer refuses Windows older than 10 and points at the x86 installer.
; - Keeps Modern and Legacy install folders distinct so both install side by side
;   without clobbering each other (both keep RouterPage.exe as the executable).
; - Adds an optional Desktop shortcut checkbox page in interactive mode (Start Menu
;   shortcut is always created; skipped on silent installs and auto-updates).
; - Moves a 32-bit install made under the old folder name to the new one when it is upgraded.
; - Writes resources\install-kind = installed so the app uses %APPDATA% instead of
;   the install folder, shows "installed" in About / Copy report, and prepares for
;   the future auto-updater.

!undef APP_FILENAME
!if "${APP_ID}" == "org.routerpage.browser.legacy"
  !define APP_FILENAME "Router Page (32-bit)"
  !define RP_32BIT
!else
  !define APP_FILENAME "Router Page"
!endif

!ifndef BUILD_UNINSTALLER
  Var RpOptionsDialog
  Var RpDesktopCheckbox
  Var RpSkipDesktopShortcut

  !ifdef RP_32BIT
    ; Earlier 32-bit builds installed into "...\Router Page (Legacy)", and an upgrade starts from that
    ; folder (read from the registry). Left alone, electron-builder would nest the new folder inside it,
    ; because it appends APP_FILENAME to any path that does not contain it. Installing elsewhere is a
    ; supported upgrade: the old uninstaller removes the old folder and its shortcuts first.
    !macro rpRenameOldInstallDir
      Push $R0
      StrCpy $R0 $INSTDIR "" -21
      ${If} $R0 == "\Router Page (Legacy)"
        StrCpy $INSTDIR $INSTDIR -21
        StrCpy $INSTDIR "$INSTDIR\${APP_FILENAME}"
      ${EndIf}
      Pop $R0
    !macroend
  !endif

  !macro customInit
    !ifndef RP_32BIT
      ; Electron 42 does not start on Windows 7 or 8
      ${IfNot} ${AtLeastWin10}
        MessageBox MB_OK|MB_ICONSTOP "This version needs Windows 10 or later. On Windows 7 or 8, download the x86 version (RouterPage-${VERSION}-x86-setup.exe)." /SD IDOK
        SetErrorLevel 1
        Quit
      ${EndIf}
    !endif

    ${If} ${isNoDesktopShortcut}
      StrCpy $RpSkipDesktopShortcut "1"
    ${Else}
      StrCpy $RpSkipDesktopShortcut "0"
    ${EndIf}

    !ifdef RP_32BIT
      ; silent upgrades show no pages, so the folder is renamed here too
      StrCpy $R1 $INSTDIR
      !insertmacro rpRenameOldInstallDir
      ${If} $R1 != $INSTDIR
        ; the move recreates shortcuts: do not bring back a Desktop shortcut the user did not want
        ${IfNot} ${FileExists} "$DESKTOP\Router Page (Legacy).lnk"
          StrCpy $RpSkipDesktopShortcut "1"
        ${EndIf}
      ${EndIf}
    !endif
  !macroend

  !macro customPageAfterChangeDir
    Page custom RpOptionsPageCreate RpOptionsPageLeave

    Function RpOptionsPageCreate
      !ifdef RP_32BIT
        ; choosing the install mode re-reads the old folder from the registry, after customInit
        !insertmacro rpRenameOldInstallDir
      !endif
      ${If} ${isUpdated}
        Abort
      ${EndIf}
      !insertmacro MUI_HEADER_TEXT "Shortcuts" "Choose whether to add a Desktop shortcut for ${PRODUCT_NAME}."
      nsDialogs::Create 1018
      Pop $RpOptionsDialog
      ${If} $RpOptionsDialog == error
        Abort
      ${EndIf}

      ${NSD_CreateCheckbox} 0u 10u 100% 14u "Create a Desktop shortcut"
      Pop $RpDesktopCheckbox
      ${If} $RpSkipDesktopShortcut == "1"
        ${NSD_Uncheck} $RpDesktopCheckbox
      ${Else}
        ${NSD_Check} $RpDesktopCheckbox
      ${EndIf}

      ${NSD_CreateLabel} 0u 32u 100% 24u "A Start Menu shortcut is always created."
      Pop $0

      nsDialogs::Show
    FunctionEnd

    Function RpOptionsPageLeave
      ${NSD_GetState} $RpDesktopCheckbox $0
      ${If} $0 == ${BST_CHECKED}
        StrCpy $RpSkipDesktopShortcut "0"
      ${Else}
        StrCpy $RpSkipDesktopShortcut "1"
      ${EndIf}
    FunctionEnd
  !macroend

  !macro customInstall
    ; If the user unchecked the Desktop shortcut option, remove the shortcut addDesktopLink created.
    ${If} $RpSkipDesktopShortcut == "1"
      ${If} ${FileExists} "$newDesktopLink"
        WinShell::UninstShortcut "$newDesktopLink"
        Delete "$newDesktopLink"
        System::Call 'Shell32::SHChangeNotify(i 0x8000000, i 0, i 0, i 0)'
      ${EndIf}
    ${EndIf}

    ; Marker read by src/main/install-kind.ts so installed copies always use %APPDATA%
    ; and identify themselves as installed (never present in the portable zip).
    CreateDirectory "$INSTDIR\resources"
    ClearErrors
    FileOpen $0 "$INSTDIR\resources\install-kind" w
    ${IfNot} ${Errors}
      FileWrite $0 "installed$\n"
      FileClose $0
    ${EndIf}
  !macroend
!else
  !macro customUnInstall
    Delete "$INSTDIR\resources\install-kind"
  !macroend
!endif
