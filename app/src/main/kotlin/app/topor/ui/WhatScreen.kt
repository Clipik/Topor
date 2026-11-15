package app.topor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.domain.Category
import app.topor.core.domain.Recurring
import app.topor.core.domain.parseAmount

/** Step two: what the money went on. An empty field accepts the grey suggestion. */
@Composable
fun WhatScreen(vm: EntryViewModel, onBack: () -> Unit, onSaved: () -> Unit) {
    val focus = LocalFocusManager.current
    val amount by vm.amountText.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    val text by vm.whatText.collectAsStateWithLifecycle()
    val suggestion by vm.suggestion.collectAsStateWithLifecycle()
    val guess by vm.guess.collectAsStateWithLifecycle()
    val categoryOverride by vm.categoryOverride.collectAsStateWithLifecycle()
    val recurring by vm.recurring.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()

    var pickCategory by remember { mutableStateOf(false) }

    val found = (guess as? Guess.Found)?.entry
    val category: Category = categoryOverride ?: found?.category ?: Category.NONE
    val hasTitle = text.isNotBlank() || !suggestion.isNullOrBlank()

    fun save() {
        if (!hasTitle) return
        focus.clearFocus()
        vm.save(onSaved)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(ToporColors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.Back, onClick = { focus.clearFocus(); onBack() }, size = 52.dp, description = "Назад")
            Spacer(Modifier.width(16.dp))
            Text(
                parseAmount(amount)?.let { money(it, currency) }.orEmpty(),
                color = ToporColors.text,
                fontSize = 28.sp,
                fontWeight = FontWeight.Light,
            )
        }

        // Scrolls when the keyboard and the period slider leave too little room.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(40.dp))

            Field(
                value = text,
                onValueChange = { vm.whatText.value = it.take(80) },
                placeholder = suggestion ?: "На что?",
                imeAction = ImeAction.Done,
                onImeAction = { save() },
                fontSize = 26,
                modifier = Modifier.heightIn(min = 92.dp),
            )

            if (hasTitle) {
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryPill(
                        category = category,
                        loading = guess is Guess.Loading && categoryOverride == null,
                        onClick = { pickCategory = true },
                    )
                }
            }

            RecurringSwitch(recurring, onChange = { vm.recurring.value = it }, modifier = Modifier.padding(top = 12.dp))
            if (recurring) {
                PeriodSlider(period, onChange = { vm.period.value = it }, modifier = Modifier.padding(top = 12.dp))
                val next = Recurring(title = "", amount = 0.0, currency = currency, category = category, period = period, start = java.time.LocalDate.now()).occurrence(1)
                Text(
                    "Сегодняшняя запишется сейчас, следующая — ${next.numeric()}, дальше сама",
                    color = ToporColors.textDim,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.End) {
            CircleButton(
                Icons.Next,
                onClick = { save() },
                background = ToporColors.accent,
                tint = ToporColors.bg,
                enabled = hasTitle,
                description = "Сохранить",
            )
        }
    }

    if (pickCategory) {
        CategoryPickerDialog(
            selected = category,
            onPick = { vm.categoryOverride.value = it; pickCategory = false },
            onDismiss = { pickCategory = false },
        )
    }
}

/** "Постоянная трата" with a switch; the whole row is tappable. */
@Composable
fun RecurringSwitch(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ToporColors.surface)
            .clickable { onChange(!on) }
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Постоянная трата", color = if (on) ToporColors.text else ToporColors.textDim, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = on,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ToporColors.bg,
                checkedTrackColor = ToporColors.accent,
                uncheckedThumbColor = ToporColors.textDim,
                uncheckedTrackColor = ToporColors.surfaceHigh,
                uncheckedBorderColor = ToporColors.surfaceHigh,
            ),
        )
    }
}

@Composable
private fun CategoryPill(category: Category, loading: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ToporColors.surface)
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIcon(category, size = 30.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            if (loading) "…" else category.title,
            color = if (category != Category.NONE) ToporColors.text else ToporColors.textDim,
            fontSize = 15.sp,
        )
    }
}
