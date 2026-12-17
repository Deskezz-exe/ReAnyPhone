package io.github.deskezz_exe.reanyphone.update

/** Version numbers of the form `1.2.3` or `1.2.3-rc.4`, as the app, npm and GitHub releases use them. */
object Versions {

    /**
     * The app's versionCode for [name], or null if it is not a version of the app. Must give the same as
     * `versionCodeOf` in app/build.gradle.kts.
     */
    fun appCode(name: String): Int? {
        val match = APP.matchEntire(name.removePrefix("v")) ?: return null
        val (major, minor, patch, stage, number) = match.destructured
        if (minor.toInt() >= 100 || patch.toInt() >= 100) return null
        val stageCode = when (stage) {
            "" -> 999
            else -> number.toInt().takeIf { it in 1..299 }?.plus(STAGES.getValue(stage)) ?: return null
        }
        return major.toInt() * 10_000_000 + minor.toInt() * 100_000 + patch.toInt() * 1_000 + stageCode
    }

    /** Orders versions the way semantic versioning does: a pre-release comes before its release. */
    fun compare(a: String, b: String): Int {
        val (aMain, aPre) = split(a)
        val (bMain, bPre) = split(b)
        for (i in 0 until maxOf(aMain.size, bMain.size)) {
            val c = aMain.getOrElse(i) { 0 }.compareTo(bMain.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        if (aPre == null || bPre == null) return (if (aPre == null) 1 else 0) - (if (bPre == null) 1 else 0)
        for (i in 0 until maxOf(aPre.size, bPre.size)) {
            val x = aPre.getOrNull(i) ?: return -1
            val y = bPre.getOrNull(i) ?: return 1
            val xn = x.toLongOrNull()
            val yn = y.toLongOrNull()
            val c = when {
                xn != null && yn != null -> xn.compareTo(yn)
                xn != null -> -1
                yn != null -> 1
                else -> x.compareTo(y)
            }
            if (c != 0) return c
        }
        return 0
    }

    fun isNewer(candidate: String, current: String) = compare(candidate, current) > 0

    private fun split(version: String): Pair<List<Long>, List<String>?> {
        val clean = version.trim().removePrefix("v").substringBefore('+')
        val main = clean.substringBefore('-').split('.').map { it.toLongOrNull() ?: 0 }
        val pre = clean.substringAfter('-', "").takeIf { it.isNotEmpty() }?.split('.')
        return main to pre
    }

    private val APP = Regex("""(\d+)\.(\d+)\.(\d+)(?:-(alpha|beta|rc)\.(\d+))?""")
    private val STAGES = mapOf("alpha" to 0, "beta" to 300, "rc" to 600)
}
