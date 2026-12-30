package com.byang.bidmart

/** A share activity exposed by the installed WeChat package for ACTION_SEND. */
data class WeChatShareActivity(
    val packageName: String,
    val className: String,
    val label: String,
)

/**
 * WeChat exposes several ACTION_SEND activities (send to friend, timeline,
 * favourites, ...). Prefer the friend/chat entry and never accidentally pick
 * Timeline or Favourites for a PDF.
 */
object WeChatSharePolicy {
    private val excluded = listOf(
        "朋友圈", "收藏", "我的电脑", "闪传", "传到", "传输", "QQ", "空间", "卡包", "表情", "钱包",
        "timeline", "time line", "favorite", "favourite", "fav", "qzone", "flash", "wallet", "mycomputer", "addfavorite",
    )
    private val friendLabels = listOf(
        "发送给朋友", "发送给好友", "发给朋友", "发给好友", "发送给", "发给", "朋友", "好友", "聊天",
        "send to friend", "send to", "friend", "chat",
    )
    private val friendClasses = listOf(
        "sharetofriend", "sharetochat", "sharefile", "shareimgui", "sendtofriend", "jumpactivity", "sendto", "shareto", "chat",
    )

    fun isExcluded(label: String, className: String): Boolean {
        val haystack = "$label $className".lowercase()
        return excluded.any { haystack.contains(it) }
    }

    fun score(label: String, className: String): Int {
        if (isExcluded(label, className)) return 0
        val lowerLabel = label.lowercase()
        val lowerClass = className.lowercase()
        var score = 1
        if (friendLabels.any { lowerLabel.contains(it) }) score += 20
        if (friendClasses.any { lowerClass.contains(it) }) score += 10
        if (lowerClass.contains("shareimgui")) score += 5
        return score
    }

    fun choose(candidates: List<WeChatShareActivity>): WeChatShareActivity? =
        candidates
            .map { it to score(it.label, it.className) }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
}
