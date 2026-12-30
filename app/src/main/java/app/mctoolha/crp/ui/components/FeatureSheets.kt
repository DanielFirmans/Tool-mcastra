package app.mctoolha.crp.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mctoolha.crp.data.PinEntity
import app.mctoolha.crp.data.ShaderQuality
import app.mctoolha.crp.data.TimeOfDay
import app.mctoolha.crp.data.UserPreferences
import app.mctoolha.crp.data.WeatherMode
import app.mctoolha.crp.model.McCatalog
import app.mctoolha.crp.ui.icons.PixelSprites
import app.mctoolha.crp.ui.theme.ThemeMode
import app.mctoolha.crp.viewmodel.ActiveSheet
import app.mctoolha.crp.viewmodel.MapUiState
import app.mctoolha.crp.viewmodel.MapViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeatureBottomSheetHost(
    ui: MapUiState,
    prefs: UserPreferences,
    pins: List<PinEntity>,
    vm: MapViewModel
) {
    if (ui.activeSheet == ActiveSheet.NONE) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { vm.closeSheet() },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            when (ui.activeSheet) {
                ActiveSheet.SEED -> SeedSettingsSheet(ui, vm)
                ActiveSheet.VERSIONS -> VersionPickerSheet(ui, vm)
                ActiveSheet.FIND -> FindSheet(ui, vm)
                ActiveSheet.STRUCTURES -> StructuresSheet(ui, vm)
                ActiveSheet.LOOT -> LootSheet(ui, vm)
                ActiveSheet.BIOMES -> BiomesSheet(ui, vm)
                ActiveSheet.PINS -> PinsSheet(pins, vm)
                ActiveSheet.DISPLAY -> DisplayAndThemeSheet(ui, prefs, vm)
                ActiveSheet.GOTO -> GoToSheet(ui, vm)
                ActiveSheet.SLIME -> SlimeBaseSheet(ui, prefs, vm)
                ActiveSheet.NONE -> Unit
            }
        }
    }
}

