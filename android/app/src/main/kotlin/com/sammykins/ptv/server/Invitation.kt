package com.sammykins.ptv.server

/** Lets one phone join the server at [host], once. */
data class Invitation(
    val host: String,
    val code: String,
) {
    companion object {
        private const val HOST = "([A-Za-z0-9.-]+(?::[0-9]+)?)"
        private const val CODE = "([A-Za-z0-9-]+)"
        private val LINK = Regex("(?:https://)?$HOST/join#$CODE")
        private val OPENED = Regex("ptv://$HOST/join\\?code=$CODE")

        /** Reads the link that a server gives, or the one that its page opens the app with. */
        fun of(link: String): Invitation? =
            link.trim().let { LINK.matchEntire(it) ?: OPENED.matchEntire(it) }?.destructured?.let { (host, code) -> Invitation(host.lowercase(), code) }
    }
}
