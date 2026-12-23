package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.GigRepository
import com.example.model.CraigslistConfig
import com.example.model.CraigslistGig
import com.example.sync.CraigslistSyncScheduler
import com.example.sync.FreshGigAlert
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

sealed class GigsUiState {
    object Idle : GigsUiState()
    object Loading : GigsUiState()
    data class Success(val list: List<CraigslistGig>) : GigsUiState()
    data class Error(val message: String, val attemptedUrl: String) : GigsUiState()
}

data class UserProfile(
    val fullName: String = "",
    val portfolioUrl: String = "",
    val skills: String = "",
    val experience: String = "",
    val craigslistDescription: String = "",
    val craigslistEmail: String = "",
    val craigslistPassword: String = "",
    val ignoreCapitalizedTitles: Boolean = false
)

data class CraigslistCredential(
    val email: String,
    val password: String
)

class GigViewModel(
    private val repository: GigRepository,
    private val sharedPrefs: android.content.SharedPreferences? = null
) : ViewModel() {

    // Craigslist credentials list
    private val _credentials = MutableStateFlow<List<CraigslistCredential>>(emptyList())
    val credentials = _credentials.asStateFlow()

    // Selected city indicator
    private val _selectedCity = MutableStateFlow("all")
    val selectedCity = _selectedCity.asStateFlow()

    // Selected category, defaulting to "sof" (Programmer Develop)
    private val _selectedCategory = MutableStateFlow("sof") 
    val selectedCategory = _selectedCategory.asStateFlow()

    // Query for text searches in title / description
    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    // Core list fetching states
    private val _uiState = MutableStateFlow<GigsUiState>(GigsUiState.Idle)
    val uiState = _uiState.asStateFlow()

    // Reactive Bookmarks from Local DB
    val bookmarks: StateFlow<List<CraigslistGig>> = repository.allBookmarks
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // User profile for pitch auto-generation
    private val _userProfile = MutableStateFlow(UserProfile())
    val userProfile = _userProfile.asStateFlow()

    // Resume states for persistent auto-save
    private val _resumeTitle = MutableStateFlow("")
    val resumeTitle = _resumeTitle.asStateFlow()

    private val _resumeCityCode = MutableStateFlow("")
    val resumeCityCode = _resumeCityCode.asStateFlow()

    private val _resumeNeighborhood = MutableStateFlow("")
    val resumeNeighborhood = _resumeNeighborhood.asStateFlow()

    private val _resumePostalCode = MutableStateFlow("")
    val resumePostalCode = _resumePostalCode.asStateFlow()

    private val _resumeBody = MutableStateFlow("")
    val resumeBody = _resumeBody.asStateFlow()

    // Background 33-minute monitoring state
    private val _backgroundSyncEnabled = MutableStateFlow(true)
    val backgroundSyncEnabled = _backgroundSyncEnabled.asStateFlow()

    private val _lastBackgroundSyncMillis = MutableStateFlow(0L)
    val lastBackgroundSyncMillis = _lastBackgroundSyncMillis.asStateFlow()

    private val _lastBackgroundFreshCount = MutableStateFlow(0)
    val lastBackgroundFreshCount = _lastBackgroundFreshCount.asStateFlow()

    private val _lastBackgroundStatus = MutableStateFlow("")
    val lastBackgroundStatus = _lastBackgroundStatus.asStateFlow()

    val rememberedSeenCount: Flow<Int> = repository.observeSeenCount()

    // Pending Craigslist listing opened from a notification click
    private val _pendingNotificationGig = MutableStateFlow<FreshGigAlert?>(null)
    val pendingNotificationGig = _pendingNotificationGig.asStateFlow()

    init {
        sharedPrefs?.let { prefs ->
            val fullName = prefs.getString("fullName", "") ?: ""
            val portfolioUrl = prefs.getString("portfolioUrl", "") ?: ""
            val skills = prefs.getString("skills", "") ?: ""
            val experience = prefs.getString("experience", "") ?: ""
            val craigslistDescription = prefs.getString("craigslistDescription", "") ?: ""
            val craigslistEmail = prefs.getString("craigslistEmail", "") ?: ""
            val craigslistPassword = prefs.getString("craigslistPassword", "") ?: ""
            val ignoreCapitalizedTitles = prefs.getBoolean("ignoreCapitalizedTitles", false)
            
            _userProfile.value = UserProfile(
                fullName = fullName,
                portfolioUrl = portfolioUrl,
                skills = skills,
                experience = experience,
                craigslistDescription = craigslistDescription,
                craigslistEmail = craigslistEmail,
                craigslistPassword = craigslistPassword,
                ignoreCapitalizedTitles = ignoreCapitalizedTitles
            )

            _resumeCityCode.value = prefs.getString("resumeCityCode", "") ?: ""
            val cityCode = _resumeCityCode.value.ifBlank { "sfbay" }
            _resumeTitle.value = prefs.getString("resumeTitle_$cityCode", null)
                ?: prefs.getString("resumeTitle", "") ?: ""
            _resumeNeighborhood.value = prefs.getString("resumeNeighborhood", "") ?: ""
            _resumePostalCode.value = prefs.getString("resumePostalCode", "") ?: ""
            _resumeBody.value = prefs.getString("resumeBody_$cityCode", null)
                ?: prefs.getString("resumeBody", "") ?: ""

            loadCredentials()
            refreshBackgroundSyncStatus()
        }
        // Trigger initial fetch
        fetchListings()
    }

    fun refreshBackgroundSyncStatus() {
        val prefs = sharedPrefs ?: return
        _backgroundSyncEnabled.value = prefs.getBoolean(CraigslistConfig.KEY_BACKGROUND_SYNC_ENABLED, true)
        _lastBackgroundSyncMillis.value = prefs.getLong(CraigslistConfig.KEY_LAST_SYNC_MILLIS, 0L)
        _lastBackgroundFreshCount.value = prefs.getInt(CraigslistConfig.KEY_LAST_FRESH_COUNT, 0)
        _lastBackgroundStatus.value = prefs.getString(CraigslistConfig.KEY_LAST_SYNC_STATUS, "") ?: ""
    }

    fun setBackgroundSyncEnabled(enabled: Boolean, context: Context) {
        _backgroundSyncEnabled.value = enabled
        sharedPrefs?.edit()?.putBoolean(CraigslistConfig.KEY_BACKGROUND_SYNC_ENABLED, enabled)?.apply()
        if (enabled) {
            CraigslistSyncScheduler.schedulePeriodicSync(context, forceUpdate = true)
        } else {
            CraigslistSyncScheduler.cancelPeriodicSync(context)
        }
    }

    fun runBackgroundCheckNow(context: Context) {
        _lastBackgroundStatus.value = "Checking all regions & sections..."
        sharedPrefs?.edit()?.putString(CraigslistConfig.KEY_LAST_SYNC_STATUS, "Checking all regions & sections...")?.apply()
        CraigslistSyncScheduler.triggerImmediateCheck(context)
    }

    fun onNotificationGigClicked(alert: FreshGigAlert) {
        _pendingNotificationGig.value = alert
    }

    fun consumePendingNotificationGig() {
        _pendingNotificationGig.value = null
    }

    fun shouldAutoRequestNotificationPermission(): Boolean {
        val prefs = sharedPrefs ?: return false
        return !prefs.getBoolean(CraigslistConfig.KEY_HAS_REQUESTED_NOTIF_PERMISSION, false)
    }

    fun markNotificationPermissionRequested() {
        sharedPrefs?.edit()?.putBoolean(CraigslistConfig.KEY_HAS_REQUESTED_NOTIF_PERMISSION, true)?.apply()
    }

    private fun loadCredentials() {
        val prefs = sharedPrefs ?: return
        val emailsString = prefs.getString("cl_credential_emails", "") ?: ""
        if (emailsString.isBlank()) {
            // Migrating existing single account if available
            val currentEmail = prefs.getString("craigslistEmail", "") ?: ""
            val currentPassword = prefs.getString("craigslistPassword", "") ?: ""
            if (currentEmail.isNotBlank()) {
                val list = listOf(CraigslistCredential(currentEmail, currentPassword))
                _credentials.value = list
                saveCredentialsList(list)
            } else {
                _credentials.value = emptyList()
            }
            return
        }
        val emails = emailsString.split("|").filter { it.isNotBlank() }
        val list = emails.map { email ->
            val password = prefs.getString("cl_pwd_$email", "") ?: ""
            CraigslistCredential(email, password)
        }
        _credentials.value = list
    }

    private fun saveCredentialsList(list: List<CraigslistCredential>) {
        val prefs = sharedPrefs ?: return
        val emailsString = list.map { it.email }.joinToString("|")
        prefs.edit().apply {
            putString("cl_credential_emails", emailsString)
            list.forEach { cred ->
                putString("cl_pwd_${cred.email}", cred.password)
            }
            apply()
        }
    }

    fun addCredential(email: String, password: String) {
        if (email.isBlank()) return
        val currentList = _credentials.value.toMutableList()
        // Remove duplicate email if any
        currentList.removeAll { it.email.lowercase() == email.lowercase() }
        currentList.add(CraigslistCredential(email, password))
        _credentials.value = currentList
        saveCredentialsList(currentList)

        // If no active credential or only one, auto-select it
        if (_userProfile.value.craigslistEmail.isBlank() || currentList.size == 1) {
            selectCredential(email)
        }
    }

    fun deleteCredential(email: String) {
        val currentList = _credentials.value.toMutableList()
        currentList.removeAll { it.email.lowercase() == email.lowercase() }
        _credentials.value = currentList
        saveCredentialsList(currentList)

        // If the deleted one was the active one, clear active or select another
        if (_userProfile.value.craigslistEmail.lowercase() == email.lowercase()) {
            if (currentList.isNotEmpty()) {
                selectCredential(currentList[0].email)
            } else {
                updateProfile(_userProfile.value.copy(craigslistEmail = "", craigslistPassword = ""))
            }
        }
    }

    fun selectCredential(email: String) {
        val cred = _credentials.value.find { it.email.lowercase() == email.lowercase() } ?: return
        updateProfile(_userProfile.value.copy(craigslistEmail = cred.email, craigslistPassword = cred.password))
    }

    /**
     * Re-fetch Listings when city or category changes
     */
    fun selectCity(city: String) {
        _selectedCity.value = city
        fetchListings()
    }

    fun selectCategory(category: String) {
        _selectedCategory.value = category
        fetchListings()
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateProfile(profile: UserProfile) {
        _userProfile.value = profile
        sharedPrefs?.edit()?.apply {
            putString("fullName", profile.fullName)
            putString("portfolioUrl", profile.portfolioUrl)
            putString("skills", profile.skills)
            putString("experience", profile.experience)
            putString("craigslistDescription", profile.craigslistDescription)
            putString("craigslistEmail", profile.craigslistEmail)
            putString("craigslistPassword", profile.craigslistPassword)
            putBoolean("ignoreCapitalizedTitles", profile.ignoreCapitalizedTitles)
            apply()
        }
    }

    fun updateResumeTitle(title: String) {
        _resumeTitle.value = title
        val currentCity = _resumeCityCode.value.ifBlank { "sfbay" }
        sharedPrefs?.edit()?.apply {
            putString("resumeTitle_$currentCity", title)
            putString("resumeTitle", title)
            apply()
        }
    }

    fun updateResumeCityCode(cityCode: String) {
        _resumeCityCode.value = cityCode
        sharedPrefs?.edit()?.putString("resumeCityCode", cityCode)?.apply()
        
        val prefs = sharedPrefs
        if (prefs != null) {
            val cityTitle = prefs.getString("resumeTitle_$cityCode", null)
                ?: prefs.getString("resumeTitle", "") ?: ""
            val cityBody = prefs.getString("resumeBody_$cityCode", null)
                ?: prefs.getString("resumeBody", "") ?: ""
            _resumeTitle.value = cityTitle
            _resumeBody.value = cityBody
        }
    }

    fun updateResumeNeighborhood(neighborhood: String) {
        _resumeNeighborhood.value = neighborhood
        sharedPrefs?.edit()?.putString("resumeNeighborhood", neighborhood)?.apply()
    }

    fun updateResumePostalCode(postalCode: String) {
        _resumePostalCode.value = postalCode
        sharedPrefs?.edit()?.putString("resumePostalCode", postalCode)?.apply()
    }

    fun updateResumeBody(body: String) {
        _resumeBody.value = body
        val currentCity = _resumeCityCode.value.ifBlank { "sfbay" }
        sharedPrefs?.edit()?.apply {
            putString("resumeBody_$currentCity", body)
            putString("resumeBody", body)
            apply()
        }
    }

    private fun getPostalForCity(city: String): String {
        return CraigslistConfig.getPostalForCity(city)
    }

    fun fetchListings() {
        val city = _selectedCity.value
        val category = _selectedCategory.value
        
        viewModelScope.launch {
            _uiState.value = GigsUiState.Loading
            try {
                if (city == "all") {
                    val searchWord = _searchQuery.value.takeIf { it.isNotBlank() }
                    val targetCities = CraigslistConfig.targetCities
                    // Limit concurrency to at most 4 parallel network calls to optimize socket usage and avoid rate limiting / OOMs
                    val semaphore = Semaphore(CraigslistConfig.MAX_CONCURRENT_REQUESTS)
                    val deferredList = targetCities.map { singleCity ->
                        async {
                            semaphore.withPermit {
                                try {
                                    repository.fetchGigs(
                                        cityPrefix = singleCity,
                                        category = category,
                                        query = searchWord,
                                        postal = getPostalForCity(singleCity),
                                        searchDistance = 1000
                                    )
                                } catch (ex: Exception) {
                                    emptyList<CraigslistGig>()
                                }
                            }
                        }
                    }
                    val allGigs = deferredList.awaitAll()
                        .flatten()
                        .distinctBy { it.id }
                        .sortedByDescending { it.date }
                        .take(200) // Limit total items in list state to top 200 most recent to prevent high layout/Compose footprint
                    repository.markGigsSeen(allGigs, category)
                    _uiState.value = GigsUiState.Success(allGigs)
                } else {
                    val searchWord = _searchQuery.value.takeIf { it.isNotBlank() }
                    val list = repository.fetchGigs(
                        cityPrefix = city,
                        category = category,
                        query = searchWord,
                        postal = getPostalForCity(city),
                        searchDistance = 1000
                    )
                    repository.markGigsSeen(list, category)
                    _uiState.value = GigsUiState.Success(list)
                }
            } catch (e: Exception) {
                val url = "https://$city.craigslist.org/search/$category"
                _uiState.value = GigsUiState.Error(
                    message = e.localizedMessage ?: "Failed to fetch Craigslist feed. Please check network connection.",
                    attemptedUrl = url
                )
            }
        }
    }

    // Toggle bookmark addition or subtraction
    fun toggleBookmark(gig: CraigslistGig, isBookmarked: Boolean) {
        viewModelScope.launch {
            if (isBookmarked) {
                repository.removeBookmarkById(gig.id)
            } else {
                repository.addBookmark(gig)
            }
        }
    }

    // Map of gig ID -> fetched description
    private val _fetchedDescriptions = MutableStateFlow<Map<String, String>>(emptyMap())
    val fetchedDescriptions = _fetchedDescriptions.asStateFlow()

    private val _isFetchingDescription = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val isFetchingDescription = _isFetchingDescription.asStateFlow()

    fun fetchFullDescriptionIfNeeded(gig: CraigslistGig) {
        val current = _fetchedDescriptions.value[gig.id]
        if (!current.isNullOrBlank()) return // Already fetched

        _isFetchingDescription.value = _isFetchingDescription.value + (gig.id to true)
        viewModelScope.launch {
            try {
                val realDesc = repository.fetchDescription(gig.link)
                if (realDesc.isNotBlank()) {
                    val currentMap = _fetchedDescriptions.value.toMutableMap()
                    // Size bounded eviction to prevent description cache memory leaks during heavy list scrolling
                    if (currentMap.size >= 50) {
                        val firstKey = currentMap.keys.firstOrNull()
                        if (firstKey != null) {
                            currentMap.remove(firstKey)
                        }
                    }
                    currentMap[gig.id] = realDesc
                    _fetchedDescriptions.value = currentMap
                }
            } catch (e: Exception) {
                // Ignore
            } finally {
                _isFetchingDescription.value = _isFetchingDescription.value + (gig.id to false)
            }
        }
    }

    /**
     * Reactive checking if a particular listing is bookmarked
     */
    fun observeIsBookmarked(id: String): Flow<Boolean> {
        return repository.observeIsBookmarked(id)
    }

    /**
     * Synthesizes a beautiful customized pitch letter draft
     */
    fun generateProposalText(gig: CraigslistGig): String {
        val profile = _userProfile.value
        val titleClean = gig.displayTitle
        val isShopify = gig.title.lowercase().contains("shopify") || gig.description.lowercase().contains("shopify")
        val isWordpress = gig.title.lowercase().contains("wordpress") || gig.description.lowercase().contains("wordpress") || gig.title.lowercase().contains("wp")
        
        val specificAngle = when {
            isShopify -> "I noticed you're looking for Shopify development. I specialize in designing premium, conversion-optimized Shopify storefronts with tailored layouts and fast, mobile-friendly landing pages."
            isWordpress -> "I noticed you're seeking WordPress assistance. I have extensive experience building robust, custom WordPress templates, implementing Elementor/Gutenberg layouts, and optimizing site speeds."
            else -> "I saw your posting for '${titleClean}' and would love to assist you. My focus is on crafting clean, responsive, and performance-oriented layouts that represent brands flawlessly."
        }

        return """
Hello,

I saw your posting on Craigslist for "${gig.title}" and would love to discuss how I can help bring your vision to life.

$specificAngle

My Background:
- ${profile.experience}
- Core Skills: ${profile.skills}

You can view my recent web designs and client success stories here:
${profile.portfolioUrl}

I am highly responsive, pay close attention to design details, and can deliver this project on-time and within your budget. Let me know if you would like to jump on a quick call to map out the scope!

Best regards,
${profile.fullName}
        """.trimIndent()
    }

    /**
     * Synthesizes a customized pitch letter template from an arbitrary pasted Craigslist description
     */
    fun generateProposalFromDescription(desc: String): String {
        val profile = _userProfile.value
        val lower = desc.lowercase()
        val isShopify = lower.contains("shopify")
        val isWordpress = lower.contains("wordpress") || lower.contains("wp")
        val isReact = lower.contains("react") || lower.contains("nextjs") || lower.contains("next.js") || lower.contains("javascript")
        val isWebflow = lower.contains("webflow")
        val isGraphic = lower.contains("graphic") || lower.contains("logo") || lower.contains("branding") || lower.contains("design")

        val specificAngle = when {
            isShopify -> "I noticed you're looking for Shopify development. I specialize in designing premium, conversion-optimized Shopify storefronts with tailored layouts and fast, mobile-friendly landing pages."
            isWordpress -> "I noticed you're seeking WordPress assistance. I have extensive experience building robust, custom WordPress templates, implementing Elementor/Gutenberg layouts, and optimizing site speeds."
            isReact -> "I noticed you're seeking modern web development. I have extensive experience building elegant React and Next.js applications, crafting clean responsive interfaces, and optimizing client-side experiences."
            isWebflow -> "I noticed you're looking for a Webflow professional. I specialize in building highly responsive Webflow sites, clean interactions, and flawless transitions that bring designs to life."
            isGraphic -> "I noticed you need creative visual assets & elegant design style. I specialize in crafting professional brand identity layouts, custom graphics, and responsive web aesthetics that represent your brand flawlessly."
            else -> "I saw your listing and would love to assist you. My focus is on crafting clean, responsive, and performance-oriented layouts that represent brands beautifully."
        }

        return """
Hello,

I saw your posting on Craigslist and would love to discuss how I can help bring your vision to life.

${specificAngle}

My Background:
- ${profile.experience}
- Core Skills: ${profile.skills}

You can view my recent web designs and client success stories here:
${profile.portfolioUrl}

I am highly responsive, pay close attention to design details, and can deliver this project on-time and within your budget. Let me know if you would like to jump on a quick call to map out the scope!

Best regards,
${profile.fullName}
        """.trimIndent()
    }
}
