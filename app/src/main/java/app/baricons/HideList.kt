package app.baricons

/** Edits SystemUI's `icon_blacklist` value without disturbing entries this app doesn't manage. */
object HideList {
    /** What SystemUI hides when the setting has never been written. Writing the setting replaces it. */
    private val systemDefault = listOf("rotate", "headset")

    fun parse(value: String?): List<String> =
        value?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: systemDefault

    /** The new setting value, or null to delete the setting because it matches the default again. */
    fun with(value: String?, slot: String, hidden: Boolean): String? {
        val slots = parse(value) - slot + if (hidden) listOf(slot) else emptyList()
        return if (slots.toSet() == systemDefault.toSet()) null else slots.joinToString(",")
    }
}
