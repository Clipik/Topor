package app.topor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.domain.Currency
import app.topor.core.domain.Forecast
import app.topor.core.domain.byCategory
import app.topor.core.domain.dailySeries
import app.topor.core.domain.forecast
import app.topor.data.repo
import java.time.LocalDate

private val PERIODS = listOf(7, 30, 90)

/** Spending per day (durable purchases spread over their life), the forecast, and the split by category. */
@Composable
fun ChartScreen(onBack: () -> Unit, onSettings: () -> Unit) {
    val repo = LocalContext.current.repo
    val expenses by repo.expenses.collectAsStateWithLifecycle(emptyList())
    val topUps by repo.topUps.collectAsStateWithLifecycle(emptyList())
    val currency by repo.settings.currency.collectAsStateWithLifecycle(Currency.THB)
    var period by rememberSaveable { mutableIntStateOf(30) }

    val today = LocalDate.now()
    val from = today.minusDays(period - 1L)
    val series = remember(expenses, period, currency, today) { dailySeries(expenses, from, today, currency) }
    val categories = remember(expenses, period, currency, today) {
        byCategory(expenses, from, today, currency).toList().sortedByDescending { it.second }
    }
    val outlook = remember(expenses, topUps, currency, today) { forecast(topUps, expenses, today, currency) }
    val total = series.sumOf { it.second }
    val peak = series.maxOfOrNull { it.second } ?: 0.0

    Screen("График", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            // Forecast
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ToporColors.surface)
                    .then(if (outlook is Forecast.NoBudget) Modifier.clickable(onClick = onSettings) else Modifier)
                    .padding(18.dp),
            ) {
                when (outlook) {
                    is Forecast.Lasts -> {
                        Text(
                            if (outlook.days == 0) "Запас закончился" else "Хватит на ${outlook.days} ${plural(outlook.days, "день", "дня", "дней")}",
                            color = ToporColors.text,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (outlook.days > 0) {
                            Text("до ${outlook.until.numeric()}", color = ToporColors.accent, fontSize = 17.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        Text(
                            "остаток ${money(outlook.balance, currency)} · в день ${money(outlook.perDay, currency)}",
                            color = ToporColors.textDim,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    Forecast.NotEnoughData -> {
                        Text("Мало данных для прогноза", color = ToporColors.text, fontSize = 20.sp)
                        Text("Нужна хотя бы неделя трат", color = ToporColors.textDim, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    Forecast.NoBudget -> {
                        Text("Задайте запас денег", color = ToporColors.text, fontSize = 20.sp)
                        Text("в настройках — и здесь появится прогноз", color = ToporColors.accent, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }

            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (p in PERIODS) Chip("$p дней", selected = period == p, onClick = { period = p })
            }

            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Всего", color = ToporColors.textDim, fontSize = 13.sp)
                    Text(money(total, currency), color = ToporColors.text, fontSize = 20.sp)
                }
                Column(Modifier.weight(1f)) {
                    Text("В среднем в день", color = ToporColors.textDim, fontSize = 13.sp)
                    Text(money(total / period, currency), color = ToporColors.text, fontSize = 20.sp)
                }
            }

            Canvas(Modifier.fillMaxWidth().height(160.dp).padding(top = 8.dp)) {
                val n = series.size
                if (n == 0) return@Canvas
                val slot = size.width / n
                val barWidth = (slot * 0.7f).coerceAtLeast(1f)
                val radius = CornerRadius(minOf(barWidth / 2, 6f))
                series.forEachIndexed { i, (_, value) ->
                    val h = if (peak > 0) (value / peak).toFloat() * size.height else 0f
                    val visible = if (value > 0) h.coerceAtLeast(2f) else 2f
                    drawRoundRect(
                        color = when {
                            value <= 0 -> ToporColors.surface
                            i == n - 1 -> ToporColors.accent
                            else -> ToporColors.surfaceHigh
                        },
                        topLeft = Offset(i * slot + (slot - barWidth) / 2, size.height - visible),
                        size = Size(barWidth, visible),
                        cornerRadius = radius,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(from.shortNumeric(), color = ToporColors.textDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("макс. ${money(peak, currency)}", color = ToporColors.textDim, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text("сегодня", color = ToporColors.textDim, fontSize = 12.sp)
            }

            if (categories.isNotEmpty()) {
                SectionTitle("По категориям")
                for ((category, value) in categories) {
                    val share = if (total > 0) (value / total).toFloat().coerceIn(0f, 1f) else 0f
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            CategoryIcon(category, size = 28.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(category.title, color = ToporColors.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            Text("${money(value, currency)} · ${(share * 100).toInt()}%", color = ToporColors.textDim, fontSize = 15.sp)
                        }
                        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(ToporColors.surface)) {
                            Box(Modifier.fillMaxWidth(share).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(category.tint))
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
