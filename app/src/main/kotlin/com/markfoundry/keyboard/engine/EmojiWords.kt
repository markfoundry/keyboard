package com.markfoundry.keyboard.engine

/**
 * The words that suggest an emoji while typing. Words that are simply an emoji's name ("pizza", "rocket", a country)
 * come from the emoji data itself; this list adds the everyday words that are not names ("love", "thanks", "lol"), and
 * the list of words never to suggest for. Names are the emoji's own, lower case, and are checked against the shipped
 * data by a test, so a renamed emoji cannot silently drop out.
 */
object EmojiWords {
    /** Word to the name of the emoji it suggests. Beats the name rules. */
    val CURATED: Map<String, String> = mapOf(
        "love" to "red heart", "luv" to "red heart", "heart" to "red heart", "crush" to "smiling face with heart-eyes",
        "cute" to "smiling face with heart-eyes", "happy" to "smiling face with smiling eyes", "smile" to "smiling face with smiling eyes",
        "blush" to "smiling face with smiling eyes", "glad" to "smiling face with smiling eyes", "sad" to "crying face",
        "cry" to "loudly crying face", "sob" to "loudly crying face", "lol" to "face with tears of joy",
        "haha" to "face with tears of joy", "hahaha" to "face with tears of joy", "laugh" to "face with tears of joy",
        "laughing" to "face with tears of joy", "funny" to "face with tears of joy", "lmao" to "rolling on the floor laughing",
        "rofl" to "rolling on the floor laughing", "thanks" to "folded hands", "thank" to "folded hands", "thx" to "folded hands",
        "please" to "folded hands", "pray" to "folded hands", "prayer" to "folded hands", "blessed" to "folded hands",
        "congrats" to "party popper", "congratulations" to "party popper", "yay" to "party popper", "celebrate" to "party popper",
        "party" to "partying face", "birthday" to "birthday cake", "bday" to "birthday cake", "hello" to "waving hand",
        "hi" to "waving hand", "hey" to "waving hand", "bye" to "waving hand", "goodbye" to "waving hand", "wave" to "waving hand",
        "cool" to "smiling face with sunglasses", "yes" to "thumbs up", "yeah" to "thumbs up", "yep" to "thumbs up",
        "great" to "thumbs up", "good" to "thumbs up", "nice" to "thumbs up", "agree" to "thumbs up", "like" to "thumbs up",
        "ok" to "ok hand", "okay" to "ok hand", "perfect" to "ok hand", "fire" to "fire", "lit" to "fire", "hot" to "fire",
        "angry" to "angry face", "mad" to "angry face", "furious" to "face with symbols on mouth", "kiss" to "face blowing a kiss",
        "xoxo" to "face blowing a kiss", "hug" to "smiling face with open hands", "hugs" to "smiling face with open hands",
        "wow" to "face with open mouth", "omg" to "face screaming in fear", "scared" to "face screaming in fear",
        "fear" to "face screaming in fear", "sleep" to "sleeping face", "tired" to "sleepy face", "sick" to "face with thermometer",
        "ill" to "face with thermometer", "sorry" to "pensive face", "crazy" to "zany face", "silly" to "zany face",
        "wink" to "winking face", "think" to "thinking face", "thinking" to "thinking face", "hmm" to "thinking face",
        "hmmm" to "thinking face", "shrug" to "person shrugging", "beg" to "pleading face", "poop" to "pile of poo",
        "burger" to "hamburger", "fries" to "french fries", "donut" to "doughnut", "icecream" to "ice cream",
        "coffee" to "hot beverage", "tea" to "teacup without handle", "beer" to "beer mug", "wine" to "wine glass",
        "cheers" to "clinking glasses", "champagne" to "bottle with popping cork", "dog" to "dog face", "puppy" to "dog face",
        "cat" to "cat face", "kitten" to "cat face", "money" to "money bag", "cash" to "money bag", "rich" to "money bag",
        "phone" to "mobile phone", "call" to "mobile phone", "car" to "automobile", "drive" to "automobile", "home" to "house",
        "house" to "house", "sun" to "sun", "sunny" to "sun", "rain" to "cloud with rain", "rainy" to "cloud with rain",
        "snow" to "snowflake", "moon" to "crescent moon", "star" to "star", "music" to "musical note", "song" to "musical note",
        "gift" to "wrapped gift", "present" to "wrapped gift", "book" to "open book", "read" to "open book",
        "work" to "briefcase", "office" to "briefcase", "game" to "video game", "gaming" to "video game", "win" to "trophy",
        "winner" to "trophy", "champion" to "trophy", "luck" to "four leaf clover", "lucky" to "four leaf clover",
        "launch" to "rocket", "100" to "hundred points", "look" to "eyes", "watching" to "eyes", "clap" to "clapping hands",
        "applause" to "clapping hands", "bravo" to "clapping hands", "strong" to "flexed biceps", "gym" to "flexed biceps",
        "muscle" to "flexed biceps", "idea" to "light bulb", "deal" to "handshake", "halloween" to "jack-o-lantern",
        "christmas" to "christmas tree", "diwali" to "diya lamp", "computer" to "laptop", "laptop" to "laptop",
        "flight" to "airplane", "travel" to "airplane", "plane" to "airplane", "bike" to "bicycle", "beach" to "beach with umbrella",
        "tree" to "palm tree", "oops" to "face with hand over mouth", "secret" to "shushing face", "quiet" to "shushing face",
        "sparkle" to "sparkles", "magic" to "sparkles", "swords" to "crossed swords", "smart" to "nerd face", "nerd" to "nerd face",
    )

    /** Names with these words are never suggested by name: buttons and arrows are everyday words ("back", "new", "top"). */
    val NOISY_NAME_PARTS = listOf("button", "arrow", "keycap")

    /** Words that are an emoji's name but also plain English, where a suggestion would only get in the way. */
    val STOP: Set<String> = setOf(
        "person", "child", "hole", "seat", "link", "label", "gear", "thread", "mate", "sake", "cook", "judge", "guard", "fly",
        "seal", "ram", "ewe", "mage", "wheel", "station", "construction", "cooking", "ledger", "hook", "lying", "shaking",
        "saluting", "distorted", "disguised", "persevering", "melting", "cracking", "neutral", "hushed", "wind", "student",
        "teacher", "farmer", "mechanic", "scientist", "technologist", "singer", "artist", "pilot", "judge", "pick", "chad",
        "jersey", "sark", "niue", "guinea", "niger", "wing", "rosette", "microbe", "alembic", "amphora", "clamp", "pager",
        "abacus", "trackball", "dna", "shield", "bubbles", "package", "receipt", "scroll", "coin", "note",
    )
}
