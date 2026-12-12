# Search Master

Navegador Android em Kotlin + Jetpack Compose sobre GeckoView, com foco em customização, segurança e bloqueio de anúncios (uBlock Origin embutido).

Plano técnico: https://claude.ai/artifact/HaBrhyTLLS2y87rey8vbEr

## Estado

Fase 1 (esqueleto + CI). O app abre `https://example.com` numa aba GeckoView, com barra de endereço, voltar/avançar/recarregar e uma tela de configurações vazia.

## Módulos

```
build-logic/convention   plugins de convenção (android app/lib, compose, jvm, detekt)
app                      Application, MainActivity, wiring
core/common              dispatchers
core/designsystem        tema Material 3
engine/api               BrowserEngine, EngineSession, EngineViewRenderer, ContentBlocker
engine/gecko             implementação GeckoView (único módulo com a dependência)
engine/adblock           uBlock Origin built-in (Fase 3)
feature/browser          tela principal, barra de endereço
feature/tabs             TabManager
feature/settings         configurações
architecture-tests       Konsist: feature/core não importam GeckoView
```

Regra: só `engine:gecko` e `engine:adblock` importam `org.mozilla.geckoview`. Quebra de API do Gecko fica contida num módulo. `:architecture-tests` falha o build se a regra for violada.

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
