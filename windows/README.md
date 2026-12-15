# Search Master para Windows

Versão desktop do Search Master: mesmas funções e identidade visual (preto, vermelho e branco) do app Android.

## Stack

| | Android | Windows |
|---|---|---|
| Linguagem / UI | Kotlin + Jetpack Compose | C# .NET 10 + WPF |
| Motor | GeckoView | Microsoft Edge WebView2 (Chromium do sistema) |
| Bloqueio de anúncios | uBlock Origin (extensão) | Filtro nativo por domínio no `WebResourceRequested` (StevenBlack/hosts, ~80 mil domínios) |
| Dados | Room (SQLite) + Android Keystore | SQLite + DPAPI (escopo do usuário) |

Por que WebView2 e não Gecko/CEF: GeckoView não existe para desktop embutido; CEF/Electron
empacotariam outro Chromium inteiro (150 MB+ e atualizações de segurança por nossa conta).
WebView2 já vem no Windows 10/11 e recebe patches pelo Windows Update.

Por que não uBlock Origin: o Chromium removeu Manifest V2 e o suporte do WebView2 a extensões
MV3 (declarativeNetRequest) é parcial. O filtro por domínio é determinístico e não depende disso.
Limite conhecido: não faz filtro cosmético (esconder elementos), só bloqueia requisições.

## Funções

- Abas com faixa superior e grade com miniatura (Ctrl+Shift+A), abas privadas (InPrivate, perfil separado).
- Barra de endereço com sugestões do Google (sem cookies) + histórico; Alt+Enter abre em nova aba.
- Bloqueio de anúncios com contador por página; liga/desliga no escudo; lista atualizável nas Configurações.
- Página inicial com logo animado, atalhos e imagem de fundo personalizada.
- Biblioteca: favoritos (Ctrl+D), histórico (Ctrl+H) e senhas.
- Importação do Chrome: direto do perfil do Chrome/Edge/Brave instalado (favoritos + histórico) ou
  por arquivo (zip do Takeout, `.html` de favoritos, `.csv` de senhas).
- Senhas importadas cifradas com DPAPI; botão de chave na barra preenche o login na origem correta.
- Instalador registra o app como navegador (pode ser escolhido como padrão em Aplicativos padrão).
- Uma instância só: links externos abrem como nova aba na janela existente.

## Build

```powershell
cd windows
dotnet test --project tests/SearchMaster.Core.Tests
dotnet publish src/SearchMaster.App -c Release -r win-x64 -o publish/win-x64
iscc /DAppVersion=0.1.0 /DSourceDir=..\publish\win-x64 /DArch=x64 installer\SearchMaster.iss
```

O projeto WPF compila também em Linux (`EnableWindowsTargeting`), mas só roda no Windows.
O CI (`.github/workflows/windows.yml`) roda em `windows-latest`: testes, publish x64/ARM64,
self-test com screenshots (`SearchMaster.exe --selftest <pasta>`), zip portátil e instalador.

## Requisitos

Windows 10 1809+ (x64 ou ARM64) com WebView2 Runtime. Binários sem assinatura de código:
o SmartScreen avisa na primeira execução ("Mais informações" → "Executar assim mesmo").
