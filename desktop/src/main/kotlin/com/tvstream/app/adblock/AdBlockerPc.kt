package com.tvstream.app.adblock

/** Version PC du bloqueur (même liste de domaines que l'app Android, fichier adblock_hosts.txt). */
object AdBlocker {
    private val hosts: Set<String> by lazy {
        (AdBlocker::class.java.getResourceAsStream("/adblock_hosts.txt")?.bufferedReader()?.readLines() ?: emptyList())
            .map { it.substringBefore('#').trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    }

    fun hostList(): List<String> = hosts.toList()

    fun isBlockedHost(host: String?): Boolean {
        if (host == null) return false
        var h = host.lowercase()
        while (true) {
            if (h in hosts) return true
            val i = h.indexOf('.')
            if (i < 0 || i == h.lastIndexOf('.')) return h in hosts
            h = h.substring(i + 1)
        }
    }
}
