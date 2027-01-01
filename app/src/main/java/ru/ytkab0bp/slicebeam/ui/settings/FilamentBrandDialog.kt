package ru.ytkab0bp.slicebeam.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.config.FilamentCatalog
import ru.ytkab0bp.slicebeam.utils.tr

/** First the manufacturer, then its filament. A brand that is missing can be typed in. */
@Composable
internal fun FilamentBrandDialog(onDismiss: () -> Unit, onChosen: (FilamentCatalog.Entry) -> Unit) =
    FilamentBrandContent(remember { FilamentCatalog.get() }, onDismiss, onChosen)

@Composable
internal fun FilamentBrandContent(catalog: FilamentCatalog, onDismiss: () -> Unit, onChosen: (FilamentCatalog.Entry) -> Unit,
                                  startBrand: String? = null) {
    var search by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf(startBrand) }
    val chosen = brand
    val typed = search.trim()
    val entries = if (chosen == null) emptyList() else catalog.brands[chosen] ?: catalog.materials.map { FilamentCatalog.own(chosen, it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(chosen ?: tr("Hersteller wählen")) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (chosen == null) OutlinedTextField(
                    value = search,
                    onValueChange = { search = it.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Suchen oder eigene Marke eingeben")) },
                ) else Text(
                    if (catalog.brands.containsKey(chosen)) tr("Temperaturen vom Hersteller, Lüfter und Fluss von deinem Drucker.")
                    else tr("Diese Marke steht nicht in der Liste. Die Temperaturen sind übliche Werte, vergleiche sie mit der Rolle."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.5f)) {
                    if (chosen == null) {
                        if (typed.isNotEmpty() && catalog.brands.keys.none { it.equals(typed, ignoreCase = true) }) item(key = "own") {
                            BrandRow(tr("Eigene Marke: {0}", typed), null) { brand = typed }
                        }
                        items(matching(catalog, typed), key = { "b_$it" }) { name ->
                            BrandRow(name, tr("{0} Filamente", catalog.brands.getValue(name).size)) { brand = name }
                        }
                    } else items(entries, key = { "f_" + it.name }) { entry ->
                        BrandRow(entry.name, tr("{0} · Düse {1} °C · Bett {2} °C", entry.material, entry.nozzle, entry.bed)) { onChosen(entry) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
        dismissButton = if (chosen == null) null else ({ TextButton(onClick = { brand = null }) { Text(tr("Anderer Hersteller")) } }),
    )
}

/** Brands whose name, or one of whose filaments, contains [text]. */
internal fun matching(catalog: FilamentCatalog, text: String): List<String> =
    if (text.isBlank()) catalog.brands.keys.toList()
    else catalog.brands.filter { (brand, list) -> brand.contains(text, true) || list.any { it.name.contains(text, true) } }.keys
        .sortedByDescending { it.startsWith(text, true) }

@Composable
private fun BrandRow(title: String, detail: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp)) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    HorizontalDivider()
}
