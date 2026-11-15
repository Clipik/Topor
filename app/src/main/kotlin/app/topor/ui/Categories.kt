package app.topor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.domain.Category
import app.topor.core.domain.Period
import app.topor.data.repo
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Colours an own category can take; bright enough to read on the dark background. */
val CATEGORY_COLORS: List<Long> = listOf(
    0xFFFF9F0A, 0xFFFFD60A, 0xFF30D158, 0xFF66D4CF, 0xFF64D2FF, 0xFF0A84FF,
    0xFF5E5CE6, 0xFFBF5AF2, 0xFFFF375F, 0xFFFF453A, 0xFFAC8E68, 0xFF8E8E93,
)

/** Icons offered for an own category ("help" is kept for "без категории"). */
val CATEGORY_ICON_CHOICES: List<String> = Icons.categoryIcons.keys.filter { it != "help" }

val Category.tint: Color get() = Color(color)

/** The category's icon on a soft disc of its colour. */
@Composable
fun CategoryIcon(icon: String, color: Long, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Box(
        modifier.size(size).clip(CircleShape).background(Color(color).copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.category(icon), null, tint = Color(color), modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
fun CategoryIcon(c: Category, modifier: Modifier = Modifier, size: Dp = 32.dp) = CategoryIcon(c.icon, c.color, modifier, size)

/** A labelled row, like [Choice], showing a category with its icon. */
@Composable
fun CategoryChoice(category: Category, onClick: () -> Unit) {
    Column {
        Text("Категория", color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ToporColors.surface)
                .clickable(onClick = onClick)
                .heightIn(min = 52.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryIcon(category)
            Spacer(Modifier.width(12.dp))
            Text(category.title, color = ToporColors.text, fontSize = 17.sp)
        }
    }
}

/**
 * Every category with its icon, and at the very end a field for a new one of the user's own.
 * Once something is typed there, an icon and a colour can be chosen before adding it.
 */
@Composable
fun CategoryPickerDialog(selected: Category?, onPick: (Category) -> Unit, onDismiss: () -> Unit) {
    val repo = LocalContext.current.repo
    val scope = rememberCoroutineScope()
    val all by repo.categories.collectAsStateWithLifecycle(Category.entries)

    var newTitle by remember { mutableStateOf("") }
    var newIcon by remember { mutableStateOf("tag") }
    var newColor by remember { mutableStateOf(CATEGORY_COLORS.first()) }

    fun add() {
        val title = newTitle.trim()
        if (title.isEmpty()) return
        // The same name twice is the same category.
        all.firstOrNull { it.title.equals(title, ignoreCase = true) }?.let { onPick(it); return }
        val c = Category.create(title, newIcon, newColor)
        scope.launch {
            repo.addCategory(c)
            onPick(c)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ToporColors.surface,
        title = { Text("Категория", color = ToporColors.text, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (c in all) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(c) }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryIcon(c)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            c.title,
                            color = if (c == selected) ToporColors.accent else ToporColors.text,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Field(
                    value = newTitle,
                    onValueChange = { newTitle = it.take(30) },
                    placeholder = "Своя категория",
                    onImeAction = { add() },
                    modifier = Modifier.padding(top = 8.dp),
                    leading = {
                        CategoryIcon(newIcon, newColor, size = 28.dp)
                        Spacer(Modifier.width(10.dp))
                    },
                )
                if (newTitle.isNotBlank()) {
                    Text("Значок", color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp))
                    Grid(CATEGORY_ICON_CHOICES, columns = 6) { key ->
                        val on = key == newIcon
                        Box(
                            Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (on) ToporColors.surfaceHigh else Color.Transparent)
                                .clickable { newIcon = key }
                                .semantics { contentDescription = "Значок $key" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.category(key), null, tint = if (on) Color(newColor) else ToporColors.textDim, modifier = Modifier.size(22.dp))
                        }
                    }
                    Text("Цвет", color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp))
                    Grid(CATEGORY_COLORS, columns = 6) { color ->
                        Box(Modifier.aspectRatio(1f).clickable { newColor = color }, contentAlignment = Alignment.Center) {
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(color))
                                    .then(if (color == newColor) Modifier.border(2.dp, ToporColors.text, CircleShape) else Modifier),
                            )
                        }
                    }
                    PrimaryButton("Добавить", onClick = { add() }, modifier = Modifier.padding(top = 14.dp))
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun <T> Grid(items: List<T>, columns: Int, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in items.chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (item in row) Box(Modifier.weight(1f)) { cell(item) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * How often a payment comes back, from every day to every year. The thumb snaps to each stop
 * and the phone ticks as it passes one.
 */
@Composable
fun PeriodSlider(period: Period, onChange: (Period) -> Unit, modifier: Modifier = Modifier) {
    val stops = Period.entries
    val haptic = LocalHapticFeedback.current
    Column(modifier) {
        Text(period.title, color = ToporColors.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 4.dp))
        Slider(
            value = period.ordinal.toFloat(),
            onValueChange = { v ->
                val p = stops[v.roundToInt().coerceIn(0, stops.lastIndex)]
                if (p != period) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onChange(p)
                }
            },
            valueRange = 0f..stops.lastIndex.toFloat(),
            steps = stops.size - 2,
            colors = SliderDefaults.colors(
                thumbColor = ToporColors.accent,
                activeTrackColor = ToporColors.accent,
                inactiveTrackColor = ToporColors.surfaceHigh,
                activeTickColor = ToporColors.bg,
                inactiveTickColor = ToporColors.textDim,
            ),
            modifier = Modifier.semantics { contentDescription = "Как часто" },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text(stops.first().short, color = ToporColors.textDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(stops.last().short, color = ToporColors.textDim, fontSize = 12.sp)
        }
    }
}
