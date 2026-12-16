# Search Master — Android

Navegador para Android em Kotlin + Jetpack Compose sobre **GeckoView** (motor do Firefox), com visual preto/vermelho/branco, importação de dados do Chrome e bloqueio de anúncios.

> Este repositório tem duas branches: **`android`** (esta) e **[`windows`](https://github.com/gzimbra/search-master/tree/windows)** (versão desktop em C# + WPF + WebView2).

## Funcionalidades

- Barra de endereço com sugestões de busca (Google) e histórico; busca padrão Google.
- Página inicial com logo, atalhos e imagem de fundo escolhida da galeria do aparelho.
- Abas em grade com miniatura da página e transição animada; doca inferior com ações rápidas.
- Biblioteca: favoritos por pasta e histórico.
- Importação do Chrome: favoritos, histórico e senhas (ver [Dados do Chrome](#dados-do-chrome-e-conta-google)).
- Senhas cifradas com AES-256-GCM, chave não exportável no Android Keystore; autopreenchimento pelo GeckoView.
- Conta Google do aparelho pelo seletor de contas do Android (sem permissões extras).
- Bloqueio de anúncios: uBlock Origin embutido — **em andamento** (módulo `engine:adblock`, Fase 3).

## Instalar

1. Baixe o APK mais recente em [Releases](https://github.com/gzimbra/search-master/releases) (arquivos `searchmaster-build-*-arm64-v8a*.apk`).
2. No Android, permita "Instalar apps desconhecidos" para o navegador/gerenciador de arquivos usado.
3. Abra o APK e instale.

Requisitos: Android 8.0+ (API 26), processador **arm64-v8a** (praticamente todo aparelho dos últimos anos).

APK com sufixo `-debugsigned` é assinado com chave de debug: instala normalmente, mas não pode ser publicado na Play Store e não atualiza por cima de um APK assinado com outra chave (desinstale antes).

## Stack

| Camada | Tecnologia |
| --- | --- |
| Linguagem / UI | Kotlin 2.5, Jetpack Compose, Material 3 |
| Motor | GeckoView 162 (`org.mozilla.geckoview`) |
| Dados | Room (SQLite) + Android Keystore (AES-GCM) |
| Build | Gradle (AGP 9.5), convention plugins em `build-logic`, R8 |
| Qualidade | Spotless/ktlint, detekt, Konsist (regras de arquitetura) |
| CI | GitHub Actions: lint, testes JVM, fumaça do GeckoView em emulador API 35, pré-release com APK |

Versões fixadas em `gradle/libs.versions.toml`. SDK: `minSdk 26`, `compileSdk 37.2`, `targetSdk 37`.

## Módulos

```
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

## Compilar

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


## Dados do Chrome e conta Google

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

### Atualização do GeckoView

O Dependabot checa `maven.mozilla.org` diariamente e abre PR isolado (grupo `geckoview`). O CI roda o teste de fumaça do motor em emulador API 35. Firefox lança a cada 2 semanas: PR de GeckoView parado é vulnerabilidade aberta.


## Licença

GPL-3.0. Compatível com o uBlock Origin (GPL-3.0), que será distribuído dentro do APK.
