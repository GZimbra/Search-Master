# Search Master

Navegador Android em Kotlin + Jetpack Compose sobre GeckoView, com foco em customização, segurança e bloqueio de anúncios (uBlock Origin embutido).

Plano técnico: https://claude.ai/artifact/HaBrhyTLLS2y87rey8vbEr

## Estado

Fase 1 (esqueleto + CI) + importação de dados do Chrome. Busca padrão: Google.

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

## Build

Requisitos: JDK 17+ (CI usa 21), Android SDK com `platforms;android-37.2`.

```sh
./gradlew spotlessCheck detekt                         # formatação + análise estática
./gradlew testDebugUnitTest :architecture-tests:test   # testes JVM
./gradlew :app:assembleRelease                         # APK arm64-v8a com R8
./gradlew :engine:gecko:connectedDebugAndroidTest      # fumaça em aparelho/emulador
```

Versões fixadas em `gradle/libs.versions.toml`.

## Assinatura de release

Sem secrets o APK release é assinado com a chave de debug: instala para teste, mas não serve para publicar (o artefato do CI ganha o sufixo `-debugsigned`). Para assinar de verdade, crie em *Settings → Secrets and variables → Actions*:

| Secret | Conteúdo |
| --- | --- |
| `SM_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `SM_KEYSTORE_PASSWORD` | senha do keystore |
| `SM_KEY_ALIAS` | alias da chave |
| `SM_KEY_PASSWORD` | senha da chave |

Localmente, exporte `SM_KEYSTORE_FILE` (caminho do `.jks`) e as outras três variáveis.

## Atualização do GeckoView

O Dependabot checa `maven.mozilla.org` diariamente e abre PR isolado (grupo `geckoview`). O CI roda o teste de fumaça do motor em emulador API 35. Firefox lança a cada 2 semanas: PR de GeckoView parado é vulnerabilidade aberta.

## Licença

GPL-3.0. Compatível com o uBlock Origin (GPL-3.0), que será distribuído dentro do APK.
