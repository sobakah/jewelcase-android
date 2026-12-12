package io.github.sobakah.jewelcase.mobile.updates

import org.json.JSONObject

/** A version as the releases' tags have it: `1.4.0`. */
data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version) =
        compareValuesBy(this, other, Version::major, Version::minor, Version::patch)

    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val FORM = Regex("""(\d{1,4})\.(\d{1,4})\.(\d{1,4})(-debug)?""")

        /** `1.4.0`, or a debug build's `1.4.0-debug`; null for anything else. */
        fun parse(text: String): Version? {
            val (major, minor, patch) = FORM.matchEntire(text)?.destructured ?: return null
            return Version(major.toInt(), minor.toInt(), patch.toInt())
        }
    }
}

/** A release on GitHub with the APK to install. */
data class Release(val version: Version, val notes: String, val apk: Apk) {
    /** [url]: the file in GitHub's API, which also serves private repositories; [sha256] in hex, when GitHub tells it. */
    data class Apk(val url: String, val size: Long, val sha256: String?)

    companion object {
        /** GitHub's JSON of a release; null when it isn't one to install: a draft, a pre-release, no APK. */
        fun parse(json: JSONObject): Release? {
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
            val version = Version.parse(json.optString("tag_name")) ?: return null
            val assets = json.optJSONArray("assets") ?: return null
            val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }
                ?: return null
            val url = apk.optString("url").ifEmpty { return null }
            val size = apk.optLong("size").takeIf { it > 0 } ?: return null
            val sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.substringAfter(':')?.lowercase()
            val notes = if (json.isNull("body")) "" else json.optString("body")
            return Release(version, plainNotes(notes), Apk(url, size, sha256))
        }

        private val EMPHASIS = Regex("""(\*{1,2})(\S(?:.*?\S)?)\1""")
        private val LINK = Regex("""\[([^]]+)]\([^)]*\)""")

        /**
         * Release notes as plain text (as Jewelcase's `notes_text`): a paragraph or bullet wrapped
         * over several lines is one line again, Markdown's marks are left out.
         */
        fun plainNotes(markdown: String): String {
            val lines = mutableListOf<String>()
            // Whether the next line goes on with the last one (not after a heading or an empty line).
            var open = false
            for (raw in markdown.lines()) {
                val line = raw.trim()
                when {
                    line.isEmpty() -> {
                        if (lines.lastOrNull()?.isNotEmpty() == true) lines += ""
                        open = false
                    }

                    line.startsWith("#") -> {
                        lines += line.trimStart('#').trim()
                        open = false
                    }

                    line.startsWith("- ") || line.startsWith("* ") -> {
                        lines += "• " + line.drop(2).trim()
                        open = true
                    }

                    open -> lines[lines.lastIndex] += " $line"

                    else -> {
                        lines += line
                        open = true
                    }
                }
            }
            return lines.joinToString("\n") {
                it.replace(LINK, "$1").replace(EMPHASIS, "$2").replace("`", "")
            }.trim()
        }
    }
}
