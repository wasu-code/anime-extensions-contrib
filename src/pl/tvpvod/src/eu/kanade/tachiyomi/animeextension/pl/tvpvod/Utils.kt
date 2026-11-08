package eu.kanade.tachiyomi.animeextension.pl.tvpvod

private val HEADING_REGEX = Regex("<h([1-6])>(.*?)</h\\1>", RegexOption.IGNORE_CASE)
private val BOLD_REGEX = Regex("<(b|strong)>(.*?)</\\1>", RegexOption.IGNORE_CASE)
private val ITALIC_REGEX = Regex("<(i|em)>(.*?)</\\1>", RegexOption.IGNORE_CASE)
private val LINK_REGEX = Regex("<a\\s+href=['\"](.*?)['\"]>(.*?)</a>", RegexOption.IGNORE_CASE)
private val PARAGRAPH_REGEX = Regex("<p>(.*?)</p>", RegexOption.IGNORE_CASE)
private val BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val TAG_REGEX = Regex("<.*?>")

fun htmlToMarkdown(html: String?): String? {
    if (html == null) return null
    var md = html

    md = HEADING_REGEX.replace(md) { "\n" + "#".repeat(it.groupValues[1].toInt()) + " " + it.groupValues[2] + "\n" }
    md = BOLD_REGEX.replace(md) { "**${it.groupValues[2]}**" }
    md = ITALIC_REGEX.replace(md) { "*${it.groupValues[2]}*" }
    md = LINK_REGEX.replace(md) { "[${it.groupValues[2]}](${it.groupValues[1]})" }
    md = PARAGRAPH_REGEX.replace(md) { "\n${it.groupValues[1]}\n" }
    md = BR_REGEX.replace(md, "  \n")
    md = TAG_REGEX.replace(md, "") // Remove any remaining tags

    return md
}
