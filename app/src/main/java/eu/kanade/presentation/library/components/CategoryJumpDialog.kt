package eu.kanade.presentation.library.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.category.visualName
import tachiyomi.core.common.util.lang.compareToWithCollator
import tachiyomi.domain.category.model.Category

/**
 * Fork (personal use, V2): quick jump for categories.
 *
 * Boss has 2055 manga in dozens of by-author categories, and the top tab row
 * only scrolls sideways, so finding one group meant swiping a long way.
 * This dialog lists every category sorted by name, with a search field and
 * the manga count per category; tapping a row jumps straight to that tab.
 * The existing tab row is untouched.
 */
@Composable
fun CategoryJumpDialog(
    categories: List<Category>,
    getItemCountForCategory: (Category) -> Int?,
    onDismissRequest: () -> Unit,
    onCategorySelected: (Int) -> Unit,
) {
    var query by remember { mutableStateOf("") }

    // Sorted by display name (system category shows as its display name,
    // e.g. "默认"). Recomputed on each composition — the list is small
    // (tens of categories), so this is cheap.
    val entries = categories
        .mapIndexed { index, category -> index to category.visualName }
        .sortedWith { a, b -> a.second.compareToWithCollator(b.second) }
        .filter { (_, name) -> query.isBlank() || name.contains(query, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = "全部分组")
        },
        text = {
            Column {
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(text = "搜索分组") },
                    singleLine = true,
                )
                if (entries.isEmpty()) {
                    Text(
                        text = "没有找到分组",
                        modifier = Modifier.padding(top = 16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .padding(top = 8.dp),
                    ) {
                        items(entries, key = { (index, _) -> categories[index].id }) { (index, name) ->
                            val category = categories[index]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onCategorySelected(index) }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = name,
                                    modifier = Modifier.weight(1f),
                                )
                                getItemCountForCategory(category)?.let { count ->
                                    Text(
                                        text = "$count 本",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = "取消")
            }
        },
    )
}
