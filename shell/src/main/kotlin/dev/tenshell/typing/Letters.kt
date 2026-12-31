package dev.tenshell.typing

/** The accents for a long-pressed letter and the symbols on the Sym page. */
object Accents {
    private val every = mapOf('a' to "àáâãäåæ", 'c' to "ç©", 'd' to "ð", 'e' to "éèêë", 'i' to "ìíîï", 'n' to "ñ", 'o' to "òóôõöœø", 'p' to "¶", 'r' to "®", 's' to "§ß", 't' to "þ™", 'u' to "ùúûü", 'y' to "ýÿ")
    private val own = mapOf(
        "fr" to mapOf('a' to "àâæáäã", 'e' to "éèêë", 'i' to "îïìí", 'o' to "ôœòóõö", 'u' to "ùûüú", 'y' to "ÿý"),
        "de" to mapOf('a' to "äàáâã", 'o' to "öòóôõ", 's' to "ß§", 'u' to "üùúû"),
        "es" to mapOf('a' to "áàâãä", 'e' to "éèêë", 'i' to "íìîï", 'o' to "óòôõö", 'u' to "úüùû"),
    )
    /** Lowercase accents for a lowercase letter and capitals for a capital. */
    fun of(c: Char, language: String): List<String> {
        val them = (own[language]?.get(c.lowercaseChar()) ?: every[c.lowercaseChar()] ?: "").map { it.toString() }
        return if (c.isUpperCase()) them.map { if (it == "ß" || it == "ÿ") if (it == "ß") "ß" else "Ÿ" else it.uppercase() } else them
    }
    /** At most seven per row. With two rows, the first is shorter so its cells are wider. */
    fun rows(n: Int): IntArray { if (n == 0) return IntArray(0); val rows = (n + 6) / 7; val wide = (n + rows - 1) / rows; return IntArray(rows) { if (it == 0) wide - (rows * wide - n) else wide } }
}

object Symbols {
    /** Three rows of ten: the letter keys, Backspace and Enter. The first key of the last row turns the page. */
    val rows = listOf("qwertyuiop", "asdfghjkl\b", "\tzxcvbnm$\n")
    private val pages = listOf(mapOf('$' to "$").plus(pairs("qwertyuiop", "~`{}[]<>^%", "asdfghjkl", "=÷±•\\|&“”", "zxcvbnm", "¥€£¿¡«»")),
        mapOf('$' to "$").plus(pairs("qwertyuiop", "#123()_-+@", "asdfghjkl", "*456/:;'\"", "zxcvbnm", "789?!,."))) + listOf(
        "😀 😃 😄 😁 😆 😅 😂 🤣 😊 🙂 😉 😍 😘 😗 😋 😜 😝 😎 🤓 🤩 🥳 🥰 😇 🤗 🤔 🤭 😏",
        "😐 😑 😶 🙄 😬 😴 😪 😌 😔 😕 🙁 😟 😢 😭 😤 😠 😡 🤬 😱 😨 😰 😥 😳 🥺 😵 🤯 🤒",
        "👍 👎 👌 ✌️ 🤞 🤙 👋 👏 🙏 💪 👊 ✊ 🤝 🙌 👀 🧠 🔥 ✨ 💯 ❤️ 🧡 💛 💚 💙 💜 💔 🖤",
        "🎉 🎂 🎁 🎈 ⭐ ☀️ 🌙 ☁️ ☔ ❄️ ☕ 🍺 🍷 🍕 🍔 🍜 🍎 🐶 🐱 🚗 ✈️ 🏠 📱 💻 📷 🎵 ⏰",
    ).map { p -> val all = p.split(' '); "qwertyuiopasdfghjklzxcvbnm$".withIndex().associate { (n, c) -> c to all[n] } }
    /** Two symbol pages, then emoji. */
    val count = pages.size
    fun of(page: Int, key: Char): String? = pages[page - 1][key]
    private fun pairs(vararg s: String) = buildMap { for (i in s.indices step 2) for ((n, c) in s[i].withIndex()) put(c, s[i + 1][n].toString()) }
}
