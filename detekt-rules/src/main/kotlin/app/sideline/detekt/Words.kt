package app.sideline.detekt

// A word of a camelCase or SCREAMING_CASE name: capitals before a capital or the end, a word in lower case with or
// without a capital first, or digits.
private val WORD = Regex("[A-Z]+(?![a-z])|[A-Z]?[a-z]+|[0-9]+")

/** The words of a camelCase or SCREAMING_CASE name: `cacheDir` gives `cache` and `Dir`, `BUFFER_SIZE` gives `BUFFER` and `SIZE`. */
internal fun String.words(): List<String> = WORD.findAll(this).map { word -> word.value }.toList()
