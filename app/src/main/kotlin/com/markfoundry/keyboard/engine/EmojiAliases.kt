package com.markfoundry.keyboard.engine

/**
 * The shortcodes people already know from chat apps (":lol", ":thumbsup", ":tada"), each pointing at an emoji by its
 * name in the shipped data. A shortcode that is already an emoji's own name (":fire", ":eyes") needs no entry here.
 * Written the way it is typed, "_" kept as a space.
 */
internal object EmojiAliases {
    val NAMES: Map<String, String> = mapOf(
        "smile" to "grinning face with smiling eyes",
        "smiley" to "grinning face with big eyes",
        "grinning" to "grinning face",
        "grin" to "beaming face with smiling eyes",
        "laughing" to "grinning squinting face",
        "joy" to "face with tears of joy",
        "lol" to "face with tears of joy",
        "rofl" to "rolling on the floor laughing",
        "wink" to "winking face",
        "blush" to "smiling face with smiling eyes",
        "heart" to "red heart",
        "love" to "smiling face with hearts",
        "heart eyes" to "smiling face with heart-eyes",
        "kiss" to "kiss mark",
        "kissing heart" to "face blowing a kiss",
        "cool" to "smiling face with sunglasses",
        "sunglasses" to "smiling face with sunglasses",
        "thinking" to "thinking face",
        "pleading" to "pleading face",
        "party" to "partying face",
        "sob" to "loudly crying face",
        "cry" to "crying face",
        "sleeping" to "sleeping face",
        "unamused" to "unamused face",
        "thumbsup" to "thumbs up",
        "thumbsdown" to "thumbs down",
        "like" to "thumbs up",
        "ok" to "ok hand",
        "clap" to "clapping hands",
        "pray" to "folded hands",
        "raised hands" to "raising hands",
        "muscle" to "flexed biceps",
        "wave" to "waving hand",
        "100" to "hundred points",
        "tada" to "party popper",
        "sparkle" to "sparkles",
        "bulb" to "light bulb",
        "check" to "check mark button",
        "tick" to "check mark",
        "poop" to "pile of poo",
        "sweat drops" to "sweat droplets",
        "coffee" to "hot beverage",
        "beer" to "beer mug",
        "beers" to "clinking beer mugs",
        "cake" to "birthday cake",
    )
}
