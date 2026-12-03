package hieu9779.automate.core.domain.model

data class TextSearchOptions(
    val language: String = "latin",
    val caseSensitive: Boolean = false,
    val exactMatch: Boolean = false,
    val ignoreDiacritics: Boolean = false
)
