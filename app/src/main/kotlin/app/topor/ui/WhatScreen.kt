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
import androidx.compose.foundation.shape.RoundedCornerShape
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
    val lifeOverride by vm.lifeOverride.collectAsStateWithLifecycle()

    var pickCategory by remember { mutableStateOf(false) }
    var pickLife by remember { mutableStateOf(false) }

    val found = (guess as? Guess.Found)?.entry
    val category: Category = categoryOverride ?: found?.category ?: Category.NONE
    val life: Int? = lifeOverride.let { if (it != null) it.months else found?.lifeMonths }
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

        Spacer(Modifier.height(56.dp))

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
                HintPill(
                    text = if (guess is Guess.Loading && categoryOverride == null) "…" else category.title,
                    strong = category != Category.NONE,
                    onClick = { pickCategory = true },
                )
                HintPill(
                    text = life?.let { "служит ${lifeLabel(it)}" } ?: "срок службы",
                    strong = life != null,
                    onClick = { pickLife = true },
                )
            }
        }

        Spacer(Modifier.weight(1f))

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
        PickerDialog(
            title = "Категория",
            options = CATEGORY_CHOICES,
            label = { it.title },
            selected = category,
            onPick = { vm.categoryOverride.value = it; pickCategory = false },
            onDismiss = { pickCategory = false },
        )
    }
    if (pickLife) {
        PickerDialog(
            title = "Срок службы",
            options = LIFE_CHOICES,
            label = ::lifeChoiceLabel,
            selected = life,
            onPick = { vm.lifeOverride.value = LifeChoice(it); pickLife = false },
            onDismiss = { pickLife = false },
        )
    }
}

@Composable
private fun HintPill(text: String, strong: Boolean, onClick: () -> Unit) {
    Text(
        text,
        color = if (strong) ToporColors.text else ToporColors.textDim,
        fontSize = 15.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ToporColors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    )
}
