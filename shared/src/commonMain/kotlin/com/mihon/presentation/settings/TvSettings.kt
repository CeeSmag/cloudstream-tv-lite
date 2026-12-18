package com.mihon.presentation.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mihon.common.preference.PreferenceData
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * Two-pane settings for a TV remote: categories on the left, the settings of the
 * selected category on the right, and a side panel for choosing values.
 *
 * Only one element takes focus; the focused row is tracked by index, so the
 * D-pad always moves exactly one row and BACK always returns one step.
 */
class TvSettingsCategory(
    val title: String,
    val icon: Painter,
    val preferences: @Composable () -> List<Preference>,
)

class TvSettingsState {
    enum class Zone { Categories, Items, Picker }

    var zone by mutableStateOf(Zone.Categories)
    var category by mutableIntStateOf(0)
    var picker by mutableIntStateOf(0)
    internal val rows = mutableStateMapOf<Int, Int>()

    val canGoBack: Boolean get() = zone != Zone.Categories

    fun back() {
        zone = if (zone == Zone.Picker) Zone.Items else Zone.Categories
    }
}

private sealed interface TvRow {
    class Header(val title: String) : TvRow
    class Item(val item: Preference.PreferenceItem<*, *>) : TvRow
}

private fun flatten(preferences: List<Preference>): List<TvRow> = buildList {
    for (pref in preferences) {
        if (!pref.enabled) continue
        when (pref) {
            is Preference.PreferenceGroup -> {
                val items = pref.preferenceItems.filter { it.enabled }
                if (items.isEmpty()) continue
                if (pref.title.isNotBlank()) add(TvRow.Header(pref.title))
                items.forEach { add(TvRow.Item(it)) }
            }

            is Preference.PreferenceItem<*, *> -> add(TvRow.Item(pref))
        }
    }
}

private fun Key.isOk() = this == Key.DirectionCenter || this == Key.Enter || this == Key.NumPadEnter

/** Bigger steps for wide ranges, so a seek time does not need 50 presses. */
private fun sliderStep(item: Preference.PreferenceItem.SliderPreference): Int {
    val range = item.valueRange
    if (range.step > 1) return range.step
    return if (range.last - range.first >= 40) 5 else 1
}

/** Description of a row, shown in the help line under the list. */
private fun helpText(item: Preference.PreferenceItem<*, *>?): String? = when (item) {
    null -> null
    is Preference.PreferenceItem.ListPreference<*>,
    is Preference.PreferenceItem.MultiSelectListPreference<*> ->
        item.subtitle?.takeUnless { it.contains("%s") }

    is Preference.PreferenceItem.TextPreference ->
        if (item.onClick == null) null else item.subtitle

    is Preference.PreferenceItem.InfoPreference -> null
    else -> item.subtitle
}

