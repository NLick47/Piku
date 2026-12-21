package com.piku.client.core.ui.feature.search


import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piku.client.R
import com.piku.client.core.model.key
import com.piku.client.core.source.FILTER_TOGGLE_ON
import com.piku.client.core.source.RangeKind
import com.piku.client.core.source.SearchFilterGroupSpec
import com.piku.client.core.source.SearchFilterPresetSpec
import com.piku.client.core.source.SearchFilterRangeSpec
import com.piku.client.core.source.SearchFilterToggleSpec
import com.piku.client.core.source.decodeRange
import com.piku.client.core.source.encodeRange
import com.piku.client.core.source.matchingPreset
import com.piku.client.core.ui.common.PikuBottomSheet
import com.piku.client.core.ui.common.PikuSheetTitle
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.LoginBackgroundDark
import com.piku.client.core.ui.theme.onAccent
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.core.ui.theme.GlassBarBgDark
import com.piku.client.core.ui.theme.GlassBarBgLight
import com.piku.client.core.ui.theme.SoftBorderDark
import com.piku.client.core.ui.theme.SoftBorderLight
import com.piku.client.core.ui.theme.themedSwitchColors

// ---------------- 检索筛选：chips 行 + 底部面板 ----------------

/** 已生效且非默认的筛选数量，作为"筛选"入口的角标 */
private fun nonDefaultFilterCount(
    groups: List<SearchFilterGroupSpec>,
    toggles: List<SearchFilterToggleSpec>,
    ranges: List<SearchFilterRangeSpec>,
    selected: Map<String, String>,
): Int {
    var count = 0
    groups.forEach { group ->
        val defaultId = group.options.firstOrNull { it.default }?.id
        if (defaultId != null && selected[group.id] != defaultId) count++
    }
    toggles.forEach { toggle ->
        if (selected[toggle.id] == FILTER_TOGGLE_ON) count++
    }
    ranges.forEach { range ->
        val value = selected[range.id]
        if (value != null && value != range.presets.firstOrNull()?.value) count++
    }
    return count
}

/**
 * 结果页上方的换源入口 + 筛选摘要：源 chip 常驻居首（页面级模式项，无 ✕ 不可移除），
 */
@Composable
internal fun SearchFilterBar(
    sourceLabel: String,
    showFilters: Boolean,
    groups: List<SearchFilterGroupSpec>,
    toggles: List<SearchFilterToggleSpec>,
    ranges: List<SearchFilterRangeSpec>,
    selected: Map<String, String>,
    onSourceClick: () -> Unit,
    onResetGroup: (String) -> Unit,
    onResetToggle: (String) -> Unit,
    onOpenSheet: () -> Unit,
    layoutToggle: (@Composable () -> Unit)? = null,
) {
    LazyRow(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showFilters) {
            filterSummaryItems(
                sourceLabel = sourceLabel,
                groups = groups,
                toggles = toggles,
                ranges = ranges,
                selected = selected,
                onSourceClick = onSourceClick,
                onResetGroup = onResetGroup,
                onResetToggle = onResetToggle,
                onOpenSheet = onOpenSheet,
            )
        } else {
            item(key = "source") {
                SourceChip(label = sourceLabel, onClick = onSourceClick)
            }
        }
        if (layoutToggle != null) {
            item(key = "layout_toggle") { layoutToggle() }
        }
    }
}

@Composable
internal fun TagFilterEntryChip(
    groups: List<SearchFilterGroupSpec>,
    toggles: List<SearchFilterToggleSpec>,
    ranges: List<SearchFilterRangeSpec>,
    selected: Map<String, String>,
    onOpen: () -> Unit,
) {
    FilterOpenChip(
        count = nonDefaultFilterCount(groups, toggles, ranges, selected),
        onOpen = onOpen,
    )
}

