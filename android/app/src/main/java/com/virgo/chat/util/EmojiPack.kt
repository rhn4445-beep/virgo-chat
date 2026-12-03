package com.virgo.chat.util

data class EmojiCategory(
    val icon: String,
    val title: String,
    val emojis: List<String>
)

object EmojiPack {
    private fun rangeEmojis(startCode: Int, endCode: Int): List<String> {
        val list = ArrayList<String>(endCode - startCode + 1)
        for (cp in startCode..endCode) {
            if (Character.isValidCodePoint(cp)) {
                list.add(String(Character.toChars(cp)))
            }
        }
        return list
    }

    val categories: List<EmojiCategory> = listOf(
        EmojiCategory(
            icon = "😀",
            title = "Smileys & Emotion",
            emojis = (rangeEmojis(0x1F600, 0x1F64F) +
                listOf("🫠", "🫢", "🫣", "🫡", "🫥", "🫤", "🥹", "🤩", "🤪", "🤨", "🤬", "🤮", "🤧", "🥵", "🥶", "🥴", "🥳", "🥸", "🥺", "🥱", "🤡", "👻", "💀", "☠️", "💩", "🤖", "👽", "👾") +
                rangeEmojis(0x1F910, 0x1F92F) +
                rangeEmojis(0x1F970, 0x1F97A)).distinct()
        ),
        EmojiCategory(
            icon = "❤️",
            title = "Hearts & Gestures",
            emojis = (listOf(
                "❤️", "🩷", "🧡", "💛", "💚", "💙", "🩵", "💜", "🤎", "🖤", "🩶", "🤍",
                "💔", "❤️‍🔥", "❤️‍🩹", "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝", "💟", "💋", "🫶"
            ) + rangeEmojis(0x1F446, 0x1F450) +
                listOf("👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏", "✌️", "🤞", "🫰", "🤟", "🤘", "🤙", "🫵", "✍️", "🙏", "🤝", "💪", "🦾", "🙌", "👏", "🫂", "👀")).distinct()
        ),
        EmojiCategory(
            icon = "🐶",
            title = "Animals & Nature",
            emojis = (rangeEmojis(0x1F400, 0x1F43E) +
                rangeEmojis(0x1F980, 0x1F9AE) +
                rangeEmojis(0x1F330, 0x1F344) +
                listOf("☀️", "🌤️", "⛅", "🌧️", "⛈️", "🌈", "⭐", "🌟", "✨", "⚡", "🔥", "💧", "🌊", "🌙", "🌍", "❄️")).distinct()
        ),
        EmojiCategory(
            icon = "🍕",
            title = "Food & Drink",
            emojis = (rangeEmojis(0x1F345, 0x1F37F) +
                rangeEmojis(0x1F950, 0x1F96F) +
                rangeEmojis(0x1FAD0, 0x1FAD9)).distinct()
        ),
        EmojiCategory(
            icon = "🎉",
            title = "Activities",
            emojis = (rangeEmojis(0x1F380, 0x1F393) +
                rangeEmojis(0x1F3A0, 0x1F3C4) +
                rangeEmojis(0x1F3C6, 0x1F3CA) +
                listOf("⚽", "🏀", "🏈", "⚾", "🎾", "🏐", "🏉", "🏏", "🏓", "🏸", "🥊", "🎯", "🎳", "🎮", "🕹️", "🎲", "🧩", "♟️", "🪩", "💯")).distinct()
        ),
        EmojiCategory(
            icon = "🚀",
            title = "Travel & Places",
            emojis = (rangeEmojis(0x1F680, 0x1F6A4) +
                rangeEmojis(0x1F3E0, 0x1F3F0) +
                listOf("✈️", "🛸", "⛵", "🛵", "🏍️", "🚲", "🚗", "🚕", "🚙", "🚌", "🏎️", "🚓", "🚑", "🚒", "🚂", "🗼", "🗽", "🕌", "🏖️", "🏝️", "🏔️")).distinct()
        ),
        EmojiCategory(
            icon = "💡",
            title = "Objects",
            emojis = (rangeEmojis(0x1F4A1, 0x1F4FC) +
                listOf("📱", "💻", "⌨️", "🖥️", "📷", "📸", "📹", "🎥", "📞", "☎️", "📺", "📻", "⏰", "⏱️", "🔋", "💡", "🔦", "💰", "💵", "💳", "💎", "🔑", "🔒", "🔓", "🔔", "🔕", "📌", "📍", "✏️", "📝", "📚")).distinct()
        ),
        EmojiCategory(
            icon = "💯",
            title = "Symbols",
            emojis = listOf(
                "💯", "✅", "❌", "⭕", "❗", "❓", "‼️", "⁉️", "⚠️", "🚫", "🔞", "♻️",
                "✳️", "✴️", "❇️", "✨", "💫", "💥", "💢", "💦", "💨", "🕳️", "💬", "💭",
                "♠️", "♥️", "♦️", "♣️", "🔴", "🟠", "🟡", "🟢", "🔵", "🟣", "⚫", "⚪",
                "🔶", "🔷", "🔺", "🔻", "♾️", "💲", "©️", "®️", "™️", "🔝", "🔙", "🔜"
            )
        )
    )

