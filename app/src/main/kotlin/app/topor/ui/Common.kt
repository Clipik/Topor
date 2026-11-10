package app.topor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

// ---------- formatting ----------

/** "1 500", "12,50": whole numbers without decimals, a thin space between thousands. */
fun money(v: Double): String {
    val cents = (abs(v) * 100).roundToLong()
    val whole = (cents / 100).toString().reversed().chunked(3).joinToString(" ").reversed()
    val frac = cents % 100
    val sign = if (v < 0 && cents != 0L) "−" else ""
    return if (frac == 0L) "$sign$whole" else "$sign$whole,${frac.toString().padStart(2, '0')}"
}

fun money(v: Double, c: Currency): String = "${money(v)} ${c.sign}"

/** Amount as the user would type it back into a field. */
fun plain(v: Double): String = if (v == Math.floor(v) && abs(v) < 1e12) v.toLong().toString() else v.toString().replace('.', ',')

private val ru = Locale("ru")
private val dayMonth = DateTimeFormatter.ofPattern("d MMMM", ru)
private val dayMonthYear = DateTimeFormatter.ofPattern("d MMMM yyyy", ru)
private val numeric = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val shortNumeric = DateTimeFormatter.ofPattern("dd.MM")

fun LocalDate.human(today: LocalDate = LocalDate.now()): String = when {
    this == today -> "Сегодня"
    this == today.minusDays(1) -> "Вчера"
    year == today.year -> format(dayMonth)
    else -> format(dayMonthYear)
}

fun LocalDate.numeric(): String = format(numeric)
fun LocalDate.shortNumeric(): String = format(shortNumeric)

fun plural(n: Int, one: String, few: String, many: String): String {
    val m100 = n % 100
    val m10 = n % 10
    return when {
        m100 in 11..14 -> many
        m10 == 1 -> one
        m10 in 2..4 -> few
        else -> many
    }
}

/** "6 мес.", "1 год", "5 лет". */
fun lifeLabel(months: Int): String =
    if (months % 12 == 0) (months / 12).let { "$it ${plural(it, "год", "года", "лет")}" } else "$months мес."

/** Service-life choices offered in pickers, in months; null means "not a durable purchase". */
val LIFE_CHOICES: List<Int?> = listOf(null, 6, 12, 24, 36, 60, 84, 120)

fun lifeChoiceLabel(months: Int?): String = months?.let(::lifeLabel) ?: "без срока службы"

fun Currency.next(): Currency = Currency.entries[(ordinal + 1) % Currency.entries.size]

// ---------- building blocks ----------

/** A secondary screen: back arrow, title, content. */
@Composable
fun Screen(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(ToporColors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.Back, onClick = onBack, size = 44.dp, description = "Назад")
            Spacer(Modifier.width(12.dp))
            Text(title, color = ToporColors.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

@Composable
fun CircleButton(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    background: Color = ToporColors.surfaceHigh,
    tint: Color = ToporColors.text,
    enabled: Boolean = true,
    description: String? = null,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (enabled) background else ToporColors.surface)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (enabled) tint else ToporColors.textDim, modifier = Modifier.size(size * 0.4f))
    }
}

/** A grey strip with a message and an optional accent action; the whole strip is tappable. */
@Composable
fun Notice(
    text: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ToporColors.surface)
            .then(if (onAction != null) Modifier.clickable(onClick = onAction) else Modifier)
            .padding(start = 16.dp, end = 6.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = ToporColors.textDim, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        if (action != null) {
            Text(action, color = ToporColors.accent, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 10.dp))
        }
        if (onDismiss != null) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                Icon(Icons.Close, "Скрыть", tint = ToporColors.textDim, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** A text field on a grey surface. The keyboard opens only when the user taps it. */
@Composable
fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: (() -> Unit)? = null,
    secret: Boolean = false,
    fontSize: Int = 17,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier) {
        if (label != null) {
            Text(label, color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ToporColors.surface)
                .padding(horizontal = 16.dp)
                .heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) leading()
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                singleLine = true,
                textStyle = TextStyle(color = ToporColors.text, fontSize = fontSize.sp),
                cursorBrush = SolidColor(ToporColors.accent),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (secret) KeyboardType.Password else keyboardType,
                    imeAction = imeAction,
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = !secret && keyboardType == KeyboardType.Text,
                ),
                keyboardActions = KeyboardActions(onAny = { onImeAction?.invoke() }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(placeholder, color = ToporColors.textDim, fontSize = fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                },
            )
            if (trailing != null) trailing()
        }
    }
}

/** The currency of an amount as a Lucide-style icon; a tap switches to the next currency. */
@Composable
fun CurrencyToggle(currency: Currency, onClick: () -> Unit, modifier: Modifier = Modifier, boxSize: Dp = 44.dp, iconSize: Dp = 22.dp) {
    Box(
        modifier
            .size(boxSize)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.currency(currency), "Валюта ${currency.sign}", tint = ToporColors.accent, modifier = Modifier.size(iconSize))
    }
}

/** Keeps only what can be part of an amount. */
fun amountInput(text: String): String = text.filter { it.isDigit() || it == ',' || it == '.' }.take(12)

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, accent: Boolean = true) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled && accent) ToporColors.accent else ToporColors.surfaceHigh)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = when {
                !enabled -> ToporColors.textDim
                accent -> ToporColors.bg
                else -> ToporColors.text
            },
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** A small tappable pill: currency switch, period switch, tabs. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) ToporColors.surfaceHigh else ToporColors.surface)
            .clickable(onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) ToporColors.accent else ToporColors.textDim, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = ToporColors.textDim, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp, start = 4.dp))
}

/** Pick one option from a short list. */
@Composable
fun <T> PickerDialog(title: String, options: List<T>, label: (T) -> String, selected: T?, onPick: (T) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ToporColors.surface,
        title = { Text(title, color = ToporColors.text, fontSize = 18.sp) },
        text = {
            // Long lists (categories) must scroll on small screens.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (o in options) {
                    Text(
                        label(o),
                        color = if (o == selected) ToporColors.accent else ToporColors.text,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(o) }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ToporColors.surface,
        title = { Text(title, color = ToporColors.text, fontSize = 18.sp) },
        text = { Text(text, color = ToporColors.textDim, fontSize = 15.sp) },
        confirmButton = {
            Text(confirm, color = ToporColors.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onConfirm).padding(12.dp))
        },
        dismissButton = {
            Text("Отмена", color = ToporColors.textDim, fontSize = 16.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(12.dp))
        },
    )
}

val CATEGORY_CHOICES: List<Category> = Category.entries.toList()

@Composable
fun RowSpaced(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}
