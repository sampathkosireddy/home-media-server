; Inno Setup script for HomeStream-Setup-<version>.exe.
;
; Build it with:  uv run python packaging/build.py --installer
; which builds the app first and passes AppVersion, AppFiles, IconFile and
; OutputDir. The defaults below work when the app is already built in dist\.
;
; The installer is per-user: no admin rights, installs to
; %LOCALAPPDATA%\Programs\HomeMediaServer, and adds an "Apps & features" entry.
;
; The app was called Home Media Server until 0.3.0. The program file, its folder and the
; AppId keep that name so that newer versions update the installed copy in place.

#ifndef AppVersion
  #define AppVersion "0.0.0"
#endif
#ifndef AppFiles
  #define AppFiles "..\dist\HomeMediaServer"
#endif
#ifndef IconFile
  #define IconFile "..\build\app.ico"
#endif
#ifndef OutputDir
  #define OutputDir "..\dist"
#endif

#define AppName "HomeStream"
#define OldAppName "Home Media Server"
#define AppExe "HomeMediaServer.exe"

[Setup]
; Keep AppId the same across versions so new versions upgrade in place.
AppId={{37D08AB2-93D9-47F3-827E-4CE1F88CF2F4}
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName} {#AppVersion}
UninstallDisplayName={#AppName}
UninstallDisplayIcon={app}\{#AppExe}
VersionInfoDescription={#AppName} Setup
PrivilegesRequired=lowest
DefaultDirName={autopf}\HomeMediaServer
DisableProgramGroupPage=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
OutputDir={#OutputDir}
OutputBaseFilename=HomeStream-Setup-{#AppVersion}
SetupIconFile={#IconFile}
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
; A running copy is closed by the code below, which knows it lives in the tray.
CloseApplications=no
; Windows keeps a copy of each program's icon and goes on showing it after the program file
; changes. This makes Setup tell Windows to load icons afresh, so a new icon shows at once.
ChangesAssociations=yes

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[InstallDelete]
; Clear out the previous version's libraries so stale files can't be loaded.
Type: filesandordirs; Name: "{app}\_internal"
; Shortcuts under the app's earlier name, so there aren't two of each.
Type: files; Name: "{autoprograms}\{#OldAppName}.lnk"
Type: files; Name: "{autodesktop}\{#OldAppName}.lnk"

[Files]
Source: "{#AppFiles}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[UninstallDelete]
; Also remove the folder when an earlier copy (packaging/build.py --install) created it.
Type: dirifempty; Name: "{app}"

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\{#AppExe}"; Comment: "Share folders with VLC, Nova or Kodi on your TV"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#AppExe}"; Comment: "Share folders with VLC, Nova or Kodi on your TV"; Tasks: desktopicon

[Run]
Filename: "{app}\{#AppExe}"; Description: "{cm:LaunchProgram,{#AppName}}"; Flags: nowait postinstall skipifsilent

[Code]
const
  RunKey = 'Software\Microsoft\Windows\CurrentVersion\Run';
  RunValue = 'HomeMediaServer';
  WebView2Key = 'SOFTWARE\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}';
  WebView2Url = 'https://developer.microsoft.com/microsoft-edge/webview2/';

{ Counts copies of the app running from the install folder, and ends them if Kill is set. }
function RunningCopies(Kill: Boolean): Integer;
var
  Locator, Service, Procs, Proc: Variant;
  I: Integer;
  Prefix, Path: String;
begin
  Result := 0;
  Prefix := Lowercase(AddBackslash(ExpandConstant('{app}')));
  try
    Locator := CreateOleObject('WbemScripting.SWbemLocator');
    Service := Locator.ConnectServer('.', 'root\CIMV2');
    Procs := Service.ExecQuery('SELECT ProcessId, ExecutablePath FROM Win32_Process WHERE Name = ''{#AppExe}''');
    for I := 0 to Procs.Count - 1 do
    begin
      Proc := Procs.ItemIndex(I);
      if not VarIsNull(Proc.ExecutablePath) then
      begin
        Path := Proc.ExecutablePath;
        if Pos(Prefix, Lowercase(Path)) = 1 then
        begin
          Result := Result + 1;
          if Kill then
            Proc.Terminate();
        end;
      end;
    end;
  except
    Log('Could not check for a running copy: ' + GetExceptionMessage);
  end;
end;

procedure StopRunningCopies;
var
  Tries: Integer;
begin
  if RunningCopies(True) = 0 then
    Exit;
  Tries := 0;
  while (RunningCopies(False) > 0) and (Tries < 40) do
  begin
    Sleep(250);
    Tries := Tries + 1;
  end;
end;

{ Asks before closing a running copy (silent runs just close it). False means cancelled. }
function CloseRunningCopy(Silent: Boolean; const Action: String): Boolean;
begin
  Result := True;
  if RunningCopies(False) = 0 then
    Exit;
  if not Silent then
    if MsgBox('{#AppName} is running. ' + Action + ' will close it, which stops anything playing on your TV.',
              mbConfirmation, MB_OKCANCEL) = IDCANCEL then
    begin
      Result := False;
      Exit;
    end;
  StopRunningCopies;
end;

function WebView2Installed: Boolean;
var
  Version: String;
begin
  Result :=
    (RegQueryStringValue(HKLM32, WebView2Key, 'pv', Version) and (Version <> '') and (Version <> '0.0.0.0')) or
    (RegQueryStringValue(HKCU, WebView2Key, 'pv', Version) and (Version <> '') and (Version <> '0.0.0.0'));
end;

function InitializeSetup: Boolean;
var
  ErrorCode: Integer;
begin
  Result := True;
  if not WizardSilent and not WebView2Installed then
    if MsgBox('{#AppName} needs the Microsoft Edge WebView2 Runtime to show its window, ' +
              'and it isn''t installed on this PC.' + #13#10#13#10 +
              'Setup will continue. Open the WebView2 download page now?',
              mbInformation, MB_YESNO) = IDYES then
      ShellExec('open', WebView2Url, '', '', SW_SHOWNORMAL, ewNoWait, ErrorCode);
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  Result := '';
  if not CloseRunningCopy(WizardSilent, 'Setup') then
    Result := 'Close {#AppName} from its tray icon (Quit), then run Setup again.';
end;

function InitializeUninstall: Boolean;
begin
  Result := CloseRunningCopy(UninstallSilent, 'Uninstalling');
end;

{ Turn off "Start with Windows" if it points at this copy. Settings in %APPDATA% are kept. }
procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
var
  Command: String;
begin
  if CurUninstallStep = usUninstall then
    if RegQueryStringValue(HKCU, RunKey, RunValue, Command) and
       (Pos(Lowercase(ExpandConstant('{app}')), Lowercase(Command)) > 0) then
      RegDeleteValue(HKCU, RunKey, RunValue);
end;