private fun LazyListScope.filterSummaryItems(
    sourceLabel: String,
    groups: List<SearchFilterGroupSpec>,
    toggles: List<SearchFilterToggleSpec>,
    ranges: List<SearchFilterRangeSpec>,
    selected: Map<String, String>,
    onSourceClick: () -> Unit,
    onResetGroup: (String) -> Unit,
    onResetToggle: (String) -> Unit,
    onOpenSheet: () -> Unit,
) {
    item(key = "source") {
        SourceChip(label = sourceLabel, onClick = onSourceClick)
    }
    item(key = "filter_open") {
        FilterOpenChip(
            count = nonDefaultFilterCount(groups, toggles, ranges, selected),
            onOpen = onOpenSheet,
        )
    }
    groups.forEach { group ->
        val current = selected[group.id]
        val defaultId = group.options.firstOrNull { it.default }?.id
        if (current != null && current != defaultId) {
            val labelRes = group.options.firstOrNull { it.id == current }?.labelRes
            if (labelRes != null) {
                item(key = group.id) {
                    ActiveFilterChip(
                        text = stringResource(labelRes),
                        onRemove = { onResetGroup(group.id) },
                        onOpen = onOpenSheet,
                    )
                }
            }
        }
    }
    toggles.forEach { toggle ->
        if (selected[toggle.id] == FILTER_TOGGLE_ON) {
            item(key = toggle.id) {
                ActiveFilterChip(
                    text = stringResource(toggle.labelRes),
                    onRemove = { onResetToggle(toggle.id) },
                    onOpen = onOpenSheet,
                )
            }
        }
    }
    ranges.forEach { range ->
        val value = selected[range.id]
        val default = range.presets.firstOrNull()?.value
        if (value != null && value != default) {
            item(key = range.id) {
                val label = rangeLabel(range, value)
                if (label != null) {
                    ActiveFilterChip(
                        text = label,
                        onRemove = { onResetGroup(range.id) },
                        onOpen = onOpenSheet,
                    )
                }
            }
        }
    }
}

@Composable
private fun rangeLabel(range: SearchFilterRangeSpec, value: String): String? {
    val preset = range.matchingPreset(value)
    if (preset != null) return stringResource(preset.labelRes)
    val (from, to) = decodeRange(value) ?: return null
    return when (range.kind) {
        RangeKind.DATE -> listOf(from, to).filter { it.isNotBlank() }.joinToString("–")
        RangeKind.NUMBER -> if (from.isNotBlank()) "≥$from" else null
    }
}

