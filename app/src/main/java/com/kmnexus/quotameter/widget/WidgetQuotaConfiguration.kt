package com.kmnexus.quotameter.widget

const val WIDGET_MAX_FIELDS = 4
const val WIDGET_MAX_ACCOUNTS = 6

data class WidgetAccountSelection(
    val providerId: String,
    val localAccountId: String,
)

data class WidgetQuotaConfiguration(
    val selectedAccounts: List<WidgetAccountSelection> = emptyList(),
    val selectedWindowIds: List<String> = emptyList(),
) {
    constructor(
        providerId: String?,
        localAccountId: String?,
        selectedWindowIds: List<String> = emptyList(),
    ) : this(
        selectedAccounts = if (!providerId.isNullOrBlank() && !localAccountId.isNullOrBlank()) {
            listOf(WidgetAccountSelection(providerId, localAccountId))
        } else {
            emptyList()
        },
        selectedWindowIds = selectedWindowIds,
    )

    val providerId: String?
        get() = selectedAccounts.singleOrNull()?.providerId

    val localAccountId: String?
        get() = selectedAccounts.singleOrNull()?.localAccountId

    val hasAccountOverride: Boolean
        get() = selectedAccounts.isNotEmpty()

    val isMultiAccount: Boolean
        get() = selectedAccounts.size > 1

    val isDefault: Boolean
        get() = selectedAccounts.isEmpty() && selectedWindowIds.isEmpty()

    fun accountMatches(providerId: String, localAccountId: String): Boolean =
        selectedAccounts.any { it.providerId == providerId && it.localAccountId == localAccountId }

    fun withoutAccount(providerId: String, localAccountId: String): WidgetQuotaConfiguration =
        copy(
            selectedAccounts = selectedAccounts.filterNot {
                it.providerId == providerId && it.localAccountId == localAccountId
            },
        )
}

internal enum class WidgetConfigurationSection {
    Account,
    DisplayFields,
}

fun interface WidgetQuotaStateLoader {
    suspend fun loadWidgetQuotaState(configuration: WidgetQuotaConfiguration): WidgetQuotaState
}
