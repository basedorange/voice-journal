package app.voicejournal.transcribe

import app.voicejournal.data.Repository
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Suggests up to 3 tags (up to 5 for a long entry) for an entry. Uses Gemini Nano on the phone when it's ready
 * (Google doesn't offer it on every Pixel; the 10a isn't supported), else a scored
 * keyword match against the person's own tags and a built-in list of journal topics.
 *
 * The keyword match favours saying nothing over saying something wrong: a topic needs
 * enough evidence for the entry's length, ambiguous words ("plan", "run", "bed") only
 * count a little, and idioms like "work out" or "ran out" are ignored.
 */
object TagSuggester {

    suspend fun suggest(text: String, existing: List<String>, alreadyOnEntry: Set<String>): List<String> {
        if (text.isBlank()) return emptyList()
        val fromModel = runCatching { withTimeoutOrNull(20_000) { askNano(text, existing) } }.getOrNull().orEmpty()
        return (fromModel + matchKeywords(text, existing))
            .mapNotNull(Repository::normalizeTag)
            .filter { it !in alreadyOnEntry }
            .distinct()
            .take(5)
    }

    /** A topic and the words that point to it. Strong words are unambiguous; weak ones aren't. */
    private class Topic(val tag: String, val strong: List<String>, val weak: List<String> = emptyList())

    private const val STRONG = 3
    private const val WEAK = 1

    /**
     * Built-in topics, most significant first: when an entry touches more topics than
     * fit, the ones higher in this list win. A word also matches its common endings ("stress" catches
     * "stressed", "stressful"); one ending in "~" matches any word starting with it
     * ("frustrat~" catches "frustrating"). Multi-word phrases match as written.
     */
    private val topics = listOf(
        Topic("relationship",
            strong = listOf("girlfriend", "boyfriend", "wife", "husband", "fiance", "fiancé", "fiancee", "dating",
                "date night", "marriage", "breakup", "break up", "broke up", "breaking up", "relationship", "compatible",
                "compatibility", "my ex", "dating app", "situationship"),
            weak = listOf("partner", "romantic", "anniversary", "ex", "love life")),
        Topic("mental health",
            strong = listOf("therapy", "therapist", "counselling", "counseling", "counsellor", "counselor", "depress~",
                "mental health", "psychiatrist", "psychologist"),
            weak = listOf("session")),
        Topic("work",
            strong = listOf("job", "boss", "office", "coworker", "co-worker", "colleague", "deadline", "career", "client",
                "workplace", "at work", "my manager", "promotion", "payroll", "work day", "workday", "jobs", "job search",
                "job hunt~", "interview", "applied to", "applying to", "application", "recruiter", "hiring", "resume",
                "cover letter", "job offer", "linkedin"),
            weak = listOf("work", "meeting", "project", "shift", "email", "role", "position", "salary", "company")),
        Topic("family",
            strong = listOf("family", "families", "mum", "mom", "dad", "mother", "father", "parents", "brother", "sister",
                "grandma", "grandpa", "grandmother", "grandfather", "nan", "aunt", "uncle", "cousin", "nephew", "niece",
                "my son", "my daughter", "in-law~"),
            weak = listOf("kids", "child", "children", "son", "daughter")),
        Topic("health",
            strong = listOf("doctor", "sick", "illness", "headache", "migraine", "injury", "injured", "medication", "meds",
                "hospital", "symptom", "flu", "fever", "surgery", "physio", "dentist", "covid"),
            weak = listOf("pain", "appointment", "health", "nausea")),
        Topic("anxiety",
            strong = listOf("anxious", "anxiety", "panic attack", "nervous"),
            weak = listOf("worry", "worried", "worrying", "scared", "fear", "panic", "on edge")),
        Topic("stress",
            strong = listOf("stress", "overwhelm~", "burnout", "burnt out", "burned out"),
            weak = listOf("pressure", "frustrat~", "too much")),
        Topic("sleep",
            strong = listOf("sleep", "slept", "sleeping", "asleep", "insomnia", "nap", "napped", "napping", "nightmare"),
            weak = listOf("tired", "exhausted", "woke up", "bed", "bedtime")),
        Topic("friends",
            strong = listOf("friend", "friendship", "hang out", "hung out", "hanging out", "catch up with", "caught up with", "mates"),
            weak = listOf("party", "parties")),
        Topic("study",
            strong = listOf("exam", "lecture", "university", "homework", "assignment", "studying", "studied", "semester",
                "professor", "tutor", "revision", "essay", "dissertation"),
            weak = listOf("study", "class", "school", "course", "uni", "college")),
        Topic("money",
            strong = listOf("money", "rent", "budget", "debt", "savings", "salary", "bills", "paycheck", "mortgage",
                "bank account", "afford", "credit card"),
            weak = listOf("pay", "paid", "spent", "spend", "bought", "cost", "expensive", "bank")),
        Topic("travel",
            strong = listOf("travel~", "trip", "flight", "vacation", "holiday", "airport", "hotel", "road trip", "passport", "abroad"),
            weak = listOf("beach", "tourist", "sightseeing", "visit", "visited", "drove up", "went up", "going up")),
        Topic("exercise",
            strong = listOf("gym", "workout", "exercise", "exercising", "yoga", "swim~", "cycling",
                "jog~", "pilates", "went for a run", "went running", "personal trainer", "weights"),
            weak = listOf("run", "running", "ran", "walk", "training", "bike", "working out", "stretch")),
        Topic("outdoors",
            strong = listOf("went for a walk", "went on a walk", "go for a walk", "hike", "hiking", "nature", "trail",
                "meadow~", "woods", "forest", "lake", "mountain", "camping"),
            weak = listOf("walk", "walked", "park", "outside", "sunshine", "fresh air", "garden")),
        Topic("food",
            strong = listOf("dinner", "lunch", "breakfast", "brunch", "restaurant", "cooked", "cooking", "recipe", "meal", "baked", "baking"),
            weak = listOf("ate", "eating", "food", "coffee", "snack", "takeaway", "takeout", "soup", "pasta", "salad")),
        Topic("home",
            strong = listOf("chores", "landlord", "apartment", "moving house", "housework", "laundry", "vacuum~", "renovat~"),
            weak = listOf("house", "clean~", "garden", "tidy", "tidied", "dishes")),
        Topic("creativity",
            strong = listOf("guitar", "piano", "painting", "drawing", "artwork", "songwriting", "sketch~", "poem", "poetry",
                "my novel", "my art", "photography"),
            weak = listOf("music", "song", "writing", "wrote", "drew", "photo")),
        Topic("pets",
            strong = listOf("dog", "cat", "puppy", "kitten", "my pet"),
            weak = listOf("vet", "pet", "walked the")),
        Topic("goals",
            strong = listOf("goal", "resolution", "habit"),
            weak = listOf("plan", "progress", "motivat~", "achieve", "focus")),
        Topic("gratitude",
            strong = listOf("grateful", "thankful", "gratitude", "blessed"),
            weak = listOf("appreciate", "lucky")),
        Topic("weekend",
            strong = listOf("weekend"),
            weak = listOf("saturday", "sunday")),
    )

