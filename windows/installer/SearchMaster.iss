; Instalador do Ágora para Windows (Inno Setup 6).
; Compilar: iscc /DAppVersion=0.1.0 /DSourceDir=..\publish\win-x64 /DArch=x64 SearchMaster.iss
; Instala por usuário (sem admin) e registra o app como navegador e leitor de PDF/HTML que pode ser
; escolhido em Configurações > Aplicativos padrão.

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

#define AppName "Ágora"
#define AppExe "SearchMaster.exe"
#define ProgId "SearchMasterHTML"
#define PdfProgId "SearchMasterPDF"

[Setup]
; AppId, pasta, .exe e chaves do registro mantêm o nome antigo (Search Master): é o que faz a atualização
; entrar por cima, com dados e navegador padrão preservados. Não trocar.
AppId={{6B3E3C1D-0F7A-4E1B-9A57-5E4D2C0B8A11}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=Ágora
DefaultDirName={localappdata}\Programs\SearchMaster
DefaultGroupName={#AppName}
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
OutputBaseFilename=Agora-{#AppVersion}-{#Arch}-setup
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
; Avisa o Explorer que associações de arquivo mudaram (ícones e "Abrir com" atualizam na hora).
ChangesAssociations=yes

[Languages]
Name: "ptbr"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl"
Name: "en"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[InstallDelete]
; Atalhos criados quando o app se chamava Search Master.
Type: files; Name: "{autoprograms}\Search Master.lnk"
Type: files; Name: "{autodesktop}\Search Master.lnk"

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\{#AppExe}"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#AppExe}"; Tasks: desktopicon

[Registry]
; ProgId de páginas: links http/https e arquivos .html/.htm/.svg. "--single-argument" faz o app tratar tudo depois
; como um único link/arquivo, nunca como opção (proteção contra URLs com "--flag").
Root: HKA; Subkey: "Software\Classes\{#ProgId}"; ValueType: string; ValueData: "Documento HTML do Ágora"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\{#ProgId}"; ValueName: "URL Protocol"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\{#ProgId}"; ValueName: "FriendlyTypeName"; ValueType: string; ValueData: "Documento HTML do Ágora"
Root: HKA; Subkey: "Software\Classes\{#ProgId}\DefaultIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Classes\{#ProgId}\Application"; ValueName: "ApplicationName"; ValueType: string; ValueData: "{#AppName}"
Root: HKA; Subkey: "Software\Classes\{#ProgId}\Application"; ValueName: "ApplicationIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Classes\{#ProgId}\shell\open\command"; ValueType: string; ValueData: """{app}\{#AppExe}"" --single-argument ""%1"""
; ProgId de PDF.
Root: HKA; Subkey: "Software\Classes\{#PdfProgId}"; ValueType: string; ValueData: "Documento PDF do Ágora"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\{#PdfProgId}"; ValueName: "FriendlyTypeName"; ValueType: string; ValueData: "Documento PDF do Ágora"
Root: HKA; Subkey: "Software\Classes\{#PdfProgId}\DefaultIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Classes\{#PdfProgId}\Application"; ValueName: "ApplicationName"; ValueType: string; ValueData: "{#AppName}"
Root: HKA; Subkey: "Software\Classes\{#PdfProgId}\shell\open\command"; ValueType: string; ValueData: """{app}\{#AppExe}"" --single-argument ""%1"""
; "Abrir com" de cada extensão lista o Ágora (sem roubar o padrão atual).
Root: HKA; Subkey: "Software\Classes\.pdf\OpenWithProgids"; ValueName: "{#PdfProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.html\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.htm\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.shtml\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.xhtml\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.xht\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.mht\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.mhtml\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.svg\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
; Documentos do visualizador local (Word, PowerPoint, ODT, Markdown): só "Abrir com", sem virar padrão.
Root: HKA; Subkey: "Software\Classes\.docx\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.pptx\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.ppsx\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.odt\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.md\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\.markdown\OpenWithProgids"; ValueName: "{#ProgId}"; ValueType: string; ValueData: ""; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}"; ValueName: "FriendlyAppName"; ValueType: string; ValueData: "{#AppName}"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\shell\open\command"; ValueType: string; ValueData: """{app}\{#AppExe}"" --single-argument ""%1"""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".pdf"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".html"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".htm"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".shtml"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".xhtml"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".xht"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".mht"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".mhtml"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".svg"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".docx"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".pptx"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".ppsx"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".odt"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".md"; ValueType: string; ValueData: ""
Root: HKA; Subkey: "Software\Classes\Applications\{#AppExe}\SupportedTypes"; ValueName: ".markdown"; ValueType: string; ValueData: ""
; Capacidades: aparece em Configurações > Aplicativos padrão como navegador e leitor de PDF/HTML.
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster"; ValueType: string; ValueData: "{#AppName}"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\DefaultIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\shell\open\command"; ValueType: string; ValueData: """{app}\{#AppExe}"""
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities"; ValueName: "ApplicationName"; ValueType: string; ValueData: "{#AppName}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities"; ValueName: "ApplicationDescription"; ValueType: string; ValueData: "Navegador e leitor de PDF com bloqueio de anúncios e visual preto e vermelho."
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities"; ValueName: "ApplicationIcon"; ValueType: string; ValueData: "{app}\{#AppExe},0"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\StartMenu"; ValueName: "StartMenuInternet"; ValueType: string; ValueData: "SearchMaster"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\URLAssociations"; ValueName: "http"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\URLAssociations"; ValueName: "https"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".pdf"; ValueType: string; ValueData: "{#PdfProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".html"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".htm"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".shtml"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".xhtml"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".xht"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".mht"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".mhtml"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities\FileAssociations"; ValueName: ".svg"; ValueType: string; ValueData: "{#ProgId}"
Root: HKA; Subkey: "Software\RegisteredApplications"; ValueName: "SearchMaster"; ValueType: string; ValueData: "Software\Clients\StartMenuInternet\SearchMaster\Capabilities"; Flags: uninsdeletevalue

[Run]
; O Windows 10/11 não deixa o instalador trocar o app padrão: abre a tela certa para o usuário escolher.
Filename: "ms-settings:defaultapps?registeredAppUser=SearchMaster"; Description: "Definir o Ágora como navegador e leitor de PDF padrão"; Flags: shellexec postinstall skipifsilent nowait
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
