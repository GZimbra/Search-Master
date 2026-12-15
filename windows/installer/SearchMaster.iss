; Instalador do Search Master para Windows (Inno Setup 6).
; Compilar: iscc /DAppVersion=0.1.0 /DSourceDir=..\publish\win-x64 /DArch=x64 SearchMaster.iss
; Instala por usuário (sem admin) e registra o app como navegador que pode ser escolhido como padrão.

#ifndef AppVersion
  #define AppVersion "0.1.0"
#endif
#ifndef SourceDir
  #define SourceDir "..\publish\win-x64"
#endif
#ifndef Arch
  #define Arch "x64"
#endif

; "x64compatible" também aceita ARM64 com emulação; ARM64 nativo usa o identificador "arm64".
#if Arch == "arm64"
  #define ArchId "arm64"
#else
  #define ArchId "x64compatible"
#endif

#define AppName "Search Master"
#define AppExe "SearchMaster.exe"
#define ProgId "SearchMasterHTML"

[Setup]
AppId={{6B3E3C1D-0F7A-4E1B-9A57-5E4D2C0B8A11}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=Search Master
DefaultDirName={localappdata}\Programs\SearchMaster
DefaultGroupName={#AppName}
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
OutputBaseFilename=SearchMaster-{#AppVersion}-{#Arch}-setup
OutputDir=..\dist
SetupIconFile=..\src\SearchMaster.App\Assets\SearchMaster.ico
UninstallDisplayIcon={app}\{#AppExe}
Compression=lzma2/ultra64
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed={#ArchId}
ArchitecturesInstallIn64BitMode={#ArchId}
MinVersion=10.0.17763
CloseApplications=yes

[Languages]
Name: "ptbr"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl"
Name: "en"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\{#AppExe}"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#AppExe}"; Tasks: desktopicon

[Registry]
; ProgId para links http/https.
Root: HKA; Subkey: "Software\Classes\{#ProgId}"; ValueType: string; ValueData: "Search Master HTML"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\{#ProgId}"; ValueName: "URL Protocol"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\{#ProgId}\DefaultIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Classes\{#ProgId}\shell\open\command"; ValueType: string; ValueData: """{app}\{#AppExe}"" ""%1"""
; Capacidades: aparece em Configurações > Aplicativos padrão.
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster"; ValueType: string; ValueData: "{#AppName}"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\DefaultIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\shell\open\command"; ValueType: string; ValueData: """{app}\{#AppExe}"""
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities"; ValueName: "ApplicationName"; ValueType: string; ValueData: "{#AppName}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities"; ValueName: "ApplicationDescription"; ValueType: string; ValueData: "Navegador com bloqueio de anúncios e visual preto e vermelho."
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities"; ValueName: "ApplicationIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\URLAssociations"; ValueName: "http"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\URLAssociations"; ValueName: "https"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\RegisteredApplications"; ValueName: "SearchMaster"; ValueType: string; ValueData: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities"; Flags: uninsdeletevalue

[Run]
Filename: "{app}\{#AppExe}"; Description: "{cm:LaunchProgram,{#AppName}}"; Flags: nowait postinstall skipifsilent

[Code]
// O app precisa do WebView2 Runtime (já vem no Windows 11 e no Windows 10 atualizado).
function WebView2Installed(): Boolean;
var
  v: String;
begin
  Result :=
    RegQueryStringValue(HKLM, 'SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}', 'pv', v) or
    RegQueryStringValue(HKLM, 'SOFTWARE\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}', 'pv', v) or
    RegQueryStringValue(HKCU, 'Software\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}', 'pv', v);
  Result := Result and (v <> '') and (v <> '0.0.0.0');
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  ErrorCode: Integer;
begin
  if (CurStep = ssPostInstall) and not WebView2Installed() then
    if MsgBox('O Microsoft Edge WebView2 Runtime não foi encontrado. Abrir a página de download?', mbConfirmation, MB_YESNO) = IDYES then
      ShellExec('open', 'https://go.microsoft.com/fwlink/p/?LinkId=2124703', '', '', SW_SHOWNORMAL, ewNoWait, ErrorCode);
end;
