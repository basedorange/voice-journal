package app.voicejournal.data

/**
 * The Feelings Wheel the app uses: 7 core feelings, each with its own middle ring
 * (4 to 9 feelings), and 2 to 5 outer feelings for every middle one. Transcribed
 * from the wheel image, in its clockwise order, plus everyday words the printed
 * wheel lacks (calm, irritated, tense…) added at the end of the group they fit.
 */
class Feeling(val name: String, val children: List<Feeling> = emptyList())

private fun f(name: String, vararg outer: String) = Feeling(name, outer.map { Feeling(it) })

object FeelingWheel {
    /** Core feelings, ordered left to right across the fan (the wheel read clockwise from Happy). */
    val core: List<Feeling> = listOf(
        Feeling("Happy", listOf(
            f("Optimistic", "Inspired", "Hopeful"),
            f("Trusting", "Intimate", "Sensitive"),
            f("Peaceful", "Thankful", "Loving", "Calm", "Relaxed"),
            f("Powerful", "Creative", "Courageous"),
            f("Accepted", "Valued", "Respected"),
            f("Proud", "Confident", "Successful"),
            f("Interested", "Inquisitive", "Curious", "Focused"),
            f("Content", "Joyful", "Free", "Satisfied"),
            f("Playful", "Cheeky", "Aroused"),
        )),
        Feeling("Surprised", listOf(
            f("Excited", "Energetic", "Eager"),
            f("Amazed", "Awe", "Astonished"),
            f("Confused", "Perplexed", "Disillusioned", "Unsure"),
            f("Startled", "Dismayed", "Shocked"),
        )),
        Feeling("Bad", listOf(
            f("Tired", "Unfocussed", "Sleepy", "Drained", "Burnt out"),
            f("Stressed", "Out of control", "Overwhelmed", "Frazzled"),
            f("Busy", "Rushed", "Pressured"),
            f("Bored", "Apathetic", "Indifferent", "Unmotivated"),
        )),
        Feeling("Fearful", listOf(
            f("Scared", "Helpless", "Frightened"),
            f("Anxious", "Overwhelmed", "Worried", "Tense", "Restless"),
            f("Insecure", "Inadequate", "Inferior", "Self-conscious"),
            f("Weak", "Worthless", "Insignificant"),
            f("Rejected", "Excluded", "Persecuted"),
            f("Threatened", "Nervous", "Exposed"),
        )),
        Feeling("Angry", listOf(
            f("Let down", "Betrayed", "Resentful"),
            f("Humiliated", "Disrespected", "Ridiculed"),
            f("Bitter", "Indignant", "Violated"),
            f("Mad", "Furious", "Jealous"),
            f("Aggressive", "Provoked", "Hostile"),
            f("Frustrated", "Infuriated", "Annoyed", "Irritated", "Impatient"),
            f("Distant", "Withdrawn", "Numb"),
            f("Critical", "Skeptical", "Dismissive"),
        )),
        Feeling("Disgusted", listOf(
            f("Disapproving", "Judgmental", "Embarrassed"),
            f("Disappointed", "Appalled", "Revolted"),
            f("Awful", "Nauseated", "Detestable"),
            f("Repelled", "Horrified", "Hesitant"),
        )),
        Feeling("Sad", listOf(
            f("Hurt", "Embarrassed", "Disappointed"),
            f("Depressed", "Inferior", "Empty", "Hopeless"),
            f("Guilty", "Remorseful", "Ashamed"),
            f("Despair", "Powerless", "Grief"),
            f("Vulnerable", "Fragile", "Victimized"),
            f("Lonely", "Abandoned", "Isolated", "Left out", "Nostalgic"),
        )),
    )

    /** Wheel colours by core feeling (ARGB), matching the printed wheel. */
    val colors: Map<String, Long> = mapOf(
        "Happy" to 0xFFFCF07A,
        "Surprised" to 0xFFB79FD6,
        "Bad" to 0xFF8ED6AA,
        "Fearful" to 0xFFFFD47F,
        "Angry" to 0xFFFF8C8C,
        "Disgusted" to 0xFFA7A7A7,
        "Sad" to 0xFF8FB6E0,
    )

    /** A typed word mapped onto the wheel, if it's on it: (core, middle, outer). */
    fun locate(word: String): Triple<String, String?, String?>? {
        val w = word.trim().lowercase()
        if (w.isEmpty()) return null
        core.forEach { c ->
            if (c.name.lowercase() == w) return Triple(c.name, null, null)
        }
        core.forEach { c -> c.children.forEach { m ->
            if (m.name.lowercase() == w) return Triple(c.name, m.name, null)
        } }
        core.forEach { c -> c.children.forEach { m -> m.children.forEach { o ->
            if (o.name.lowercase() == w) return Triple(c.name, m.name, o.name)
        } } }
        return null
    }
}
