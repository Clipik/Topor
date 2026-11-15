package app.topor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.domain.frequent
import app.topor.core.domain.recent

/** "Последние | Частые": one tap adds the same expense again, dated today. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepeatSheet(vm: EntryViewModel, onDismiss: () -> Unit) {
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    var showFrequent by remember { mutableStateOf(false) }
    val list = remember(expenses, showFrequent) { if (showFrequent) frequent(expenses) else recent(expenses) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ToporColors.surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Последние", selected = !showFrequent, onClick = { showFrequent = false })
                Chip("Частые", selected = showFrequent, onClick = { showFrequent = true })
            }
            if (list.isEmpty()) {
                Box(Modifier.fillMaxWidth().heightIn(min = 160.dp), contentAlignment = Alignment.Center) {
                    Text("Пока нечего повторять", color = ToporColors.textDim, fontSize = 15.sp)
                }
            } else {
                LazyColumn(Modifier.padding(top = 8.dp).heightIn(max = 420.dp)) {
                    items(list, key = { it.id }) { e ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { vm.repeat(e); onDismiss() }
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CategoryIcon(e.category, size = 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.title, color = ToporColors.text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(e.category.title, color = ToporColors.textDim, fontSize = 13.sp)
                            }
                            Text(money(e.amount, e.currency), color = ToporColors.text, fontSize = 17.sp)
                        }
                    }
                }
            }
        }
    }
}
