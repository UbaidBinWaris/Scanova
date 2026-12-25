package app.scanova.feature.auth

/** What a typed recovery code must look like, so a slip is caught before the server is asked. */
internal object RecoveryCodes {
    private const val LENGTH = 20
    private const val GROUP = 4
    private val SEPARATORS = Regex("[\\s\\-\u2013\u2014_.]")
    private val SYMBOLS = Regex("[0-9A-Za-z]+")

    /**
     * True for 20 letters and digits. Spaces, dashes and case do not matter, and the
     * server reads letters that look like digits as those digits.
     */
    fun isComplete(typed: String): Boolean {
        val code = typed.replace(SEPARATORS, "")
        return code.length == LENGTH && SYMBOLS.matches(code)
    }

    /** The groups a code is shown in, e.g. `7KQ2`, `M9XD`. */
    fun groups(code: String): List<String> = code.replace(SEPARATORS, "").chunked(GROUP)
}
