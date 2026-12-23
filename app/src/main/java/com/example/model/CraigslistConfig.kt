package com.example.model

import java.util.Locale

data class CraigslistSection(
    val code: String,
    val label: String
)

object CraigslistConfig {
    const val PREFS_NAME = "user_profile_prefs"
    const val SYNC_INTERVAL_MINUTES = 33L
    const val SEEN_RETENTION_DAYS = 30L
    const val MAX_CONCURRENT_REQUESTS = 4

    // SharedPreferences keys for background monitoring
    const val KEY_BACKGROUND_SYNC_ENABLED = "backgroundSyncEnabled"
    const val KEY_HAS_SEEDED_SEEN_GIGS = "hasSeededSeenGigs"
    const val KEY_LAST_SYNC_MILLIS = "lastBackgroundSyncMillis"
    const val KEY_LAST_FRESH_COUNT = "lastBackgroundFreshCount"
    const val KEY_LAST_SYNC_STATUS = "lastBackgroundStatus"
    const val KEY_IGNORE_CAPITALIZED_TITLES = "ignoreCapitalizedTitles"
    const val KEY_HAS_REQUESTED_NOTIF_PERMISSION = "hasRequestedNotificationPermission"

    val sections: List<CraigslistSection> = listOf(
        CraigslistSection("sof", "Programmer Develop"),
        CraigslistSection("web", "Web Design"),
        CraigslistSection("cpg", "Computer Gig")
    )

    val cityEntries: List<Pair<String, String>> = listOf(
        "sfbay" to "San Francisco Bay Area",
        "newyork" to "New York City",
        "losangeles" to "Los Angeles",
        "seattle" to "Seattle",
        "chicago" to "Chicago",
        "austin" to "Austin",
        "boston" to "Boston",
        "denver" to "Denver",
        "portland" to "Portland",
        "miami" to "Miami",
        "fresno" to "Fresno",
        "sandiego" to "San Diego",
        "sacramento" to "Sacramento",
        "phoenix" to "Phoenix",
        "dallas" to "Dallas",
        "atlanta" to "Atlanta",
        "houston" to "Houston",
        "philadelphia" to "Philadelphia",
        "washingtondc" to "Washington DC",
        "lasvegas" to "Las Vegas",
        "orlando" to "Orlando",
        "minneapolis" to "Minneapolis",
        "detroit" to "Detroit",
        "tampa" to "Tampa",
        "pittsburgh" to "Pittsburgh",
        "charlotte" to "Charlotte",
        "nashville" to "Nashville",
        "saltlakecity" to "Salt Lake City",
        "raleigh" to "Raleigh",
        "columbus" to "Columbus",
        "stlouis" to "St. Louis",
        "baltimore" to "Baltimore",
        "kansascity" to "Kansas City",
        "sanantonio" to "San Antonio",
        "indianapolis" to "Indianapolis",
        "cleveland" to "Cleveland",
        "cincinnati" to "Cincinnati",
        "milwaukee" to "Milwaukee",
        "jacksonville" to "Jacksonville",
        "oklahomacity" to "Oklahoma City"
    )

    val targetCities: List<String> = cityEntries.map { it.first }

    private val cityNameMap: Map<String, String> = cityEntries.toMap()

    fun getCityDisplayName(city: String): String {
        val key = city.trim().lowercase(Locale.ROOT)
        return cityNameMap[key] ?: city.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
        }
    }

    fun getSectionLabel(categoryCode: String): String {
        return sections.find { it.code.equals(categoryCode, ignoreCase = true) }?.label
            ?: categoryCode.uppercase(Locale.ROOT)
    }

    fun getPostalForCity(city: String): String {
        return when (city.trim().lowercase(Locale.ROOT)) {
            "sfbay" -> "94102"
            "newyork" -> "10001"
            "losangeles" -> "90001"
            "seattle" -> "98101"
            "chicago" -> "60601"
            "austin" -> "78701"
            "boston" -> "02108"
            "denver" -> "80202"
            "portland" -> "97201"
            "miami" -> "33101"
            "fresno" -> "93728"
            "sandiego" -> "92101"
            "sacramento" -> "95814"
            "phoenix" -> "85001"
            "dallas" -> "75201"
            "atlanta" -> "30301"
            "houston" -> "77002"
            "philadelphia" -> "19107"
            "washingtondc" -> "20001"
            "lasvegas" -> "89101"
            "orlando" -> "32801"
            "minneapolis" -> "55401"
            "detroit" -> "48201"
            "tampa" -> "33602"
            "pittsburgh" -> "15219"
            "charlotte" -> "28202"
            "nashville" -> "37201"
            "saltlakecity" -> "84101"
            "raleigh" -> "27601"
            "columbus" -> "43215"
            "stlouis" -> "63101"
            "baltimore" -> "21201"
            "kansascity" -> "64101"
            "sanantonio" -> "78201"
            "indianapolis" -> "46201"
            "cleveland" -> "44101"
            "cincinnati" -> "45201"
            "milwaukee" -> "53201"
            "jacksonville" -> "32201"
            "oklahomacity" -> "73101"
            else -> "94102"
        }
    }

    private val whitespaceRegex = Regex("\\s+")
    private val leadingNonAlphaRegex = Regex("^[^a-zA-Z]+")
    private val conjunctionsAndPrepositions = setOf(
        "and", "or", "but", "for", "nor", "so", "yet",
        "a", "an", "the",
        "in", "to", "of", "at", "by", "with", "on", "from", "about", "as"
    )

    fun isTitleCaseExceptConjunctions(title: String): Boolean {
        val words = title.trim().split(whitespaceRegex).filter { it.isNotEmpty() }
        if (words.isEmpty()) return false

        var checkedNonConjunctionCount = 0
        for (word in words) {
            val cleanWord = word.replace(leadingNonAlphaRegex, "")
            if (cleanWord.isEmpty()) continue

            val lowerWord = cleanWord.lowercase(Locale.ROOT)
            if (conjunctionsAndPrepositions.contains(lowerWord)) {
                continue
            }

            if (cleanWord[0].isLowerCase()) {
                return false
            }
            checkedNonConjunctionCount++
        }

        return checkedNonConjunctionCount > 0
    }
}
