package app.voicejournal.transcribe

import app.voicejournal.data.Repository
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Suggests 2-3 tags for an entry. Uses Gemini Nano on the phone when it's ready,
 * then previously used tags that appear in the text, then a built-in list of
 * common journal topics, so a first entry or a phone without Nano still gets ideas.
 */
object TagSuggester {

    suspend fun suggest(text: String, existing: List<String>, alreadyOnEntry: Set<String>): List<String> {
        if (text.isBlank()) return emptyList()
        val fromModel = runCatching { withTimeoutOrNull(20_000) { askNano(text, existing) } }.getOrNull().orEmpty()
        val fromHistory = matchExisting(text, existing)
        val fromTopics = matchTopics(text)
        return (fromModel + fromHistory + fromTopics)
            .mapNotNull(Repository::normalizeTag)
            .filter { it !in alreadyOnEntry }
            .distinct()
            .take(3)
    }

    /** Previously used tags whose words appear in the text, most-mentioned first. */
    fun matchExisting(text: String, existing: List<String>): List<String> {
        val lower = text.lowercase()
        return existing
            .map { tag -> tag to Regex("\\b" + Regex.escape(tag) + "s?\\b").findAll(lower).count() }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    /**
     * Common journal topics and the words that point to them. A word also matches
     * its common endings ("stress" catches "stressed", "stressful"); one ending in
     * "~" matches any word starting with it ("frustrat~" catches "frustrating").
     */
    private val topics: List<Pair<String, List<String>>> = listOf(
        "work" to listOf("work", "job", "boss", "office", "meeting", "colleague", "coworker", "deadline", "project", "career", "client", "shift"),
        "family" to listOf("family", "mum", "mom", "dad", "mother", "father", "parent", "brother", "sister", "son", "daughter", "kids", "child", "grandma", "grandpa", "aunt", "uncle", "cousin"),
        "relationship" to listOf("partner", "girlfriend", "boyfriend", "wife", "husband", "dating", "marriage", "romance", "breakup"),
        "friends" to listOf("friend", "hang out", "hung out", "catch up", "caught up", "party"),
        "health" to listOf("doctor", "sick", "ill", "pain", "headache", "injury", "medication", "meds", "hospital", "symptom", "appointment"),
        "sleep" to listOf("sleep", "slept", "tired", "insomnia", "nap", "exhausted", "woke up", "bed"),
        "exercise" to listOf("gym", "run", "ran", "workout", "exercise", "walk", "swim", "yoga", "training", "hike", "bike", "cycling", "lift"),
        "food" to listOf("dinner", "lunch", "breakfast", "cook", "meal", "ate", "eating", "restaurant", "coffee", "food"),
        "money" to listOf("money", "pay", "paid", "bill", "rent", "budget", "debt", "savings", "spent", "spend", "bought", "salary", "bank"),
        "stress" to listOf("stress", "overwhelm~", "pressure", "frustrat~", "burnout", "burnt out", "burned out"),
        "anxiety" to listOf("anxious", "anxiety", "worry", "worried", "nervous", "panic", "fear", "scared"),
        "gratitude" to listOf("grateful", "thankful", "gratitude", "appreciate", "blessed", "lucky"),
        "mental health" to listOf("therapy", "therapist", "counsel~", "depress~", "mental health"),
        "study" to listOf("study", "studied", "exam", "class", "lecture", "school", "uni", "university", "assignment", "homework", "course"),
        "travel" to listOf("travel", "trip", "flight", "holiday", "vacation", "airport", "hotel", "beach", "road trip"),
        "home" to listOf("house", "apartment", "flat", "clean", "chores", "move", "moving", "landlord", "garden"),
        "goals" to listOf("goal", "plan", "habit", "resolution", "progress", "achieve", "motivat~"),
        "creativity" to listOf("music", "guitar", "piano", "paint", "draw", "writing", "wrote", "artwork", "song", "photo"),
        "pets" to listOf("dog", "cat", "puppy", "kitten", "pet", "vet"),
        "weekend" to listOf("weekend", "saturday", "sunday"),
    )

    private val patterns = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private fun pattern(word: String): Regex = patterns.getOrPut(word) {
        if (word.endsWith("~")) Regex("\\b" + Regex.escape(word.dropLast(1)))
        else Regex("\\b" + Regex.escape(word) + "(s|es|ed|d|ing|ful|ness|ly)?\\b")
    }

    /** Built-in topics whose words appear in the text, most-mentioned first. */
    fun matchTopics(text: String): List<String> {
        val lower = text.lowercase()
        return topics
            .map { (tag, stems) -> tag to stems.sumOf { pattern(it).findAll(lower).count() } }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private suspend fun askNano(text: String, existing: List<String>): List<String> {
        val model = Generation.getClient()
        try {
            // Only use the model if it's already on the phone; don't start a big download for tags.
            if (model.checkStatus() != FeatureStatus.AVAILABLE) return emptyList()
            val known = if (existing.isEmpty()) "" else
                "Prefer these existing tags when they fit: ${existing.take(40).joinToString(", ")}.\n"
            val prompt = """
                Suggest 3 short topic tags (one or two words each, lowercase) for this personal journal entry.
                $known Reply with only the tags, comma-separated.

                Entry:
                ${text.take(3000)}
            """.trimIndent()
            val response = model.generateContent(prompt)
            val reply = response.candidates.firstOrNull()?.text.orEmpty()
            return reply.split(',', '\n')
                .map { it.trim().trim('.', '-', '*', '#', '"').trim() }
                .filter { it.isNotEmpty() && it.length <= 30 && it.split(' ').size <= 3 }
        } finally {
            model.close()
        }
    }
}