    val allEmojis: List<String> by lazy {
        categories.flatMap { it.emojis }.distinct()
    }

    private val keywordTags: Map<String, String> = mapOf(
        "😀" to "smile happy grin face",
        "😃" to "smile happy joy",
        "😄" to "smile happy laugh",
        "😁" to "grin teeth smile",
        "😆" to "laugh haha xd",
        "😅" to "sweat laugh nervous",
        "🤣" to "rofl laugh lol haha",
        "😂" to "cry laugh lol haha funny",
        "🙂" to "smile slight",
        "🙃" to "upside down silly",
        "😉" to "wink flirt",
        "😊" to "blush smile cute",
        "😇" to "angel halo innocent",
        "🥰" to "love hearts adorable",
        "😍" to "heart eyes love crush",
        "🤩" to "star wow excited",
        "😘" to "kiss love",
        "😋" to "yum tongue food",
        "😜" to "wink tongue crazy",
        "🤗" to "hug warm",
        "🤔" to "think hmm question",
        "🫡" to "salute yes sir",
        "😏" to "smirk",
        "😔" to "sad down",
        "😴" to "sleep zzz tired night",
        "🥳" to "party celebrate birthday",
        "😎" to "cool sunglasses swag",
        "🥺" to "pleading puppy eyes sorry",
        "😢" to "cry sad tear",
        "😭" to "sob cry loud",
        "😡" to "angry mad red",
        "🤬" to "angry swear mad",
        "😱" to "shock scream omg",
        "💀" to "skull dead rip",
        "👻" to "ghost boo",
        "💩" to "poop",
        "❤️" to "red heart love",
        "🩷" to "pink heart love",
        "🧡" to "orange heart",
        "💛" to "yellow heart",
        "💚" to "green heart",
        "💙" to "blue heart",
        "💜" to "purple heart",
        "🖤" to "black heart",
        "🤍" to "white heart",
        "💔" to "broken heart sad",
        "💖" to "sparkle heart love",
        "🫶" to "heart hands love",
        "👍" to "thumbs up ok yes like",
        "👎" to "thumbs down no dislike",
        "👏" to "clap bravo",
        "🙌" to "hands celebrate yay",
        "🤝" to "handshake deal",
        "🙏" to "pray namaste please sorry thanks",
        "💪" to "muscle strong gym",
        "✌️" to "peace victory",
        "🤞" to "fingers crossed luck",
        "👋" to "wave hi hello bye",
        "👌" to "ok nice",
        "👀" to "eyes look watch",
        "🐶" to "dog puppy pet",
        "🐱" to "cat kitty pet",
        "🦁" to "lion king",
        "🐼" to "panda cute",
        "🦋" to "butterfly",
        "🌹" to "rose flower love",
        "🌸" to "flower blossom",
        "☀️" to "sun morning sunny",
        "🌈" to "rainbow",
        "⭐" to "star",
        "✨" to "sparkle shine magic",
        "⚡" to "lightning fast thunder",
        "🔥" to "fire lit hot flame",
        "🌙" to "moon night",
        "☕" to "coffee tea chai",
        "🍵" to "tea chai green",
        "🍺" to "beer drink",
        "🍔" to "burger food",
        "🍟" to "fries food",
        "🍕" to "pizza food",
        "🍰" to "cake sweet dessert",
        "🎂" to "birthday cake party",
        "🍫" to "chocolate sweet",
        "🎉" to "party confetti celebrate",
        "🎈" to "balloon party",
        "🎁" to "gift present birthday",
        "🏆" to "trophy win champion",
        "⚽" to "football soccer",
        "🏏" to "cricket sport",
        "🎮" to "game controller play",
        "💯" to "100 percent perfect",
        "🚗" to "car drive",
        "✈️" to "plane flight travel",
        "🚀" to "rocket launch space",
        "🏠" to "home house",
        "📱" to "phone mobile",
        "💻" to "laptop computer",
        "📞" to "call phone",
        "💰" to "money cash rich",
        "🔒" to "lock private",
        "📌" to "pin",
        "✅" to "check done yes"
    )

    fun search(query: String): List<String> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return allEmojis
        val matched = mutableListOf<String>()
        for (cat in categories) {
            val catMatch = cat.title.lowercase().contains(q)
            for (em in cat.emojis) {
                val tags = keywordTags[em].orEmpty()
                if (catMatch || tags.contains(q) || em == q) {
                    matched.add(em)
                }
            }
        }
        return matched.distinct()
    }
}