@Composable
private fun SheetHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
            }
            Spacer(Modifier.width(4.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SeedSettingsSheet(ui: MapUiState, vm: MapViewModel) {
    val seedText = ui.seedInputDraft
    var isBedrock by remember(ui.isBedrock) { mutableStateOf(ui.isBedrock) }
    var versionLabel by remember(ui.versionLabel) { mutableStateOf(ui.versionLabel) }
    var largeBiomes by remember(ui.largeBiomes) { mutableStateOf(ui.largeBiomes) }

    SheetHeader("Pengaturan Seed & Dunia", "100% offline • Java & Bedrock")

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = seedText,
            onValueChange = { vm.updateSeedDraft(it) },
            label = { Text("World Seed (angka atau teks)") },
            trailingIcon = {
                IconButton(onClick = { vm.randomizeSeed() }) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = "Acak Seed")
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.fillMaxWidth()
        )

        // Edition pill segmented
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = !isBedrock,
                onClick = {
                    isBedrock = false
                    versionLabel = McCatalog.javaVersions.first().label
                    vm.loadWorld(seedText, false, versionLabel, largeBiomes)
                },
                label = { Text("Java Edition") },
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(48.dp)
            )
            FilterChip(
                selected = isBedrock,
                onClick = {
                    isBedrock = true
                    versionLabel = McCatalog.bedrockVersions.first().label
                    vm.loadWorld(seedText, true, versionLabel, largeBiomes)
                },
                label = { Text("Bedrock Edition") },
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(48.dp)
            )
        }

        if (isBedrock) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Catatan Bedrock: Slime Chunk memakai algoritma Bedrock asli. Struktur masih mengikuti generator Java (cubiomes).",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // Material You Version Picker Trigger
        val curVer = McCatalog.resolveVersion(isBedrock, versionLabel)
        Surface(
            onClick = { vm.setActiveSheet(ActiveSheet.VERSIONS) },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Versi (${if (isBedrock) "Bedrock" else "Java"})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = buildString {
                            append(curVer.label)
                            if (curVer.tag.isNotEmpty()) append(" (${curVer.tag})")
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace
                    )
                }
                if (curVer.supports3D) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Text(
                            "3D",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Pilih versi")
            }
        }

        // World Type pill toggle
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = !largeBiomes,
                onClick = {
                    largeBiomes = false
                    vm.loadWorld(seedText, isBedrock, versionLabel, false)
                },
                label = { Text("Default") },
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(48.dp)
            )
            FilterChip(
                selected = largeBiomes,
                onClick = {
                    largeBiomes = true
                    vm.loadWorld(seedText, isBedrock, versionLabel, true)
                },
                label = { Text("Large Biomes") },
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(48.dp)
            )
        }

        Button(
            onClick = { vm.loadWorld(seedText, isBedrock, versionLabel, largeBiomes) },
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text("Load Seed", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun VersionPickerSheet(ui: MapUiState, vm: MapViewModel) {
    var query by remember { mutableStateOf("") }
    val versions = if (ui.isBedrock) McCatalog.bedrockVersions else McCatalog.javaVersions
    val filtered = remember(query, versions) {
        if (query.isBlank()) versions
        else versions.filter { it.label.contains(query, ignoreCase = true) || it.tag.contains(query, ignoreCase = true) }
    }

    SheetHeader(
        title = "Pilih Versi (${if (ui.isBedrock) "Bedrock" else "Java"})",
        subtitle = "${versions.size} grup versi didukung",
        onBack = { vm.setActiveSheet(ActiveSheet.SEED) }
    )

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("Cari versi (mis. 1.21, 1.18, 26)...") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
    )

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.heightIn(max = 380.dp)
    ) {
        items(filtered) { item ->
            val selected = item.label == ui.versionLabel
            Surface(
                onClick = {
                    vm.loadWorld(ui.seedInputDraft, ui.isBedrock, item.label, ui.largeBiomes)
                    vm.setActiveSheet(ActiveSheet.SEED)
                },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = item.label,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.tag.isNotEmpty()) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Text(
                                item.tag,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            if (item.supports3D) "3D" else "2D",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FindSheet(ui: MapUiState, vm: MapViewModel) {
    var findMode by remember { mutableStateOf("Structure") }
    val dimStructures = remember(ui.dimension) { McCatalog.structures.filter { it.dim == ui.dimension } }
    val dimBiomes = remember(ui.dimension) { McCatalog.biomes.filter { it.dim == ui.dimension } }
    var selectedStruct by remember(ui.dimension) { mutableStateOf(dimStructures.firstOrNull()) }
    var selectedBiome by remember(ui.dimension) { mutableStateOf(dimBiomes.firstOrNull()) }
    var villageFilter by remember { mutableIntStateOf(-1) }
    var fromX by remember { mutableStateOf(ui.centerX.roundToInt().toString()) }
    var fromZ by remember { mutableStateOf(ui.centerZ.roundToInt().toString()) }

    SheetHeader("Find ${findMode.lowercase()}", "${ui.dimension.label} • Pencarian cepat offline")

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(
                selected = findMode == "Biome",
                onClick = { findMode = "Biome" },
                label = { Text("Biome") },
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(48.dp)
            )
            FilterChip(
                selected = findMode == "Structure",
                onClick = { findMode = "Structure" },
                label = { Text("Structure") },
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(48.dp)
            )
        }

        if (findMode == "Structure") {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.heightIn(max = 175.dp)
            ) {
                items(dimStructures) { st ->
                    val active = selectedStruct?.cubiomesType == st.cubiomesType
                    Surface(
                        onClick = { selectedStruct = st },
                        shape = RoundedCornerShape(16.dp),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Image(
                                bitmap = PixelSprites.get(st.key),
                                contentDescription = st.name,
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(st.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (active) Icon(Icons.Rounded.Check, contentDescription = null)
                        }
                    }
                }
            }

            // Village type 2-column grid
            if (selectedStruct?.key == "village") {
                Text("Village type", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val rows = McCatalog.villageFilterBiomes.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { (label, bId) ->
                                val active = villageFilter == bId
                                Surface(
                                    onClick = { villageFilter = bId },
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 14.dp)) {
                                        Text(label, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.heightIn(max = 220.dp)
            ) {
                items(dimBiomes) { bm ->
                    val active = selectedBiome?.id == bm.id
                    Surface(
                        onClick = { selectedBiome = bm },
                        shape = RoundedCornerShape(16.dp),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(bm.argb))
                                    .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(bm.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (active) Icon(Icons.Rounded.Check, contentDescription = null)
                        }
                    }
                }
            }
        }

        // Search origin X / Z
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = fromX,
                onValueChange = { fromX = it },
                label = { Text("Search from X") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = fromZ,
                onValueChange = { fromZ = it },
                label = { Text("Search from Z") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
        }

        if (ui.isSearching) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {},
                    enabled = false,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).height(52.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Mencari...")
                }
                Button(
                    onClick = { vm.cancelSearch() },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop")
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
            }
        } else {
            Button(
                onClick = {
                    val ox = fromX.toIntOrNull() ?: 0
                    val oz = fromZ.toIntOrNull() ?: 0
                    if (findMode == "Structure") {
                        selectedStruct?.let { vm.findNearestStructure(it.cubiomesType, ox, oz, villageFilter) }
                    } else {
                        selectedBiome?.let { vm.findNearestBiome(it.id, it.name, ox, oz) }
                    }
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Find nearest")
            }
        }
    }
}

@Composable
private fun StructuresSheet(ui: MapUiState, vm: MapViewModel) {
    var query by remember { mutableStateOf("") }
    val dimList = remember(ui.dimension, query) {
        McCatalog.structures.filter {
            it.dim == ui.dimension &&
                (query.isBlank() || it.name.contains(query, ignoreCase = true) || it.subtitle.contains(query, ignoreCase = true))
        }
    }

    SheetHeader("Structures", "${ui.dimension.label} • ${dimList.size} struktur")

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
    ) {
        FilledTonalButton(onClick = { vm.setStructuresPreset("defaults") }, shape = CircleShape) { Text("Defaults") }
        FilledTonalButton(onClick = { vm.setStructuresPreset("all") }, shape = CircleShape) { Text("All") }
        FilledTonalButton(onClick = { vm.setStructuresPreset("none") }, shape = CircleShape) { Text("None") }
        Spacer(Modifier.weight(1f))
        Switch(checked = ui.showStructuresGlobal, onCheckedChange = { vm.toggleShowStructuresGlobal(it) })
    }

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("Filter structures...") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
    )

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.heightIn(max = 360.dp)
    ) {
        items(dimList) { st ->
            val checked = st.cubiomesType in ui.enabledStructures
            Surface(
                onClick = { vm.toggleStructure(st.cubiomesType) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Checkbox(checked = checked, onCheckedChange = { vm.toggleStructure(st.cubiomesType) })
                    Spacer(Modifier.width(6.dp))
                    Image(
                        bitmap = PixelSprites.get(st.key),
                        contentDescription = st.name,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(st.name, style = MaterialTheme.typography.titleMedium)
                        Text(st.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun LootSheet(ui: MapUiState, vm: MapViewModel) {
    SheetHeader("Loot Containers", "Kontainer deterministik per seed pada struktur area aktif")

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Show loot containers", style = MaterialTheme.typography.titleMedium)
                Text("Pindai kontainer pada area aktif", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = ui.showLootOverlay, onCheckedChange = { vm.toggleLootOverlay(it) })
        }
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.heightIn(max = 340.dp)
    ) {
        items(ui.lootContainers) { item ->
            Surface(
                onClick = { vm.toggleLootContainer(item.key) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Image(
                        bitmap = PixelSprites.get(item.key),
                        contentDescription = item.name,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(item.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(
                        text = if (ui.showLootOverlay) "${item.estimatedCount}" else "0",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    Checkbox(checked = item.enabled, onCheckedChange = { vm.toggleLootContainer(item.key) })
                }
            }
        }
    }
}

@Composable
private fun BiomesSheet(ui: MapUiState, vm: MapViewModel) {
    var query by remember { mutableStateOf("") }
    val dimBiomes = remember(ui.dimension, query) {
        McCatalog.biomes.filter {
            it.dim == ui.dimension && (query.isBlank() || it.name.contains(query, ignoreCase = true))
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Biomes", style = MaterialTheme.typography.titleLarge)
            Text("${ui.highlightedBiomes.size} bioma disorot", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (ui.highlightedBiomes.isNotEmpty()) {
            FilledTonalButton(onClick = { vm.clearBiomeHighlights() }, shape = CircleShape) { Text("Clear") }
        }
    }

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("Cari bioma...") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
    )

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.heightIn(max = 360.dp)
    ) {
        items(dimBiomes) { bm ->
            val checked = bm.id in ui.highlightedBiomes
            Surface(
                onClick = { vm.toggleBiomeHighlight(bm.id) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Checkbox(checked = checked, onCheckedChange = { vm.toggleBiomeHighlight(bm.id) })
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(bm.argb))
                            .border(1.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(5.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(bm.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    FilledTonalButton(
                        onClick = { vm.findNearestBiome(bm.id, bm.name, ui.centerX.roundToInt(), ui.centerZ.roundToInt()) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Find", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun PinsSheet(pins: List<PinEntity>, vm: MapViewModel) {
    var renameTarget by remember { mutableStateOf<PinEntity?>(null) }

    SheetHeader("Pins Tersimpan", "Disimpan 100% offline di HP (${pins.size} pin)")

    if (pins.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "Belum ada pin. Tap titik atau struktur di peta lalu tekan tombol bendera (Pin).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp)
            )
        }
    } else {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.heightIn(max = 360.dp)
        ) {
            items(pins, key = { it.id }) { pin ->
                Surface(
                    onClick = { vm.goToCoordinates(pin.x, pin.z) },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pin.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "X ${pin.x} · Y ${pin.y} · Z ${pin.z}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { renameTarget = pin }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Ubah nama pin")
                        }
                        IconButton(onClick = { vm.deletePin(pin) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Unpin / Hapus")
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        var draft by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text("Ubah Nama Pin", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Nama pin") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.renamePin(target, draft)
                        renameTarget = null
                    },
                    shape = CircleShape
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }, shape = CircleShape) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun DisplayAndThemeSheet(ui: MapUiState, prefs: UserPreferences, vm: MapViewModel) {
    val packLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importResourcePack(uri)
    }

    SheetHeader("Display & Tema Material You", "Pilihan tema otomatis tersimpan di HP")

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.heightIn(max = 460.dp)
    ) {
        // 4 Theme Modes Card (20dp)
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Tema Aplikasi", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
                    ThemeMode.entries.forEach { mode ->
                        val selected = prefs.themeMode == mode
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { vm.setThemeMode(mode) }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            RadioButton(selected = selected, onClick = { vm.setThemeMode(mode) })
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mode.label, style = MaterialTheme.typography.titleMedium)
                                Text(mode.description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // Dynamic Color Card
        item {
            ToggleCard(
                title = "Dynamic Color (Wallpaper)",
                subtitle = "Android 12+ termasuk di mode AMOLED (#000000)",
                checked = prefs.dynamicColor,
                onCheckedChange = { vm.setDynamicColor(it) }
            )
        }

        // BYO Resource Pack (.zip) Card for personal offline 3D textures
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Tekstur 3D (Resource Pack .zip)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (ui.customPackLoaded) "Resource Pack kustom aktif secara offline."
                        else "Pakai tekstur bawaan. Impor file .zip (format assets/minecraft/textures/block) untuk tekstur pribadi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { packLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Text("Impor .zip")
                        }
                        if (ui.customPackLoaded) {
                            FilledTonalButton(
                                onClick = { vm.resetResourcePack() },
                                shape = CircleShape,
                                modifier = Modifier.height(46.dp)
                            ) {
                                Text("Reset")
                            }
                        }
                    }
                }
            }
        }

        item {
            ToggleCard(
                title = "3D Terrain Saat Zoom In",
                subtitle = "Otomatis masuk 3D saat zoom < 200 blok",
                checked = prefs.show3dWhenZoomed,
                onCheckedChange = { vm.updateDisplay(show3dWhenZoomed = it) }
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Kualitas Shader & Atmosfer 3D", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        ShaderQuality.entries.forEach { q ->
                            FilterChip(
                                selected = prefs.shaderQuality == q,
                                onClick = { vm.updateDisplay(shaderQuality = q) },
                                label = { Text(q.label, maxLines = 1) },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).height(42.dp)
                            )
                        }
                    }
                    Text("Waktu (Time of Day)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        TimeOfDay.entries.forEach { t ->
                            FilterChip(
                                selected = prefs.timeOfDay == t,
                                onClick = { vm.updateDisplay(timeOfDay = t) },
                                label = { Text(t.label, maxLines = 1) },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).height(42.dp)
                            )
                        }
                    }
                    Text("Cuaca (Weather)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        WeatherMode.entries.forEach { w ->
                            FilterChip(
                                selected = prefs.weather == w,
                                onClick = { vm.updateDisplay(weather = w) },
                                label = { Text(w.label, maxLines = 1) },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).height(42.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            ToggleCard(
                title = "Awan 3D (Clouds)",
                subtitle = "Lapisan awan di atas Overworld",
                checked = prefs.showClouds,
                onCheckedChange = { vm.updateDisplay(showClouds = it) }
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Jarak Render 3D & Fly", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Semakin jauh, area 3D lebih luas namun sedikit lebih berat.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(6, 8, 10).forEach { ch ->
                            FilterChip(
                                selected = prefs.flyRenderChunks == ch,
                                onClick = { vm.updateDisplay(flyRenderChunks = ch) },
                                label = { Text("$ch ch") },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).height(48.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            ToggleCard(
                title = "Biome Labels",
                subtitle = "Tampilkan nama bioma di atas peta 2D",
                checked = prefs.showBiomeLabels,
                onCheckedChange = { vm.updateDisplay(showBiomeLabels = it) }
            )
        }
        item {
            ToggleCard(
                title = "Biome Borders",
                subtitle = "Garis batas antar bioma pada peta 2D",
                checked = prefs.showBiomeBorders,
                onCheckedChange = { vm.updateDisplay(showBiomeBorders = it) }
            )
        }
        item {
            ToggleCard(
                title = "Chunk Grid (16×16)",
                subtitle = "Tampilkan kotak chunk saat zoom dekat",
                checked = prefs.showChunkGrid,
                onCheckedChange = { vm.updateDisplay(showChunkGrid = it) }
            )
        }
        item {
            ToggleCard(
                title = "Slime Chunks Overlay",
                subtitle = "Sorotan hijau slime chunk (khusus Overworld)",
                checked = prefs.showSlimeChunks,
                onCheckedChange = { vm.updateDisplay(showSlimeChunks = it) }
            )
        }
        item {
            ToggleCard(
                title = "Dim Unhighlighted Biomes",
                subtitle = "Redupkan bioma lain saat filter Biomes aktif",
                checked = prefs.dimUnhighlightedBiomes,
                onCheckedChange = { vm.updateDisplay(dimUnhighlightedBiomes = it) }
            )
        }
        item {
            ToggleCard(
                title = "Watermark Screenshot",
                subtitle = "Sertakan seed & koordinat di gambar tangkapan layar",
                checked = prefs.watermarkOnScreenshot,
                onCheckedChange = { vm.updateDisplay(watermarkOnScreenshot = it) }
            )
        }
        item {
            ToggleCard(
                title = "FPS Counter",
                subtitle = "Tampilkan indikator performa di layar",
                checked = prefs.showFpsCounter,
                onCheckedChange = { vm.updateDisplay(showFpsCounter = it) }
            )
        }
    }
}

@Composable
private fun ToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        onClick = { onCheckedChange(!checked) },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun GoToSheet(ui: MapUiState, vm: MapViewModel) {
    var xText by remember { mutableStateOf(ui.centerX.roundToInt().toString()) }
    var zText by remember { mutableStateOf(ui.centerZ.roundToInt().toString()) }

    SheetHeader("Cari Koordinat (Go to)", "Lompat langsung ke koordinat X / Z")

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = xText,
                onValueChange = { xText = it },
                label = { Text("Koordinat X") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = zText,
                onValueChange = { zText = it },
                label = { Text("Koordinat Z") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
        }
        FilledTonalButton(
            onClick = { vm.goToWorldSpawn() },
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text("Go to World Spawn (${ui.worldSpawnX}, ${ui.worldSpawnZ})")
        }
        Button(
            onClick = { vm.goToCoordinates(xText.toIntOrNull() ?: 0, zText.toIntOrNull() ?: 0) },
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text("Lompat ke Koordinat")
        }
    }
}

@Composable
private fun SlimeBaseSheet(ui: MapUiState, prefs: UserPreferences, vm: MapViewModel) {
    var clusterSize by remember { mutableIntStateOf(2) }
    var maxDist by remember { mutableStateOf("2000") }

    SheetHeader("Slime Base (Offline)", "Cari cluster slime chunk di Overworld")

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ToggleCard(
            title = "Overlay Slime Chunks di Peta",
            subtitle = if (ui.isBedrock) "Pola universal Bedrock" else "Berdasarkan seed Java",
            checked = prefs.showSlimeChunks,
            onCheckedChange = { vm.updateDisplay(showSlimeChunks = it) }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(2, 3, 4).forEach { sz ->
                FilterChip(
                    selected = clusterSize == sz,
                    onClick = { clusterSize = sz },
                    label = { Text("${sz}×${sz}") },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
        }

        OutlinedTextField(
            value = maxDist,
            onValueChange = { maxDist = it },
            label = { Text("Jarak maksimal (blok, maks 5120)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        if (ui.isSearching) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {},
                    enabled = false,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).height(52.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Memindai...")
                }
                Button(
                    onClick = { vm.cancelSearch() },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop")
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
            }
        } else {
            Button(
                onClick = { vm.searchSlimeClusters(clusterSize, clusterSize, maxDist.toIntOrNull() ?: 2000) },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text("Cari Cluster ${clusterSize}×${clusterSize}")
            }
        }

        if (ui.slimeClusters.isNotEmpty()) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.heightIn(max = 200.dp)
            ) {
                items(ui.slimeClusters) { cl ->
                    Surface(
                        onClick = { vm.jumpToSlimeCluster(cl.blockX, cl.blockZ) },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                "X ${cl.blockX} · Z ${cl.blockZ}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${cl.distance} blok",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
