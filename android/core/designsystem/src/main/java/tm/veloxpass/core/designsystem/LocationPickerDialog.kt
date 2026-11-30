package tm.veloxpass.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

enum class LocationGroup {
    NONE,
    DOMESTIC,
    INTERNATIONAL,
}

data class LocationChoice(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val group: LocationGroup = LocationGroup.NONE,
)

private enum class PickerScopeFilter {
    ALL,
    DOMESTIC,
    INTERNATIONAL,
}

@Composable
fun LocationPickerDialog(
    title: String,
    searchHint: String,
    closeLabel: String,
    items: List<LocationChoice>,
    onSelect: (LocationChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var scopeFilter by remember { mutableStateOf(PickerScopeFilter.ALL) }
    val hasGroups = remember(items) {
        items.any { it.group == LocationGroup.DOMESTIC } &&
            items.any { it.group == LocationGroup.INTERNATIONAL }
    }
    val filtered = remember(query, scopeFilter, items) {
        filterLocationChoices(items, query, scopeFilter)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .imePadding(),
            shape = RoundedCornerShape(16.dp),
            color = CyberPalette.CardSurface,
            border = BorderStroke(0.75.dp, CyberPalette.BorderStrong),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PickerHeaderRow(title = title, closeLabel = closeLabel, onDismiss = onDismiss)
                CyberSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = searchHint,
                )
                if (hasGroups) {
                    val domCount = items.count { it.group == LocationGroup.DOMESTIC }
                    val intlCount = items.count { it.group == LocationGroup.INTERNATIONAL }
                    PickerGroupFilterBar(
                        selected = scopeFilter,
                        domesticCount = domCount,
                        intlCount = intlCount,
                        onSelect = { scopeFilter = it },
                    )
                }
                PickerResultsList(
                    filtered = filtered,
                    showGroupHeaders = hasGroups && scopeFilter == PickerScopeFilter.ALL,
                    onSelect = onSelect,
                )
            }
        }
    }
}

private fun filterLocationChoices(
    items: List<LocationChoice>,
    query: String,
    scope: PickerScopeFilter,
): List<LocationChoice> {
    val scoped = when (scope) {
        PickerScopeFilter.ALL -> items
        PickerScopeFilter.DOMESTIC -> items.filter { it.group == LocationGroup.DOMESTIC }
        PickerScopeFilter.INTERNATIONAL -> items.filter { it.group == LocationGroup.INTERNATIONAL }
    }
    val q = query.trim().lowercase()
    if (q.isEmpty()) return scoped
    return scoped.filter {
        it.title.lowercase().contains(q) ||
            it.id.lowercase().contains(q) ||
            it.subtitle.lowercase().contains(q)
    }
}

@Composable
private fun PickerHeaderRow(
    title: String,
    closeLabel: String,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = CyberPalette.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        TacticalIconButton(
            icon = Icons.Outlined.Close,
            contentDescription = closeLabel,
            onClick = onDismiss,
            tint = CyberPalette.TextSecondary,
        )
    }
}

@Composable
private fun PickerGroupFilterBar(
    selected: PickerScopeFilter,
    domesticCount: Int,
    intlCount: Int,
    onSelect: (PickerScopeFilter) -> Unit,
) {
    val tabs = listOf(
        PickerScopeFilter.ALL to stringResource(R.string.loc_group_all),
        PickerScopeFilter.DOMESTIC to "${stringResource(R.string.loc_group_domestic)} ($domesticCount)",
        PickerScopeFilter.INTERNATIONAL to "${stringResource(R.string.loc_group_international)} ($intlCount)",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CyberPalette.TerminalWell)
            .border(0.75.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        tabs.forEach { (filter, label) ->
            val isSel = selected == filter
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (isSel) CyberPalette.ElevatedSurface else Color.Transparent)
                    .then(
                        if (isSel) {
                            Modifier.border(0.75.dp, CyberPalette.BorderStrong, RoundedCornerShape(7.dp))
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelect(filter) }
                    .padding(vertical = 7.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (isSel) CyberPalette.Cyan else CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PickerResultsList(
    filtered: List<LocationChoice>,
    showGroupHeaders: Boolean,
    onSelect: (LocationChoice) -> Unit,
) {
    val domesticLabel = stringResource(R.string.loc_group_domestic).uppercase()
    val intlLabel = stringResource(R.string.loc_group_international).uppercase()

    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
        if (showGroupHeaders) {
            val domestic = filtered.filter { it.group == LocationGroup.DOMESTIC }
            val intl = filtered.filter { it.group == LocationGroup.INTERNATIONAL }
            val other = filtered.filter { it.group == LocationGroup.NONE }
            if (domestic.isNotEmpty()) {
                pickerGroupSection(domesticLabel, CyberPalette.Emerald, domestic, onSelect)
            }
            if (intl.isNotEmpty()) {
                pickerGroupSection(intlLabel, CyberPalette.SkyAccent, intl, onSelect)
            }
            if (other.isNotEmpty()) {
                items(other, key = { it.id }) { item -> LocationChoiceRow(item, onSelect) }
            }
        } else {
            items(filtered, key = { it.id }) { item ->
                LocationChoiceRow(item, onSelect)
            }
        }
    }
}

private fun LazyListScope.pickerGroupSection(
    header: String,
    accent: Color,
    entries: List<LocationChoice>,
    onSelect: (LocationChoice) -> Unit,
) {
    item(key = "hdr_$header") {
        Text(
            text = header,
            color = accent,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 4.dp),
        )
    }
    items(entries, key = { it.id }) { item ->
        LocationChoiceRow(item = item, onSelect = onSelect)
    }
}

@Composable
private fun LocationChoiceRow(
    item: LocationChoice,
    onSelect: (LocationChoice) -> Unit,
) {
    val badgeColor = when (item.group) {
        LocationGroup.INTERNATIONAL -> CyberPalette.SkyAccent
        LocationGroup.DOMESTIC -> CyberPalette.Emerald
        LocationGroup.NONE -> CyberPalette.Cyan
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onSelect(item) }
            .padding(vertical = 9.dp, horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = item.title,
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = CyberPalette.ElevatedSurface,
            border = BorderStroke(0.75.dp, badgeColor.copy(alpha = 0.38f)),
        ) {
            Text(
                text = item.id,
                color = badgeColor,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
    }
    HorizontalDivider(color = CyberPalette.Hairline.copy(alpha = 0.55f))
}
