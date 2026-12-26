package com.guvenliadimlar.app.service

data class FilterCategory(
    val id: String,
    val title: String,
    val description: String,
    val domains: Set<String>
)

/**
 * Pure Kotlin catalog of pre-built DNS blocklist categories.
 */
object WebFilterCatalog {

    const val CAT_SOCIAL_MEDIA = "SOCIAL_MEDIA"
    const val CAT_GAMING = "GAMING"
    const val CAT_VIDEO_SHORTS = "VIDEO_SHORTS"
    const val CAT_GAMBLING = "GAMBLING"

    val CATEGORIES: List<FilterCategory> = listOf(
        FilterCategory(
            id = CAT_SOCIAL_MEDIA,
            title = "📱 Sosyal Medya",
            description = "TikTok, Instagram, Snapchat, X, Facebook, Reddit",
            domains = setOf(
                "tiktok.com", "tiktokv.com", "musical.ly",
                "instagram.com", "cdninstagram.com",
                "snapchat.com", "facebook.com", "fbcdn.net",
                "x.com", "twitter.com", "threads.net", "reddit.com"
            )
        ),
        FilterCategory(
            id = CAT_GAMING,
            title = "🎮 Oyun Siteleri",
            description = "Roblox, Poki, CrazyGames, Miniclip, Friv, Steam",
            domains = setOf(
                "roblox.com", "rbxcdn.com", "poki.com",
                "crazygames.com", "miniclip.com", "friv.com",
                "y8.com", "epicgames.com", "steampowered.com", "itch.io"
            )
        ),
        FilterCategory(
            id = CAT_VIDEO_SHORTS,
            title = "📺 Video & Yayın",
            description = "YouTube, Twitch, Kick, Dailymotion, Vimeo",
            domains = setOf(
                "youtube.com", "youtu.be", "googlevideo.com",
                "twitch.tv", "kick.com", "dailymotion.com", "vimeo.com"
            )
        ),
        FilterCategory(
            id = CAT_GAMBLING,
            title = "🎰 Bahis & Kumar",
            description = "Bahis ve şans oyunu sitelerini engeller",
            domains = setOf(
                "bet365.com", "1xbet.com", "nesine.com",
                "bilyoner.com", "misli.com", "iddaa.com",
                "tuttur.com", "stake.com", "betway.com", "pokerstars.com"
            )
        )
    )

    fun domainsForCategories(categories: Set<String>): Set<String> {
        if (categories.isEmpty()) return emptySet()
        val result = mutableSetOf<String>()
        for (cat in CATEGORIES) {
            if (cat.id in categories) {
                result.addAll(cat.domains)
            }
        }
        return result
    }
}
