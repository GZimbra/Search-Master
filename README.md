<div align="center">
  <img src="docs/img/banner.svg" width="100%" alt="Ágora: navegador Android com GeckoView" />

  <h1>《 Ágora — Navegador Android com GeckoView 》</h1>

  <p>Navegador em Kotlin e Jetpack Compose sobre o motor do Firefox, com importação de dados do Chrome e senhas cifradas no aparelho.</p>

  <p>
    <img src="https://img.shields.io/badge/Kotlin-2.5-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.5" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
    <img src="https://img.shields.io/badge/GeckoView-162-FF7139?style=flat-square&logo=firefoxbrowser&logoColor=white" alt="GeckoView 162" />
    <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=black" alt="Android 8.0+" />
    <img src="https://img.shields.io/github/actions/workflow/status/GZimbra/Search-Master/ci.yml?branch=android&style=flat-square&label=CI" alt="Status do CI na branch android" />
    <img src="https://img.shields.io/badge/Licen%C3%A7a-GPL--3.0-A42E2B?style=flat-square&logo=gnu&logoColor=white" alt="Licença GPL-3.0" />
  </p>
</div>

## Sumário

- [Sobre o Repositório](#sobre-o-repositório)
- [Módulos](#módulos)
- [Projeto](#projeto)
  - [Recursos](#recursos)
  - [Importação do Chrome e conta Google](#importação-do-chrome-e-conta-google)
  - [Painel de segurança](#painel-de-segurança)
- [Tecnologias](#tecnologias)
- [Como Rodar](#como-rodar)
  - [Instalar o APK](#instalar-o-apk)
  - [Compilar](#compilar)
  - [Assinatura de release](#assinatura-de-release)
  - [Atualização do GeckoView](#atualização-do-geckoview)
- [Licença](#licença)

## Sobre o Repositório

O navegador se chamava Search Master. O `applicationId` e a chave de assinatura continuam os mesmos, para o APK novo instalar por cima do antigo sem perder dados.

O repositório tem duas branches independentes: **`android`**, esta, e **[`windows`](https://github.com/GZimbra/Search-Master/tree/windows)**, a versão desktop em C# com WPF e WebView2.

## Módulos

```text
build-logic/convention   plugins de convenção (android app/lib, compose, jvm, detekt)
app                      Application, MainActivity, wiring
core/common              dispatchers
core/designsystem        tema Material 3
core/importer            leitores puros (JVM): zip do Takeout, HTML de favoritos, CSV de senhas, JSON de histórico
core/data                Room (favoritos, histórico, logins) + AES-GCM no Android Keystore + importador
engine/api               BrowserEngine, EngineSession, EngineViewRenderer, ContentBlocker
engine/gecko             implementação GeckoView (único módulo com a dependência)
engine/adblock           uBlock Origin built-in (Fase 3)
feature/browser          tela principal, barra de endereço
feature/tabs             TabManager
feature/settings         configurações, conta Google, importação via SAF
feature/library          favoritos (por pasta) e histórico
architecture-tests       Konsist: feature/core não importam GeckoView
```

Regra: só `engine:gecko` e `engine:adblock` importam `org.mozilla.geckoview`. Quebra de API do Gecko fica contida num módulo. `:architecture-tests` falha o build se a regra for violada.

## Projeto

### Recursos

- Barra de endereço com sugestões de busca (Google) e histórico; busca padrão Google.
- Página inicial com logo, atalhos e imagem de fundo escolhida da galeria do aparelho.
- Abas em grade com miniatura da página e transição animada; doca inferior com ações rápidas.
- Biblioteca: favoritos por pasta e histórico.
- Arquivos: PDF (pdf.js), HTML e mídia direto no motor; **Word (.docx), PowerPoint (.pptx/.ppsx), ODT e Markdown** no visualizador local ([`docviewer`](docviewer/README.md)), com Markdown alternando entre *Visualização* e *Texto cru*. Abre do gerenciador de arquivos, do "Abrir arquivo" e de downloads; nada é enviado para fora do aparelho.
- Importação do Chrome: favoritos, histórico e senhas (ver [Dados do Chrome](#importação-do-chrome-e-conta-google)).
- Senhas cifradas com AES-256-GCM, chave não exportável no Android Keystore; autopreenchimento pelo GeckoView.
- Conta Google do aparelho pelo seletor de contas do Android (sem permissões extras).
- **Painel de segurança** (toque no cadeado ou Menu): tráfego ao vivo, rastreadores por empresa, cookies explicados, dados guardados, scripts e extensões em execução, raio-x de segurança do site, consultas OSINT e utilitários. Ver [Painel de segurança](#painel-de-segurança).
- Proteções ligadas por padrão: bloqueio rigoroso de rastreadores, cookies isolados por site, proteção contra fingerprinting, limpeza de links e Global Privacy Control. Opcionais: só HTTPS e DNS criptografado.
- Extensões do catálogo da Mozilla, com permissões em português antes de instalar. Bloqueio de anúncios: instale o uBlock Origin em Painel → Extensões.

### Importação do Chrome e conta Google

Não existe API para ler o Chrome Sync fora do Google Chrome: o Google fechou o acesso em março de 2021
([Chromium Blog](https://blog.chromium.org/2021/01/limiting-private-api-availability-in.html)). A
[Data Portability API](https://developers.google.com/data-portability/user-guide/scopes) exporta favoritos e
histórico do Chrome, mas só atende contas da UE, Reino Unido e Suíça
([lista](https://support.google.com/accounts/answer/14452558)), exige verificação com auditoria CASA para escopos
restritos e não exporta senhas. Por isso a importação é por arquivo:

| Arquivo | Origem | O que traz |
| --- | --- | --- |
| `.zip` | [Google Takeout](https://takeout.google.com), só "Chrome" | favoritos + histórico |
| `.html` | Chrome → Gerenciador de favoritos → Exportar | favoritos |
| `.csv` | Gerenciador de Senhas do Google → Exportar | senhas |

O formato é detectado pelo conteúdo, não pela extensão. Só URLs http/https entram (bookmarklets `javascript:`
são descartados). Senhas ficam cifradas com AES-256-GCM, chave não exportável no Android Keystore, origem como AAD.
O banco fica fora do backup. O GeckoView preenche sozinho quando há um único login para o domínio.

A conta Google é escolhida no seletor de contas do Android (`AccountManager.newChooseAccountIntent`): sem permissão,
sem projeto no Google Cloud, o app só recebe o e-mail. O login nos serviços do Google acontece na web e persiste nos
cookies do perfil do Gecko. Sign in with Google (Credential Manager) não foi usado: exige client ID OAuth e SHA-1 da
chave de assinatura registrados no Google Cloud, e o ID token só tem utilidade com um backend.

### Painel de segurança

É uma WebExtension embutida (`engine/gecko/src/main/assets/extensions/monitor`). O coletor usa `webRequest`, `cookies` e um
script de sondagem que conta o uso de APIs sensíveis (canvas, WebGL, câmera…).

- **Nada sai do aparelho.** O tráfego fica só na memória e some ao fechar a aba. Senhas e tokens aparecem mascarados até você pedir.
- A exceção são as consultas de "Investigar" e "Sua senha já vazou?": só rodam ao toque, e a tela diz qual serviço recebe o quê.
- O conteúdo dos sites entra na tela sempre como texto; páginas web não conseguem enviar comandos ao painel.
- **Chrome Web Store não funciona no Android:** o Gecko só aceita pacotes assinados pela Mozilla. Colar o link da loja do Google procura a extensão equivalente no catálogo da Mozilla.
- Mudou algo em `monitor/`? Suba `version` no `manifest.json`: o Gecko só atualiza a extensão embutida quando a versão muda.

`shared/` é igual nas branches `android` e `windows`; `bridge.js` e `store.js` são de cada plataforma. Testes:
`node --test panel-tests/core.test.mjs` e, com Playwright, `node panel-tests/shoot.mjs /tmp/painel`.

## Tecnologias

| Camada | Tecnologia |
| --- | --- |
| Linguagem / UI | Kotlin 2.5, Jetpack Compose, Material 3 |
| Motor | GeckoView 162 (`org.mozilla.geckoview`) |
| Dados | Room (SQLite) + Android Keystore (AES-GCM) |
| Build | Gradle (AGP 9.5), convention plugins em `build-logic`, R8 |
| Qualidade | Spotless/ktlint, detekt, Konsist (regras de arquitetura) |
| CI | GitHub Actions: lint, testes JVM, fumaça do GeckoView em emulador API 35, pré-release com APK |

Versões fixadas em `gradle/libs.versions.toml`. SDK: `minSdk 26`, `compileSdk 37.2`, `targetSdk 37`.

## Como Rodar

### Instalar o APK

1. Baixe o APK mais recente em [Releases](https://github.com/gzimbra/search-master/releases) (arquivos `agora-build-*-arm64-v8a*.apk`).
2. No Android, permita "Instalar apps desconhecidos" para o navegador/gerenciador de arquivos usado.
3. Abra o APK e instale.

Requisitos: Android 8.0+ (API 26), processador **arm64-v8a** (praticamente todo aparelho dos últimos anos).

APK com sufixo `-debugsigned` é assinado com chave de debug: instala normalmente, mas não pode ser publicado na Play Store e não atualiza por cima de um APK assinado com outra chave (desinstale antes).

### Compilar

Requisitos: JDK 17+ (CI usa 21), Android SDK com `platforms;android-37.2`.

```sh
git clone -b android https://github.com/gzimbra/search-master.git
cd search-master
./gradlew spotlessCheck detekt                         # formatação + análise estática
./gradlew testDebugUnitTest :architecture-tests:test   # testes JVM
./gradlew :app:assembleRelease                         # APK arm64-v8a com R8 -> app/build/outputs/apk/release/
./gradlew :engine:gecko:connectedDebugAndroidTest      # fumaça em aparelho/emulador
```

Push na branch `android` (ou execução manual do workflow `CI`) gera um pré-release com o APK em [Releases](https://github.com/gzimbra/search-master/releases). Em PR, adicione a label `apk` para gerar o APK. A label `screenshots` (workflow `Screenshots`) captura telas reais no emulador.

### Assinatura de release

Sem secrets o APK release é assinado com a chave de debug: instala para teste, mas não serve para publicar (o artefato do CI ganha o sufixo `-debugsigned`). Para assinar de verdade, crie em *Settings → Secrets and variables → Actions*:

| Secret | Conteúdo |
| --- | --- |
| `SM_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `SM_KEYSTORE_PASSWORD` | senha do keystore |
| `SM_KEY_ALIAS` | alias da chave |
| `SM_KEY_PASSWORD` | senha da chave |

Localmente, exporte `SM_KEYSTORE_FILE` (caminho do `.jks`) e as outras três variáveis.

### Atualização do GeckoView

O Dependabot checa `maven.mozilla.org` diariamente e abre PR isolado (grupo `geckoview`). O CI roda o teste de fumaça do motor em emulador API 35. Firefox lança a cada 2 semanas: PR de GeckoView parado é vulnerabilidade aberta.

## Licença

Distribuído sob a licença [GPL-3.0](LICENSE), compatível com o uBlock Origin, que será distribuído dentro do APK.

---

<div align="center">
  <sub>Desenvolvido por <a href="https://github.com/GZimbra">GZimbra</a></sub>
</div>
