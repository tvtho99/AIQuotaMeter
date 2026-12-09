package com.kmnexus.quotameter.domain.settings

enum class RetentionPreference {
    SevenDays,
    ThirtyDays,
    NinetyDays,
    Forever,
}

interface RetentionPreferenceReader {
    suspend fun retentionPreference(): RetentionPreference
}

interface RetentionPreferenceStore : RetentionPreferenceReader {
    suspend fun updateRetentionPreference(preference: RetentionPreference)
}