@Composable
internal fun SourceChip(
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (LocalDarkTheme.current) GlassBarBgDark else GlassBarBgLight)
            .border(BorderStroke(0.5.dp, if (LocalDarkTheme.current) SoftBorderDark else SoftBorderLight), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = PikuColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = PikuColors.textSecondary,
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
private fun ActiveFilterChip(
    text: String,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(PikuColors.accent)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = onAccent(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 132.dp),
        )
        Box(
            modifier = Modifier
                .padding(start = 6.dp)
                .size(22.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.search_clear),
                tint = onAccent().copy(alpha = 0.7f),
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

@Composable
internal fun LayoutToggleChip(
    seamless: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (seamless) PikuColors.accent else if (LocalDarkTheme.current) GlassBarBgDark else GlassBarBgLight)
            .border(
                BorderStroke(0.5.dp, if (seamless) PikuColors.accent else if (LocalDarkTheme.current) SoftBorderDark else SoftBorderLight),
                RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val contentColor = if (seamless) onAccent() else PikuColors.textSecondary
        Icon(
            imageVector = if (seamless) Icons.Filled.GridView else Icons.Outlined.GridView,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = stringResource(
                if (seamless) R.string.search_layout_chip_seamless else R.string.search_layout_chip_standard,
            ),
            color = if (seamless) onAccent() else PikuColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun FilterOpenChip(
    count: Int,
    onOpen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (LocalDarkTheme.current) GlassBarBgDark else GlassBarBgLight)
            .border(BorderStroke(0.5.dp, if (LocalDarkTheme.current) SoftBorderDark else SoftBorderLight), RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            tint = PikuColors.textSecondary,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = stringResource(R.string.search_filter),
            color = PikuColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        if (count > 0) {
            Spacer(Modifier.width(5.dp))
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(PikuColors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = count.toString(),
                    color = onAccent(),
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}


@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun SearchFilterSheet(
    groups: List<SearchFilterGroupSpec>,
    toggles: List<SearchFilterToggleSpec>,
    ranges: List<SearchFilterRangeSpec>,
    selected: Map<String, String>,
    usingMemory: Boolean,
    rememberFilters: Boolean,
    onRememberFiltersChange: (Boolean) -> Unit,
    onApply: (Map<String, String>) -> Unit,
    onClearMemory: () -> Unit,
    onDismiss: () -> Unit,
    dark: Boolean,
) {
    var draft by remember { mutableStateOf(selected) }
    val commonIds = setOf(
        com.piku.client.core.source.SourceSearch.FILTER_KIND,
        "sort",
        com.piku.client.core.source.SourceSearch.FILTER_LANGUAGE,
    )
    val commonGroups = groups.filter { it.id in commonIds }
    val advancedGroups = groups.filterNot { it.id in commonIds }
    var expanded by remember { mutableStateOf(false) }

    PikuBottomSheet(onDismissRequest = onDismiss, dark = dark, scrollable = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PikuSheetTitle(text = stringResource(R.string.search_filter))
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(R.string.search_filter_reset),
                color = PikuColors.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        draft = buildMap {
                            groups.forEach { group ->
                                group.options.firstOrNull { it.default }?.let { put(group.id, it.id) }
                            }
                            ranges.forEach { range ->
                                range.presets.firstOrNull()?.value?.let { put(range.id, it) }
                            }
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        ToggleRow(
            label = stringResource(R.string.search_filter_remember),
            checked = rememberFilters,
            onChecked = onRememberFiltersChange,
            dark = dark,
        )
        if (usingMemory) {
            Spacer(Modifier.height(4.dp))
            MemoryBar(onClear = onClearMemory, dark = dark)
        }
        Spacer(Modifier.height(4.dp))
        commonGroups.forEach { group ->
            FilterGroupBody(group = group, draft = draft, onPick = { draft = draft + (group.id to it) }, dark = dark)
        }
        toggles.forEach { toggle ->
            ToggleRow(
                label = stringResource(toggle.labelRes),
                checked = draft[toggle.id] == FILTER_TOGGLE_ON,
                onChecked = { checked ->
                    draft = if (checked) draft + (toggle.id to FILTER_TOGGLE_ON) else draft - toggle.id
                },
                dark = dark,
            )
        }
        val hasAdvanced = advancedGroups.isNotEmpty() || ranges.isNotEmpty()
        if (hasAdvanced) {
            MoreFiltersRow(expanded = expanded, onClick = { expanded = !expanded })
            if (expanded) {
                advancedGroups.forEach { group ->
                    FilterGroupBody(group = group, draft = draft, onPick = { draft = draft + (group.id to it) }, dark = dark)
                }
                ranges.forEach { range ->
                    FilterRangeBody(
                        range = range,
                        value = draft[range.id],
                        onValue = { draft = if (it == null) draft - range.id else draft + (range.id to it) },
                        dark = dark,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        ApplyButton(onClick = { onApply(draft) })
    }
}

@Composable
private fun MemoryBar(onClear: () -> Unit, dark: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (dark) Color(0xFF26402A) else Color(0xFFEAF4EC))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.search_filter_memory),
            color = if (dark) Color(0xFF9BC79F) else Color(0xFF4C7F52),
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.search_filter_memory_clear),
            color = if (dark) Color(0xFF9BC79F) else Color(0xFF4C7F52),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onClear)
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroupBody(
    group: SearchFilterGroupSpec,
    draft: Map<String, String>,
    onPick: (String) -> Unit,
    dark: Boolean,
) {
    Text(
        text = stringResource(group.labelRes),
        color = PikuColors.textSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        group.options.forEach { option ->
            val badge = option.badgeRes?.let { stringResource(it) }
            OptionChip(
                text = stringResource(option.labelRes),
                badge = badge,
                active = draft[group.id] == option.id,
                enabled = true,
                dark = dark,
                onClick = { onPick(option.id) },
            )
        }
    }
    group.options.firstOrNull { it.id == draft[group.id] && it.hintRes != null }?.hintRes?.let { hintRes ->
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(hintRes),
            color = PikuColors.textSecondary,
            fontSize = 11.sp,
            lineHeight = 16.sp,
        )
    }
    Spacer(Modifier.height(16.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterRangeBody(
    range: SearchFilterRangeSpec,
    value: String?,
    onValue: (String?) -> Unit,
    dark: Boolean,
) {
    Text(
        text = stringResource(range.labelRes),
        color = PikuColors.textSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(8.dp))
    val preset = range.matchingPreset(value)
    val isCustom = value != null && preset == null
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        range.presets.forEach { p ->
            OptionChip(
                text = stringResource(p.labelRes),
                active = (p.value == null && isCustom) || (p.value != null && preset?.id == p.id),
                enabled = true,
                dark = dark,
                onClick = { onValue(if (p.value == null) encodeRange("", "") else p.value) },
            )
        }
    }
    if (isCustom && range.kind == RangeKind.NUMBER) {
        val from = decodeRange(value)?.first.orEmpty()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = stringResource(R.string.search_filter_bookmarks_custom), color = PikuColors.textSecondary, fontSize = 12.sp)
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = from,
                onValueChange = { onValue(encodeRange(it.filter { c -> c.isDigit() }, "")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(140.dp),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                colors = themedOutlinedColors(dark),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(text = stringResource(R.string.search_filter_bookmarks_hint), color = PikuColors.textSecondary, fontSize = 11.sp)
    }
    Spacer(Modifier.height(16.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun themedOutlinedColors(dark: Boolean) = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    focusedTextColor = PikuColors.textPrimary,
    unfocusedTextColor = PikuColors.textPrimary,
    focusedIndicatorColor = PikuColors.accent,
    unfocusedIndicatorColor = if (dark) SoftBorderDark else SoftBorderLight,
    focusedLabelColor = PikuColors.textSecondary,
    unfocusedLabelColor = PikuColors.textSecondary,
    cursorColor = PikuColors.accent,
)

@Composable
private fun OptionChip(
    text: String,
    badge: String? = null,
    active: Boolean,
    enabled: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val contentColor = when {
        !enabled -> PikuColors.textSecondary.copy(alpha = 0.45f)
        active -> if (dark) LoginBackgroundDark else Color.White
        else -> PikuColors.textPrimary
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(17.dp))
            .background(
                when {
                    !enabled -> if (dark) GlassBarBgDark else GlassBarBgLight
                    active -> PikuColors.accent
                    else -> if (dark) GlassBarBgDark else GlassBarBgLight
                },
            )
            .border(
                BorderStroke(0.5.dp, if (active && enabled) PikuColors.accent else if (dark) SoftBorderDark else SoftBorderLight),
                RoundedCornerShape(17.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 12.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
        if (badge != null) {
            Spacer(Modifier.width(5.dp))
            Text(
                text = badge,
                color = contentColor.copy(alpha = 0.65f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MoreFiltersRow(expanded: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(if (LocalDarkTheme.current) GlassBarBgDark else PikuColors.surfaceSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.search_filter_more), color = PikuColors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(text = stringResource(R.string.search_filter_more_hint), color = PikuColors.textSecondary, fontSize = 11.sp)
        }
        Icon(
            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = PikuColors.textSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit, dark: Boolean) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text = label, color = PikuColors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChecked, colors = themedSwitchColors(dark))
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ApplyButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(23.dp))
            .background(PikuColors.accent)
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.search_filter_apply),
            color = onAccent(),
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
