package io.shellify.app.domain.model

/** Outcome of checking an address the user typed or pasted. */
sealed interface WebLinkResult {
    /** [url] is a complete http or https URL. */
    data class Valid(val url: String) : WebLinkResult

    /** The input names a scheme other than http and https, such as `javascript:` or `file:`. */
    data object UnsupportedScheme : WebLinkResult

    data object Invalid : WebLinkResult
}
