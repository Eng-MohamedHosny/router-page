; Custom NSIS rules for Router Page (Modern x64 and Legacy ia32 / Windows 7 SP1+).
; - Keeps Modern and Legacy install folders distinct so both install side by side
;   without clobbering each other (both keep RouterPage.exe as the executable).
; - Adds an optional Desktop shortcut checkbox page in interactive mode (Start Menu
;   shortcut is always created; skipped on silent installs and auto-updates).
; - Writes resources\install-kind = installed so the app uses %APPDATA% instead of
;   the install folder, shows "installed" in About / Copy report, and prepares for
;   the future auto-updater.

!undef APP_FILENAME
!if "${APP_ID}" == "org.routerpage.browser.legacy"
  !define APP_FILENAME "Router Page (Legacy)"
!else
  !define APP_FILENAME "Router Page"
!endif

!ifndef BUILD_UNINSTALLER
  Var RpOptionsDialog
  Var RpDesktopCheckbox
  Var RpSkipDesktopShortcut

  !macro customInit
    ${If} ${isNoDesktopShortcut}
      StrCpy $RpSkipDesktopShortcut "1"
    ${Else}
      StrCpy $RpSkipDesktopShortcut "0"
    ${EndIf}
  !macroend

  !macro customPageAfterChangeDir
    Page custom RpOptionsPageCreate RpOptionsPageLeave

    Function RpOptionsPageCreate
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
