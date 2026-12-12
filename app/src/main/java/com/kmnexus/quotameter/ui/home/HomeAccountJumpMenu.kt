package com.kmnexus.quotameter.ui.home

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme

@Composable
internal fun HomeAccountJumpMenu(
    accounts: List<HomeProviderAccountUi>,
    onJump: (HomeProviderAccountUi) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val menuWidth = maxWidth
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = QuotaMeterTheme.colors.surface,
            border = BorderStroke(1.dp, QuotaMeterTheme.colors.border),
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_jump_account)) },
                trailingIcon = {
                    Icon(painterResource(R.drawable.ic_chevron_down), null, tint = QuotaMeterTheme.colors.accent)
                },
                onClick = { expanded = true },
            )
        }
        if (expanded) {
            Popup(
                alignment = Alignment.TopStart,
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                Surface(
                    modifier = Modifier.width(menuWidth),
                    shape = MaterialTheme.shapes.medium,
                    color = QuotaMeterTheme.colors.surface,
                    shadowElevation = 6.dp,
                ) {
                    AccountSearchResults(accounts) {
                        expanded = false
                        onJump(it)
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSearchResults(
    accounts: List<HomeProviderAccountUi>,
    onJump: (HomeProviderAccountUi) -> Unit,
) {
    Column(Modifier.padding(vertical = QuotaMeterSpacing.sm)) {
        var query by remember { mutableStateOf("") }
        val matches = remember(accounts, query) {
            val term = query.trim()
            if (term.isEmpty()) accounts else accounts.filter { it.displayName.contains(term, ignoreCase = true) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text(stringResource(R.string.home_search_account)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = QuotaMeterSpacing.md),
        )
        if (matches.isEmpty()) {
            Text(stringResource(R.string.home_no_matching_accounts), Modifier.padding(QuotaMeterSpacing.lg))
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 288.dp)) {
                items(matches, key = { it.localAccountId.value }) { account ->
                    DropdownMenuItem(
                        leadingIcon = {
                            HomeAccountAvatarBadge(null, account.avatarInitial, account.avatarColorKey, size = 32.dp)
                        },
                        text = { Text(account.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        onClick = {
                            onJump(account)
                        },
                    )
                }
            }
        }
    }
}
