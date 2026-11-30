; Sentinel Mail Desktop 1.1.0 — NSIS installer (Wine-route build)
; Wraps the VERIFIED jpackage app-image (built by the Windows
; Temurin JDK's jpackage under Wine) with proper Windows install
; semantics: per-machine install into Program Files, Start Menu
; group "Sentinel Safeguard", desktop shortcut, Apps & Features
; entry with a working uninstaller — and registration as a
; Windows MAIL CLIENT (owner amendment, 2026-11-21): the app
; appears in Settings -> Default apps -> Email via the modern
; Capabilities/RegisteredApplications registration, carries the
; legacy Clients\Mail registration, and owns the
; SentinelMail.Mailto ProgID its URLAssociation points at, so
; mailto: links open a prefilled compose in this app once the
; user picks it as their default. (Windows reserves the actual
; default-pick to the user; the installer makes the app
; selectable and the handler real.)
;
; Build (estate Wine route, see ogre-wine for the pattern):
;   makensis -DSRCIMG=<app-image dir> -DICONFILE=<sentinel-mail-icon.ico> Sentinel-Mail.nsi
; SRCIMG is the jpackage app-image folder (contains
; "Sentinel Mail.exe" + app/ + runtime/). User data
; (~/.config/SentinelMail equivalents under the Windows profile)
; is NOT removed on uninstall — mail credentials and cache are
; the user's, as with every standard mail client uninstaller.
Unicode true
ManifestDPIAware true
RequestExecutionLevel admin
SetCompressor /SOLID lzma
SetCompressorDictSize 64

!define APPNAME "Sentinel Mail"
!define APPVERSION "1.1.0"
!define VENDOR "Sentinel Safeguard LLC"
; The Compose/jpackage upgrade UUID from desktop/build.gradle.kts —
; kept identical so Windows sees 1.1.0 as the same product line
; as the 1.0.x installs it supersedes.
!define UPGRADE_UUID "c3d4e5f6-7a8b-4c5d-9e6f-2a3b4c5d6e7f"
!ifndef SRCIMG
  !define SRCIMG "C:\img103\Sentinel Mail"
!endif
!ifndef ICONFILE
  !define ICONFILE "sentinel-mail-icon.ico"
!endif

Name "${APPNAME}"
OutFile "Sentinel-Mail-Desktop-1.1.0.exe"
InstallDir "$PROGRAMFILES64\Sentinel Mail"
InstallDirRegKey HKLM "Software\Sentinel Safeguard\Sentinel Mail" "InstallDir"
Icon "${ICONFILE}"
UninstallIcon "${ICONFILE}"

VIProductVersion "1.1.0.0"
VIAddVersionKey "ProductName" "Sentinel Mail"
VIAddVersionKey "CompanyName" "Sentinel Safeguard LLC"
VIAddVersionKey "FileDescription" "Sentinel Mail - direct IMAP/SMTP mail client from Sentinel Safeguard LLC"
VIAddVersionKey "FileVersion" "1.1.0.0"
VIAddVersionKey "ProductVersion" "1.1.0"
VIAddVersionKey "LegalCopyright" "Sentinel Safeguard LLC"

Page directory
Page instfiles
UninstPage uninstConfirm
UninstPage instfiles

Section "Sentinel Mail" SecMain
  SetOutPath "$INSTDIR"
  File /r "${SRCIMG}\*.*"

  ; Install identity
  WriteRegStr HKLM "Software\Sentinel Safeguard\Sentinel Mail" "InstallDir" "$INSTDIR"
  WriteRegStr HKLM "Software\Sentinel Safeguard\Sentinel Mail" "Version" "${APPVERSION}"
  WriteRegStr HKLM "Software\Sentinel Safeguard\Sentinel Mail" "UpgradeUuid" "${UPGRADE_UUID}"

  ; ---- Mail client registration (Default apps -> Email) ----
  ; Legacy Clients\Mail entry: name, icon, open verb.
  WriteRegStr HKLM "Software\Clients\Mail\Sentinel Mail" "" "Sentinel Mail"
  WriteRegStr HKLM "Software\Clients\Mail\Sentinel Mail" "DefaultIcon" "$INSTDIR\Sentinel Mail.exe,0"
  WriteRegStr HKLM "Software\Clients\Mail\Sentinel Mail\shell\open\command" "" '"$INSTDIR\Sentinel Mail.exe"'
  ; Modern capability registration (what Default Apps lists):
  ; the ProgID the mailto association resolves to…
  WriteRegStr HKLM "Software\Classes\SentinelMail.Mailto" "" "Sentinel Mail"
  WriteRegStr HKLM "Software\Classes\SentinelMail.Mailto" "URL Protocol" ""
  WriteRegStr HKLM "Software\Classes\SentinelMail.Mailto\DefaultIcon" "" "$INSTDIR\Sentinel Mail.exe,0"
  WriteRegStr HKLM "Software\Classes\SentinelMail.Mailto\shell\open\command" "" '"$INSTDIR\Sentinel Mail.exe" "%1"'
  ; …the Capabilities key describing the app + association…
  WriteRegStr HKLM "Software\Sentinel Safeguard\Sentinel Mail\Capabilities" "ApplicationName" "Sentinel Mail"
  WriteRegStr HKLM "Software\Sentinel Safeguard\Sentinel Mail\Capabilities" "ApplicationDescription" "Sentinel Mail - direct IMAP/SMTP mail client from Sentinel Safeguard LLC"
  WriteRegStr HKLM "Software\Sentinel Safeguard\Sentinel Mail\Capabilities" "ApplicationIcon" "$INSTDIR\Sentinel Mail.exe,0"
  WriteRegStr HKLM "Software\Sentinel Safeguard\Sentinel Mail\Capabilities\URLAssociations" "mailto" "SentinelMail.Mailto"
  ; …and the RegisteredApplications pointer that surfaces it.
  WriteRegStr HKLM "Software\RegisteredApplications" "Sentinel Mail" "Software\Sentinel Safeguard\Sentinel Mail\Capabilities"

  ; Start Menu group "Sentinel Safeguard" + desktop shortcut
  CreateDirectory "$SMPROGRAMS\Sentinel Safeguard"
  CreateShortcut "$SMPROGRAMS\Sentinel Safeguard\Sentinel Mail.lnk" "$INSTDIR\Sentinel Mail.exe" "" "$INSTDIR\Sentinel Mail.exe" 0
  CreateShortcut "$DESKTOP\Sentinel Mail.lnk" "$INSTDIR\Sentinel Mail.exe" "" "$INSTDIR\Sentinel Mail.exe" 0

  ; Uninstaller + Apps & Features entry
  WriteUninstaller "$INSTDIR\Uninstall Sentinel Mail.exe"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Sentinel Mail" "DisplayName" "Sentinel Mail"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Sentinel Mail" "DisplayVersion" "${APPVERSION}"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Sentinel Mail" "Publisher" "${VENDOR}"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Sentinel Mail" "DisplayIcon" "$INSTDIR\Sentinel Mail.exe"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Sentinel Mail" "UninstallString" '"$INSTDIR\Uninstall Sentinel Mail.exe"'
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Sentinel Mail" "InstallLocation" "$INSTDIR"
SectionEnd

Section "Uninstall"
  Delete "$SMPROGRAMS\Sentinel Safeguard\Sentinel Mail.lnk"
  RMDir "$SMPROGRAMS\Sentinel Safeguard"
  Delete "$DESKTOP\Sentinel Mail.lnk"
  ; Mail client registration out with the app
  DeleteRegValue HKLM "Software\RegisteredApplications" "Sentinel Mail"
  DeleteRegKey HKLM "Software\Clients\Mail\Sentinel Mail"
  DeleteRegKey HKLM "Software\Classes\SentinelMail.Mailto"
  DeleteRegKey HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Sentinel Mail"
  DeleteRegKey HKLM "Software\Sentinel Safeguard\Sentinel Mail"
  RMDir /r "$INSTDIR"
SectionEnd
