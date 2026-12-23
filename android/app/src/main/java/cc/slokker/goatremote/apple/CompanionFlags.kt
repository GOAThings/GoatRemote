package cc.slokker.goatremote.apple

/** What an Apple TV says about itself when it announces the remote (_companion-link, "rpFl"). The same as on the iPhone. */
object CompanionFlags {
    /**
     * Set when Settings → AirPlay and Apple Home → Allow Access only lets in the Apple TV's own home. Seen by pyatv: 0x627B6
     * with that setting, 0x36782 and 0x367A2 on Apple TVs that let anyone on the network pair.
     */
    private const val HOME_ONLY = 0x04L

    /** It takes no new devices, so it would show no PIN. */
    fun closed(rpFl: String?): Boolean {
        val flags = rpFl?.lowercase()?.takeIf { it.startsWith("0x") }?.drop(2)?.toLongOrNull(16) ?: return false
        return flags and HOME_ONLY != 0L
    }
}