@Composable
fun TvSettingsScreen(
    title: String,
    categories: List<TvSettingsCategory>,
    state: TvSettingsState,
    onLabel: String,
    offLabel: String,
    categoryHint: String,
    pickerHint: String,
    modifier: Modifier = Modifier,
) {
    if (categories.isEmpty()) return
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }

    val cat = state.category.coerceIn(categories.indices)
    val rows = key(cat) { flatten(categories[cat].preferences()) }
    val itemRows = remember(rows) { rows.indices.filter { rows[it] is TvRow.Item } }
    val selected = (state.rows[cat] ?: 0).coerceIn(0, max(0, itemRows.size - 1))
    val focusedRow = itemRows.getOrNull(selected)
    val focusedItem = focusedRow?.let { (rows[it] as TvRow.Item).item }
    if (focusedItem == null && state.zone != TvSettingsState.Zone.Categories) {
        state.zone = TvSettingsState.Zone.Categories
    }

    val listState = rememberLazyListState()
    LaunchedEffect(cat, focusedRow) {
        listState.animateScrollToItem(max(0, (focusedRow ?: 0) - 2))
    }

    // Coming back from a screen opened from here: take focus again
    LaunchedEffect(Unit) {
        if (state.zone != TvSettingsState.Zone.Categories) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    fun setSelected(index: Int) {
        state.rows[cat] = index.coerceIn(0, max(0, itemRows.size - 1))
    }

    fun adjustSlider(item: Preference.PreferenceItem.SliderPreference, direction: Int) {
        val range = item.valueRange
        val newValue = (item.preference.get() + direction * sliderStep(item))
            .coerceIn(range.first, range.last)
        scope.launch {
            if (item.onValueChanged(newValue)) item.preference.set(newValue)
        }
    }

    fun activate(item: Preference.PreferenceItem<*, *>) {
        when (item) {
            is Preference.PreferenceItem.SwitchPreference -> {
                val newValue = !item.preference.get()
                scope.launch {
                    if (item.onValueChanged(newValue)) item.preference.set(newValue)
                }
            }

            is Preference.PreferenceItem.ListPreference<*> -> {
                val current = item.preference.get()
                state.picker = max(0, item.entries.keys.indexOf(current))
                state.zone = TvSettingsState.Zone.Picker
            }

            is Preference.PreferenceItem.MultiSelectListPreference<*> -> {
                state.picker = 0
                state.zone = TvSettingsState.Zone.Picker
            }

            is Preference.PreferenceItem.TextPreference -> item.onClick?.invoke()
            else -> Unit
        }
    }

    fun pick(item: Preference.PreferenceItem<*, *>) {
        when (item) {
            is Preference.PreferenceItem.ListPreference<*> -> {
                val choice = item.entries.keys.elementAtOrNull(state.picker) ?: return
                state.zone = TvSettingsState.Zone.Items
                scope.launch {
                    if (item.internalOnValueChanged(choice)) item.internalSet(choice)
                }
            }

            is Preference.PreferenceItem.MultiSelectListPreference<*> -> {
                val choice = item.entries.keys.elementAtOrNull(state.picker) ?: return
                @Suppress("UNCHECKED_CAST")
                val current = (item.preference as PreferenceData<Set<Any?>>).get()
                val newValues = if (choice in current) current - choice else current + choice
                scope.launch {
                    if (item.internalOnValueChanged(newValues)) item.internalSet(newValues)
                }
            }

            else -> state.zone = TvSettingsState.Zone.Items
        }
    }

    fun pickerSize(item: Preference.PreferenceItem<*, *>?): Int = when (item) {
        is Preference.PreferenceItem.ListPreference<*> -> item.entries.size
        is Preference.PreferenceItem.MultiSelectListPreference<*> -> item.entries.size
        else -> 0
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .onFocusChanged { hasFocus = it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val k = event.key
                when (state.zone) {
                    TvSettingsState.Zone.Categories -> when {
                        k == Key.DirectionUp -> {
                            state.category = max(0, cat - 1); true
                        }

                        k == Key.DirectionDown -> {
                            state.category = (cat + 1).coerceAtMost(categories.size - 1); true
                        }

                        k == Key.DirectionRight || k.isOk() -> {
                            if (itemRows.isNotEmpty()) state.zone = TvSettingsState.Zone.Items
                            true
                        }

                        else -> false // LEFT leaves to the app menu
                    }

                    TvSettingsState.Zone.Items -> {
                        val item = focusedItem
                        when {
                            k == Key.DirectionUp -> {
                                setSelected(selected - 1); true
                            }

                            k == Key.DirectionDown -> {
                                setSelected(selected + 1); true
                            }

                            item is Preference.PreferenceItem.SliderPreference &&
                                    (k == Key.DirectionLeft || k == Key.DirectionRight) -> {
                                adjustSlider(item, if (k == Key.DirectionRight) 1 else -1); true
                            }

                            k == Key.DirectionLeft -> {
                                state.zone = TvSettingsState.Zone.Categories; true
                            }

                            k == Key.DirectionRight -> true
                            k.isOk() -> {
                                item?.let { activate(it) }; true
                            }

                            else -> false
                        }
                    }

                    TvSettingsState.Zone.Picker -> {
                        val item = focusedItem
                        when {
                            k == Key.DirectionUp -> {
                                state.picker = max(0, state.picker - 1); true
                            }

                            k == Key.DirectionDown -> {
                                state.picker = (state.picker + 1)
                                    .coerceAtMost(max(0, pickerSize(item) - 1)); true
                            }

                            k == Key.DirectionLeft -> {
                                state.zone = TvSettingsState.Zone.Items; true
                            }

                            k == Key.DirectionRight -> true
                            k.isOk() -> {
                                item?.let { pick(it) }; true
                            }

                            else -> false
                        }
                    }
                }
            }
            .focusable()
    ) {
        // Categories
        Column(
            modifier = Modifier
                .width(280.dp)
                .fillMaxHeight()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 12.dp, bottom = 18.dp)
            )
            categories.forEachIndexed { index, category ->
                CategoryRow(
                    category = category,
                    focused = hasFocus && state.zone == TvSettingsState.Zone.Categories && index == cat,
                    selected = index == cat,
                )
            }
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outlineVariant)
        )

        // Settings of the selected category
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 28.dp, end = 28.dp, top = 24.dp)
            ) {
                Text(
                    text = categories[cat].title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 16.dp, bottom = 12.dp)
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(rows) { index, row ->
                        when (row) {
                            is TvRow.Header -> Text(
                                text = row.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp)
                            )

                            is TvRow.Item -> ItemRow(
                                item = row.item,
                                focused = hasFocus && state.zone != TvSettingsState.Zone.Categories && index == focusedRow,
                                onLabel = onLabel,
                                offLabel = offLabel,
                            )
                        }
                    }
                    item { Spacer(Modifier.height(48.dp)) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = if (state.zone == TvSettingsState.Zone.Categories) categoryHint
                    else helpText(focusedItem) ?: "",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = state.zone == TvSettingsState.Zone.Picker && focusedItem != null,
                modifier = Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally { it } + fadeIn(),
                exit = slideOutHorizontally { it } + fadeOut(),
            ) {
                focusedItem?.let {
                    PickerPanel(
                        item = it,
                        index = state.picker,
                        hint = if (it is Preference.PreferenceItem.MultiSelectListPreference<*>) pickerHint else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun focusColors(focused: Boolean): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return if (focused) scheme.onSurface to scheme.surface else Color.Transparent to scheme.onSurface
}

@Composable
private fun CategoryRow(category: TvSettingsCategory, focused: Boolean, selected: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val scale by animateFloatAsState(if (focused) 1.04f else 1f)
    val background = when {
        focused -> scheme.onSurface
        selected -> scheme.surfaceVariant
        else -> Color.Transparent
    }
    val content = when {
        focused -> scheme.surface
        selected -> scheme.onSurface
        else -> scheme.onSurfaceVariant
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .background(background, RoundedCornerShape(26.dp))
            .padding(horizontal = 16.dp)
    ) {
        Icon(
            painter = category.icon,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = category.title,
            color = content,
            fontSize = 18.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ItemRow(
    item: Preference.PreferenceItem<*, *>,
    focused: Boolean,
    onLabel: String,
    offLabel: String,
) {
    val scheme = MaterialTheme.colorScheme
    val (background, content) = focusColors(focused)
    val secondary = if (focused) scheme.surface.copy(alpha = 0.75f) else scheme.onSurfaceVariant
    val scale by animateFloatAsState(if (focused) 1.015f else 1f)

    if (item is Preference.PreferenceItem.InfoPreference) {
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (focused) content else scheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .background(background, RoundedCornerShape(12.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
        return
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .background(background, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        item.icon?.let {
            Icon(
                painter = it,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(18.dp))
        }
        Text(
            text = item.title,
            color = content,
            fontSize = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(16.dp))
        ItemValue(item, focused, secondary, onLabel, offLabel)
    }
}

@Composable
private fun ItemValue(
    item: Preference.PreferenceItem<*, *>,
    focused: Boolean,
    color: Color,
    onLabel: String,
    offLabel: String,
) {
    val scheme = MaterialTheme.colorScheme
    @Composable
    fun value(text: String) = Text(
        text = text,
        color = color,
        fontSize = 16.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 360.dp)
    )

    when (item) {
        is Preference.PreferenceItem.SwitchPreference -> {
            val checked by item.preference.collectAsState()
            Text(
                text = if (checked) onLabel else offLabel,
                color = if (checked) scheme.onPrimary else if (focused) scheme.surface else scheme.onSurfaceVariant,
                fontSize = 15.sp,
                modifier = Modifier
                    .background(
                        if (checked) scheme.primary else if (focused) scheme.onSurfaceVariant else scheme.surfaceVariant,
                        RoundedCornerShape(50)
                    )
                    .padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        is Preference.PreferenceItem.ListPreference<*> -> {
            @Suppress("UNCHECKED_CAST")
            val current by (item.preference as PreferenceData<Any?>).collectAsState()
            val label = (item.entries as Map<Any?, String>)[current]
                ?: item.internalSubtitleProvider(current, item.entries)
                ?: ""
            value("$label  ›")
        }

        is Preference.PreferenceItem.MultiSelectListPreference<*> -> {
            @Suppress("UNCHECKED_CAST")
            val current by (item.preference as PreferenceData<Set<Any?>>).collectAsState()
            val labels = item.entries.filterKeys { it in current }.values.toList()
            val text = when {
                labels.isEmpty() -> "–"
                labels.size <= 2 -> labels.joinToString()
                else -> labels.take(2).joinToString() + " +${labels.size - 2}"
            }
            value("$text  ›")
        }

        is Preference.PreferenceItem.SliderPreference -> {
            val current by item.preference.collectAsState()
            value("‹  ${item.valueString.takeUnless { it.isNullOrEmpty() } ?: current}  ›")
        }

        is Preference.PreferenceItem.TextPreference -> {
            if (item.onClick == null) item.subtitle?.let { value(it) } else value("›")
        }

        else -> Unit
    }
}

@Composable
private fun PickerPanel(
    item: Preference.PreferenceItem<*, *>,
    index: Int,
    hint: String?,
) {
    val scheme = MaterialTheme.colorScheme
    @Suppress("UNCHECKED_CAST")
    val entries: List<Pair<Any?, String>> = when (item) {
        is Preference.PreferenceItem.ListPreference<*> -> (item.entries as Map<Any?, String>).toList()
        is Preference.PreferenceItem.MultiSelectListPreference<*> -> (item.entries as Map<Any?, String>).toList()
        else -> emptyList()
    }
    val checked: Set<Any?> = when (item) {
        is Preference.PreferenceItem.ListPreference<*> -> {
            @Suppress("UNCHECKED_CAST")
            val current by (item.preference as PreferenceData<Any?>).collectAsState()
            setOf(current)
        }

        is Preference.PreferenceItem.MultiSelectListPreference<*> -> {
            @Suppress("UNCHECKED_CAST")
            val current by (item.preference as PreferenceData<Set<Any?>>).collectAsState()
            current
        }

        else -> emptySet()
    }
    val listState = rememberLazyListState()
    LaunchedEffect(index) {
        listState.animateScrollToItem(max(0, index - 3))
    }

    Column(
        modifier = Modifier
            .width(420.dp)
            .fillMaxHeight()
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 24.dp)
    ) {
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleLarge,
            color = scheme.onSurface,
            modifier = Modifier.padding(start = 12.dp, bottom = 16.dp)
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(entries) { i, (entryKey, label) ->
                val (background, content) = focusColors(i == index)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .background(background, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp)
                ) {
                    Text(
                        text = label,
                        color = content,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (entryKey in checked) {
                        Text(text = "✓", color = if (i == index) content else scheme.primary, fontSize = 20.sp)
                    }
                }
            }
        }
        hint?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 12.dp)
            )
        }
    }
}
