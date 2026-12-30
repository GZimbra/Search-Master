# Ágora — Windows

O navegador se chamava Search Master. O identificador do instalador, o `SearchMaster.exe` e a pasta de dados continuam os mesmos, para a versão nova atualizar a antiga sem perder dados.

Navegador para Windows 10/11 em C# .NET 10 + WPF sobre **Microsoft Edge WebView2**. Mesmas funções e identidade visual (preto, vermelho e branco) do app Android.

> Este repositório tem duas branches: **[`android`](https://github.com/gzimbra/search-master/tree/android)** (app Android, Kotlin + GeckoView) e **`windows`** (esta).

## Funcionalidades

- Abas com faixa superior e grade com miniatura (Ctrl+Shift+A), abas privadas (InPrivate, perfil separado).
- Barra de endereço com sugestões do Google (sem cookies) + histórico; Alt+Enter abre em nova aba.
- Bloqueio de anúncios com contador por página; liga/desliga no escudo; lista atualizável nas Configurações.
- Página inicial com logo animado, atalhos e imagem de fundo personalizada.
- Biblioteca: favoritos (Ctrl+D), histórico (Ctrl+H) e senhas.
- Arquivos (Ctrl+O ou arrastar): PDF, HTML e mídia no WebView2; **Word (.docx), PowerPoint (.pptx/.ppsx), ODT e Markdown** no visualizador local ([`docviewer`](docviewer/README.md)), Markdown com *Visualização* e *Texto cru*. Downloads desses tipos abrem sozinhos numa aba. Nada sai do computador.
- Importação do Chrome: direto do perfil do Chrome/Edge/Brave instalado (favoritos + histórico) ou
  por arquivo (zip do Takeout, `.html` de favoritos, `.csv` de senhas).
- Senhas importadas cifradas com DPAPI; botão de chave na barra preenche o login na origem correta.
- Instalador registra o app como navegador (pode ser escolhido como padrão em Aplicativos padrão).
- Uma instância só: links externos abrem como nova aba na janela existente.

## Instalar

Baixe em [Releases](https://github.com/gzimbra/search-master/releases) o pré-release `windows-build-*` mais recente:

| Arquivo | Uso |
| --- | --- |
| `Agora-<versão>-x64-setup.exe` | Instalador, PCs Intel/AMD (maioria) |
| `Agora-<versão>-arm64-setup.exe` | Instalador, PCs ARM (Snapdragon / Copilot+ PC) |
| `Agora-<versão>-x64-portable.zip` | Sem instalar: extraia e rode `SearchMaster.exe` (também há `arm64-portable.zip`) |

O instalador é por usuário (não pede admin) e registra o Ágora como navegador. Para torná-lo padrão: *Configurações → Aplicativos → Aplicativos padrão → Ágora*.

**Aviso do SmartScreen:** os binários não têm assinatura de código, então na primeira execução o Windows mostra "O Windows protegeu o computador". Clique em **Mais informações → Executar assim mesmo**. O aviso só some com certificado de assinatura (Authenticode).

Requisitos: Windows 10 1809+ (x64 ou ARM64) com WebView2 Runtime. Já vem no Windows 11 e no Windows 10 atualizado; se faltar, instale o [Evergreen Runtime](https://developer.microsoft.com/microsoft-edge/webview2/).

## Stack

| | Windows | Android (comparação) |
| --- | --- | --- |
| Linguagem / UI | C# .NET 10 + WPF | Kotlin + Jetpack Compose |
| Motor | Microsoft Edge WebView2 (Chromium do sistema) | GeckoView |
| Bloqueio de anúncios | Regras `declarativeNetRequest` dentro do Chromium (StevenBlack/hosts, ~80 mil domínios) | uBlock Origin (extensão) |
| Dados | SQLite + DPAPI (escopo do usuário) | Room (SQLite) + Android Keystore |

- **Por que WebView2 e não Gecko/CEF:** GeckoView não existe para desktop embutido; CEF/Electron empacotariam outro Chromium inteiro (150 MB+ e atualizações de segurança por nossa conta). WebView2 já vem no Windows e recebe patches pelo Windows Update.
- **Por que não uBlock Origin:** o Chromium removeu Manifest V2 e o suporte do WebView2 a extensões MV3 é parcial. O filtro por domínio é determinístico. Limite: não faz filtro cosmético (esconder elementos), só bloqueia requisições.

## Velocidade

Três decisões que não devem ser desfeitas sem medir:

- **Nada de `WebResourceRequested` com filtro `*` em aba normal.** Cada pedido da página para até a thread de UI responder. O bloqueio e o Sec-GPC são duas extensões internas geradas pelo app (`ShieldExtension`), sem script, que o motor aplica sozinho. O filtro antigo só vale na aba privada (extensões não rodam no InPrivate) e enquanto o escudo é instalado.
- **`Network.enable` só com o painel de segurança aberto.** É o que mais pesa em página que já está em cache. Para analisar uma página já aberta, o painel pede para recarregar.
- **Um WebView2 vazio fica pronto na memória** (`WarmWebView`) para a próxima aba. Não é criado em PC com menos de 4 GB de RAM.

Navegação que começa durante a instalação de uma extensão morre com `ConnectionAborted`: por isso `Shield.Installing`.

## Estrutura

```
windows/
  SearchMaster.Windows.sln
  global.json                      SDK .NET 10 fixado
  Directory.Build.props            versão do app
  src/SearchMaster.Core/           lógica pura e testável: endereço/sugestões, SQLite, importadores, blocklist
  src/SearchMaster.App/            WPF: janela, views, WebView2, bloqueador, instância única, self-test
  tests/SearchMaster.Core.Tests/   testes do núcleo
  installer/SearchMaster.iss       instalador Inno Setup 6 (x64 / ARM64)
.github/workflows/windows.yml      CI em windows-latest
```

## Compilar

Requisitos: .NET SDK 10, Windows 10/11. Instalador: [Inno Setup 6](https://jrsoftware.org/isinfo.php) (`iscc` no PATH).

```powershell
git clone -b windows https://github.com/gzimbra/search-master.git
cd search-master\windows
dotnet test --project tests/SearchMaster.Core.Tests
dotnet publish src/SearchMaster.App -c Release -r win-x64 -o publish/win-x64      # ou win-arm64
iscc /DAppVersion=0.1.0 /DSourceDir=..\publish\win-x64 /DArch=x64 installer\SearchMaster.iss
```

O publish gera executável único self-contained (não exige .NET instalado no PC do usuário). O projeto WPF compila em Linux (`EnableWindowsTargeting`), mas só roda no Windows.

### CI

`.github/workflows/windows.yml` roda em `windows-latest` a cada push na branch `windows` que altere `windows/**` (ou manualmente): testes, publish x64/ARM64, self-test com screenshots (`SearchMaster.exe --selftest <pasta>`), zips portáteis, instaladores e pré-release `windows-build-N` em Releases.

## Licença

GPL-3.0, a mesma do app Android.
