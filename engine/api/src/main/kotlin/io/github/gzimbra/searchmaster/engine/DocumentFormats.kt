package io.github.gzimbra.searchmaster.engine

/**
 * Documentos que o motor não exibe sozinho e o app converte numa página local (visualizador em
 * assets/docviewer): Word, PowerPoint, OpenDocument texto e Markdown. Os formatos binários antigos
 * (.doc/.ppt) também passam por aqui para mostrar uma mensagem em vez de virar download mudo.
 */
object DocumentFormats {
    private val extensions = setOf(
        "docx", "docm", "dotx", "dotm",
        "pptx", "pptm", "ppsx", "ppsm", "potx", "potm",
        "odt", "ott",
        "md", "markdown", "mdown", "mkd", "mkdn", "mdwn", "rmd",
        "doc", "ppt", "pps"
    )

    private val mimeTypes = setOf(
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
        "application/vnd.ms-word.document.macroenabled.12",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
        "application/vnd.openxmlformats-officedocument.presentationml.template",
        "application/vnd.ms-powerpoint.presentation.macroenabled.12",
        "application/vnd.oasis.opendocument.text",
        "application/msword",
        "application/vnd.ms-powerpoint",
        "text/markdown",
        "text/x-markdown"
    )

    /** Tipos para o seletor "Abrir arquivo" e para o intent-filter. */
    val openableMimeTypes: List<String> = mimeTypes.toList()

    /** Pelo tipo MIME ou, se ele for genérico (octet-stream, text/plain, zip), pela extensão do nome. */
    fun isDocument(mimeType: String?, fileName: String?): Boolean {
        val type = mimeType?.let(DownloadNames::baseType)
        if (type != null && type in mimeTypes) return true
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return ext in extensions
    }
}