    /** Phrases whose words would otherwise point to the wrong topic ("it'll work out", "ran out of milk"). */
    private val idioms = Regex(
        "\\b(" + listOf(
            "work(s|ed)? out", "run(s|ning)? (out|into|late|low)", "ran (out|into|late|low)", "make(s)? sense",
            "pay(ing)? attention", "paid attention", "move(d)? on", "moving on", "on my plan", "in plan",
            "doesn'?t work", "didn'?t work", "won'?t work", "does work", "it works", "worth it", "at least",
            "dog tired", "sick of", "sick and tired", "cost me", "cat got", "high school musical",
        ).joinToString("|") + ")\\b"
    )

    private val patterns = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private fun pattern(word: String): Regex = patterns.getOrPut(word) {
        if (word.endsWith("~")) Regex("\\b" + Regex.escape(word.dropLast(1)))
        else Regex("\\b" + Regex.escape(word) + "(s|es|ed|d|ing|ful|ness|ly)?\\b")
    }

    private fun prepare(text: String): String =
        text.lowercase().replace('\u2019', '\'').replace(idioms, " ")

    /**
     * The evidence a tag needs: one unambiguous word, or several loose ones. This stays
     * the same for long entries, because a long entry usually covers several real topics.
     */
    private const val NEED = STRONG

    private fun maxTags(words: Int): Int = when {
        words > 300 -> 5
        words > 150 -> 4
        else -> 3
    }

    /** Scored keyword suggestions, best first, only those with enough evidence. */
    fun matchKeywords(text: String, existing: List<String>): List<String> {
        val lower = prepare(text)
        val words = lower.split(Regex("\\s+")).count { it.isNotBlank() }
        val scores = mutableMapOf<String, Int>()
        for (t in topics) {
            val s = t.strong.sumOf { pattern(it).findAll(lower).count() } * STRONG +
                t.weak.sumOf { pattern(it).findAll(lower).count() } * WEAK
            if (s > 0) scores[t.tag] = s
        }
        // The person's own tags count as strong words, but a tag that is also a
        // built-in topic is scored by that topic's word list instead.
        val builtIn = topics.map { it.tag }.toSet()
        for (tag in existing) {
            if (tag in builtIn || tag.length < 3) continue
            val n = Regex("\\b" + Regex.escape(tag) + "(s|es)?\\b").findAll(lower).count()
            if (n > 0) scores[tag] = maxOf(scores[tag] ?: 0, n * STRONG)
        }
        // Every topic that passes is really there, so rank by significance rather than
        // by how often it's mentioned: the person's own tags first, then the topic order.
        // A long entry covers more ground, so it can carry more tags.
        val rank = (existing.filter { it !in builtIn } + topics.map { it.tag }).withIndex().associate { it.value to it.index }
        return scores.filter { it.value >= NEED }.keys
            .sortedBy { rank[it] ?: Int.MAX_VALUE }
            .take(maxTags(words))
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
