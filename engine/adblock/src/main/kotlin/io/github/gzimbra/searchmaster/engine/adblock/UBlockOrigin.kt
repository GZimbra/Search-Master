package io.github.gzimbra.searchmaster.engine.adblock

/**
 * Fase 3: XPI do uBlock Origin empacotado em assets/extensions/ubo/ e instalado com
 * WebExtensionController.installBuiltIn. Aqui só ficam as constantes do contrato.
 */
object UBlockOrigin {
    const val EXTENSION_ID = "uBlock0@raymondhill.net"
    const val BUILT_IN_LOCATION = "resource://android/assets/extensions/ubo/"
}
