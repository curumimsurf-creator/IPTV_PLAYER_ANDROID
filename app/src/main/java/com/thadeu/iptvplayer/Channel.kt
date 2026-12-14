package com.thadeu.iptvplayer

import android.content.Context
import java.io.BufferedReader

data class Channel(
    val name: String,
    val url: String,
    val groups: List<String>,
    val logo: String?
)

object M3uParser {
    private val attrRegex = Regex("([\\w-]+)=\"([^\"]*)\"")

    fun parse(reader: BufferedReader): List<Channel> {
        val out = ArrayList<Channel>()
        var name: String? = null
        var group = ""
        var logo: String? = null

        for (raw in reader.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXTINF")) {
                val attrs = attrRegex.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
                val lastQuote = line.lastIndexOf('"')
                val comma = line.indexOf(',', if (lastQuote >= 0) lastQuote else 0)
                name = if (comma >= 0) line.substring(comma + 1).trim() else null
                group = attrs["group-title"] ?: ""
                logo = attrs["tvg-logo"]
            } else if (line.isEmpty() || line.startsWith("#")) {
                continue
            } else {
                val groups = group.split(';').map { it.trim() }.filter { it.isNotEmpty() }
                out.add(
                    Channel(
                        name = name?.takeIf { it.isNotBlank() } ?: line,
                        url = line,
                        groups = if (groups.isEmpty()) listOf("Undefined") else groups,
                        logo = logo
                    )
                )
                name = null
                group = ""
                logo = null
            }
        }
        return out
    }
}

class FavoritesStore(context: Context) {
    private val prefs = context.getSharedPreferences("iptv", Context.MODE_PRIVATE)
    private val set = HashSet<String>(prefs.getStringSet("favs", emptySet()) ?: emptySet())

    fun contains(url: String) = url in set

    fun toggle(url: String): Boolean {
        if (!set.remove(url)) set.add(url)
        prefs.edit().putStringSet("favs", HashSet(set)).apply()
        return url in set
    }
}
