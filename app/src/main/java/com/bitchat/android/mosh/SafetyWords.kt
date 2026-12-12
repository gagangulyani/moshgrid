package com.bitchat.android.mosh

import java.security.MessageDigest

/**
 * The 6 safety words for me and a friend (1.6). Both phones show the same words: they come from both
 * phones' encryption keys, sorted. Same words means nobody is pretending to be them; read them out in
 * person or on a call. Words, not hex: people compare words.
 */
object SafetyWords {
    /** Both keys of each person: messages and Alerts over the internet go to the internet key, so it must be checked too (1.8.1). */
    fun of(myNoiseKeyHex: String, myNostrHex: String, theirNoiseKeyHex: String, theirNostrHex: String): List<String> {
        val keys = listOf("$myNoiseKeyHex:$myNostrHex".lowercase(), "$theirNoiseKeyHex:$theirNostrHex".lowercase()).sorted()
        val digest = MessageDigest.getInstance("SHA-256").digest(("moshgrid-safety-words-2|" + keys[0] + "|" + keys[1]).toByteArray())
        return (0 until 6).map { WORDS[digest[it].toInt() and 0xFF] }
    }

    val WORDS: List<String> = listOf(
            "apple", "arrow", "ball", "band", "bank", "barn", "beach", "bean", "bear", "bell", "belt", "bench", "berry", "bike", "bird", "blade",
            "blanket", "boat", "bone", "book", "boot", "bottle", "bowl", "box", "brain", "bread", "brick", "bridge", "brush", "bulb", "bus", "button",
            "cabin", "cable", "cake", "camel", "camera", "candle", "canoe", "cap", "card", "carpet", "carrot", "cart", "castle", "cat", "chain", "chair",
            "cheese", "cherry", "chess", "chicken", "chip", "circle", "city", "clock", "cloud", "coat", "coconut", "coffee", "coin", "comet", "cookie", "corn",
            "cotton", "cow", "crab", "crane", "crown", "cup", "daisy", "dance", "deer", "desk", "diamond", "dice", "dog", "doll", "dolphin", "donkey",
            "door", "dragon", "drum", "duck", "eagle", "earth", "egg", "engine", "eye", "fan", "farm", "feather", "fence", "field", "finger", "fire",
            "fish", "flag", "flame", "flower", "flute", "fog", "forest", "fork", "fox", "frog", "garden", "gate", "ghost", "gift", "glass", "globe",
            "glove", "goat", "gold", "grape", "grass", "guitar", "hammer", "hand", "harbor", "hat", "hawk", "heart", "helmet", "hill", "honey", "hook",
            "horse", "house", "ice", "island", "jacket", "jam", "jar", "jewel", "juice", "kettle", "key", "king", "kite", "kitten", "knife", "ladder",
            "lake", "lamp", "leaf", "lemon", "letter", "lion", "lizard", "lock", "lotus", "mango", "map", "market", "mask", "meadow", "melon", "mirror",
            "monkey", "moon", "mountain", "mouse", "mug", "nest", "net", "night", "nose", "oak", "ocean", "olive", "onion", "orange", "owl", "paint",
            "palace", "panda", "paper", "parrot", "peach", "pearl", "pencil", "pepper", "piano", "pig", "pillow", "pine", "pizza", "planet", "plate", "pond",
            "pony", "potato", "pumpkin", "puzzle", "queen", "quilt", "rabbit", "radio", "rain", "rainbow", "river", "road", "robot", "rocket", "rope", "rose",
            "ruby", "sail", "salt", "sand", "scarf", "school", "seal", "shark", "sheep", "shell", "ship", "shoe", "silver", "sky", "snail", "snake",
            "snow", "sock", "sofa", "spoon", "star", "stone", "storm", "sugar", "sun", "swan", "table", "tiger", "tomato", "tooth", "tower", "train",
            "tree", "truck", "tulip", "turtle", "umbrella", "valley", "violin", "wagon", "wall", "watch", "whale", "wheel", "window", "wing", "wolf", "zebra",
    )
}
