package de.nyxnord.kraftlog.ui.weight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.nyxnord.kraftlog.KraftLogApplication
import de.nyxnord.kraftlog.data.local.entity.BodyWeightEntry
import de.nyxnord.kraftlog.ui.common.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

private val MenuItemPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)

/** Two-line menu label: title plus a single-line hint. */
@Composable
private fun MenuLabel(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightScreen(app: KraftLogApplication) {
    val vm: WeightViewModel = viewModel(
        factory = WeightViewModel.factory(app.bodyWeightRepository)
    )
    val entries by vm.entries.collectAsState()  // sorted DESC by date
    val chronological = remember(entries) { entries.sortedBy { it.date } }

    val weightOnlyMode by app.appPreferences.weightOnlyMode.collectAsState()

    var showDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var exportFailed by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun exportLauncherFor(produce: suspend () -> String) = { uri: android.net.Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = runCatching {
                    val text = produce()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                            ?: error("cannot open output")
                    }
                }.isSuccess
                if (!ok) exportFailed = true
            }
        }
    }
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
        exportLauncherFor { vm.exportJson() }
    )
    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
        exportLauncherFor { vm.exportCsv() }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Body Weight") },
                actions = {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            modifier = Modifier.width(300.dp)
                        ) {
                            DropdownMenuItem(
                                text = { MenuLabel("Weight-only mode", "Hide workouts and history") },
                                leadingIcon = { Icon(Icons.Default.VisibilityOff, contentDescription = null) },
                                trailingIcon = {
                                    Switch(
                                        checked = weightOnlyMode,
                                        onCheckedChange = {
                                            app.setWeightOnlyMode(it)
                                            showMenu = false
                                        },
                                        modifier = Modifier.padding(start = 12.dp)
                                    )
                                },
                                onClick = {
                                    app.setWeightOnlyMode(!weightOnlyMode)
                                    showMenu = false
                                },
                                contentPadding = MenuItemPadding
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            DropdownMenuItem(
                                text = { MenuLabel("Export as CSV", "For spreadsheets") },
                                leadingIcon = { Icon(Icons.Default.FileUpload, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    exportCsvLauncher.launch("kraftlog_weight.csv")
                                },
                                contentPadding = MenuItemPadding
                            )
                            DropdownMenuItem(
                                text = { MenuLabel("Export as JSON", "For KraftLog Nextcloud") },
                                leadingIcon = { Icon(Icons.Default.FileUpload, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    exportJsonLauncher.launch("kraftlog_weight.json")
                                },
                                contentPadding = MenuItemPadding
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add entry")
            }
        }
    ) { innerPadding ->
        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No entries yet. Tap + to log your weight.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(32.dp)
                )
            }
        } else {
            WeightContent(
                entries = entries,
                chronological = chronological,
                onDelete = { vm.deleteEntry(it) },
                modifier = Modifier.padding(innerPadding)
            )
        }
    }

    if (exportFailed) {
        AlertDialog(
            onDismissRequest = { exportFailed = false },
            title = { Text("Export Failed") },
            text = { Text("The weight data could not be written to the selected file.") },
            confirmButton = {
                TextButton(onClick = { exportFailed = false }) { Text("OK") }
            }
        )
    }

    if (showDialog) {
        AddWeightDialog(
            onConfirm = { kg, dateMs ->
                vm.addEntry(kg, dateMs)
                showDialog = false
            },
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
private fun WeightContent(
    entries: List<BodyWeightEntry>,
    chronological: List<BodyWeightEntry>,
    onDelete: (BodyWeightEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val now = remember { System.currentTimeMillis() }
    val ms7d = 7L * 24 * 3600 * 1000
    val ms30d = 30L * 24 * 3600 * 1000

    val latest = entries[0].weightKg
    val minW = entries.minOf { it.weightKg }
    val maxW = entries.maxOf { it.weightKg }
    val avgW = entries.map { it.weightKg }.average().toFloat()
    val totalChange = if (entries.size > 1) latest - entries.last().weightKg else null

    val change7d = remember(entries) { weightChangeOver(entries, now, ms7d) }
    val change30d = remember(entries) { weightChangeOver(entries, now, ms30d) }

    var chartRange by rememberSaveable { mutableStateOf(ChartRange.ALL) }
    val chartEntries = remember(chronological, chartRange) {
        entriesInRange(chronological, now, chartRange.days)
    }

    LazyColumn(modifier = modifier.fillMaxSize()) {

        // ── Current weight header ─────────────────────────────────────────────
        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                Text(
                    "Current",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        formatKg(latest),
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "kg",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
                Text(
                    dateFormat.format(Date(entries[0].date)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ── Change stats ──────────────────────────────────────────────────────
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DeltaCard(label = "7 days", delta = change7d, modifier = Modifier.weight(1f))
                DeltaCard(label = "30 days", delta = change30d, modifier = Modifier.weight(1f))
                DeltaCard(label = "All time", delta = totalChange, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
        }

        // ── Min / Avg / Max ───────────────────────────────────────────────────
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatCard(label = "Min", value = "${formatKg(minW)} kg", modifier = Modifier.weight(1f))
                StatCard(label = "Avg", value = "${formatKg(avgW)} kg", modifier = Modifier.weight(1f))
                StatCard(label = "Max", value = "${formatKg(maxW)} kg", modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
        }

        // ── Chart ─────────────────────────────────────────────────────────────
        if (chronological.size >= 2) {
            item {
                Text(
                    "Trend",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ChartRange.entries.forEach { range ->
                        FilterChip(
                            selected = chartRange == range,
                            onClick = { chartRange = range },
                            label = { Text(range.label) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                if (chartEntries.size >= 2) {
                    WeightChart(entries = chartEntries)
                } else {
                    Text(
                        "Not enough entries in this period",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        // ── History ───────────────────────────────────────────────────────────
        item {
            HorizontalDivider()
            Text(
                "History",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        items(entries, key = { it.id }) { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "${formatKg(entry.weightKg)} kg",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "${dateFormat.format(Date(entry.date))}, ${timeFormat.format(Date(entry.date))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { onDelete(entry) }) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        }

        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun DeltaCard(label: String, delta: Float?, modifier: Modifier = Modifier) {
    val color = when {
        delta == null -> MaterialTheme.colorScheme.onSurfaceVariant
        delta < 0 -> MaterialTheme.colorScheme.primary
        delta > 0 -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                if (delta != null) "${if (delta >= 0) "+" else ""}${formatKg(delta)} kg" else "—",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = color
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun WeightChart(entries: List<BodyWeightEntry>) {
    val textMeasurer = rememberTextMeasurer()
    val primaryColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val tooltipBg = MaterialTheme.colorScheme.inverseSurface
    val tooltipFg = MaterialTheme.colorScheme.inverseOnSurface
    val labelStyle = MaterialTheme.typography.labelSmall
    val tooltipValueStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)

    val minW = entries.minOf { it.weightKg }
    val maxW = entries.maxOf { it.weightKg }
    val range = (maxW - minW).coerceAtLeast(0.5f)
    val pad = range * 0.2f
    val yMin = minW - pad
    val yMax = maxW + pad
    val n = entries.size

    // Index of the point the user tapped (or is dragging over); -1 = none.
    var selected by remember(entries) { mutableIntStateOf(-1) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .padding(horizontal = 16.dp)
            .pointerInput(entries) {
                val left = ChartLeftPad.toPx()
                val right = ChartRightPad.toPx()
                detectTapGestures { offset ->
                    val idx = nearestPointIndex(offset.x, size.width.toFloat(), left, right, n)
                    // Tapping the selected point again hides the value.
                    selected = if (idx == selected) -1 else idx
                }
            }
            .pointerInput(entries) {
                val left = ChartLeftPad.toPx()
                val right = ChartRightPad.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        selected = nearestPointIndex(offset.x, size.width.toFloat(), left, right, n)
                    }
                ) { change, _ ->
                    change.consume()
                    selected = nearestPointIndex(change.position.x, size.width.toFloat(), left, right, n)
                }
            }
    ) {
        val leftPad = ChartLeftPad.toPx()
        val rightPad = ChartRightPad.toPx()
        val topPad = 8.dp.toPx()
        val bottomPad = 24.dp.toPx()

        val chartW = size.width - leftPad - rightPad
        val chartH = size.height - topPad - bottomPad

        fun xOf(i: Int) = leftPad + (i.toFloat() / (n - 1).toFloat()) * chartW
        fun yOf(w: Float) = topPad + (1f - (w - yMin) / (yMax - yMin)) * chartH

        // Horizontal grid lines with weight labels
        val gridCount = 4
        repeat(gridCount) { g ->
            val fraction = g.toFloat() / (gridCount - 1).toFloat()
            val y = topPad + fraction * chartH
            val wAtY = yMax - fraction * (yMax - yMin)

            drawLine(
                color = gridColor,
                start = Offset(leftPad, y),
                end = Offset(leftPad + chartW, y),
                strokeWidth = 1.dp.toPx()
            )

            val labelResult = textMeasurer.measure(formatKg(wAtY), labelStyle)
            drawText(
                labelResult,
                color = labelColor,
                topLeft = Offset(
                    x = leftPad - labelResult.size.width - 4.dp.toPx(),
                    y = y - labelResult.size.height / 2f
                )
            )
        }

        // Gradient fill below the line
        val fillPath = Path().apply {
            entries.forEachIndexed { i, e ->
                val x = xOf(i); val y = yOf(e.weightKg)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            lineTo(xOf(n - 1), topPad + chartH)
            lineTo(xOf(0), topPad + chartH)
            close()
        }
        drawPath(
            fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(primaryColor.copy(alpha = 0.25f), Color.Transparent),
                startY = topPad,
                endY = topPad + chartH
            )
        )

        // Line
        val linePath = Path().apply {
            entries.forEachIndexed { i, e ->
                val x = xOf(i); val y = yOf(e.weightKg)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(
            linePath,
            color = primaryColor,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        // Dots (skip individual dots when there are many entries to avoid clutter)
        val dotIndices = if (n <= 30) (0 until n).toList() else listOf(0, n - 1)
        dotIndices.forEach { i ->
            val center = Offset(xOf(i), yOf(entries[i].weightKg))
            drawCircle(color = primaryColor, radius = 4.dp.toPx(), center = center)
            drawCircle(color = surfaceColor, radius = 2.dp.toPx(), center = center)
        }

        // X-axis date labels (first / last)
        val xLabelY = topPad + chartH + 4.dp.toPx()
        val firstLabel = textMeasurer.measure(dateFormat.format(Date(entries.first().date)), labelStyle)
        val lastLabel = textMeasurer.measure(dateFormat.format(Date(entries.last().date)), labelStyle)
        drawText(firstLabel, color = labelColor, topLeft = Offset(xOf(0), xLabelY))
        drawText(lastLabel, color = labelColor, topLeft = Offset(xOf(n - 1) - lastLabel.size.width, xLabelY))

        // Selected point: guide line, highlighted dot and a value tooltip
        if (selected in 0 until n) {
            val entry = entries[selected]
            val px = xOf(selected)
            val py = yOf(entry.weightKg)

            drawLine(
                color = labelColor.copy(alpha = 0.6f),
                start = Offset(px, topPad),
                end = Offset(px, topPad + chartH),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            )
            drawCircle(color = primaryColor, radius = 6.dp.toPx(), center = Offset(px, py))
            drawCircle(color = surfaceColor, radius = 3.dp.toPx(), center = Offset(px, py))

            val valueText = textMeasurer.measure("${formatKg(entry.weightKg)} kg", tooltipValueStyle)
            val dateText = textMeasurer.measure(
                "${dateFormat.format(Date(entry.date))}, ${timeFormat.format(Date(entry.date))}",
                labelStyle
            )
            val hPad = 8.dp.toPx()
            val vPad = 4.dp.toPx()
            val boxW = maxOf(valueText.size.width, dateText.size.width) + hPad * 2
            val boxH = valueText.size.height + dateText.size.height + vPad * 2
            val gap = 10.dp.toPx()

            // Place above the point if there is room, otherwise below; keep inside the chart.
            val boxX = (px - boxW / 2f).coerceIn(0f, (size.width - boxW).coerceAtLeast(0f))
            val boxY = if (py - gap - boxH >= 0f) py - gap - boxH
            else (py + gap).coerceAtMost((size.height - boxH).coerceAtLeast(0f))

            drawRoundRect(
                color = tooltipBg,
                topLeft = Offset(boxX, boxY),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(6.dp.toPx())
            )
            drawText(
                valueText,
                color = tooltipFg,
                topLeft = Offset(boxX + (boxW - valueText.size.width) / 2f, boxY + vPad)
            )
            drawText(
                dateText,
                color = tooltipFg,
                topLeft = Offset(
                    boxX + (boxW - dateText.size.width) / 2f,
                    boxY + vPad + valueText.size.height
                )
            )
        }
    }
}

internal enum class ChartRange(val label: String, val days: Int?) {
    MONTH("1M", 30),
    QUARTER("3M", 91),
    HALF_YEAR("6M", 182),
    YEAR("1Y", 365),
    ALL("All", null)
}

/**
 * Returns the entries dated within the last [days] days before [now], keeping their order.
 * A null [days] means no limit: every entry is returned.
 */
internal fun entriesInRange(entries: List<BodyWeightEntry>, now: Long, days: Int?): List<BodyWeightEntry> {
    if (days == null) return entries
    val cutoff = now - days * 24L * 3600 * 1000
    return entries.filter { it.date >= cutoff }
}

private val ChartLeftPad = 44.dp
private val ChartRightPad = 8.dp

/**
 * Returns the index of the chart point closest to horizontal position [x], given a chart
 * of [width] whose plot area is inset by [leftPad] and [rightPad], with [count] evenly
 * spaced points. Returns -1 when there are no points.
 */
internal fun nearestPointIndex(x: Float, width: Float, leftPad: Float, rightPad: Float, count: Int): Int {
    if (count <= 0) return -1
    if (count == 1) return 0
    val plotW = width - leftPad - rightPad
    if (plotW <= 0f) return 0
    val fraction = ((x - leftPad) / plotW).coerceIn(0f, 1f)
    return Math.round(fraction * (count - 1))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddWeightDialog(
    onConfirm: (Float, Long) -> Unit,
    onDismiss: () -> Unit
) {
    val now = remember { Calendar.getInstance() }

    var input by remember { mutableStateOf("") }
    val kg = input.toFloatOrNull()

    // The chosen date (UTC midnight, as the date picker works) and time. The pickers edit
    // their own copies and only OK writes back, so Cancel really leaves the choice unchanged.
    var selectedDateUtcMs by remember {
        mutableStateOf<Long?>(
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).run {
                set(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
                timeInMillis
            }
        )
    }
    var selectedHour by remember { mutableIntStateOf(now.get(Calendar.HOUR_OF_DAY)) }
    var selectedMinute by remember { mutableIntStateOf(now.get(Calendar.MINUTE)) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val selectedDateLabel = remember(selectedDateUtcMs) {
        val ms = selectedDateUtcMs ?: return@remember ""
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = ms }
        val localCal = Calendar.getInstance().apply {
            set(utcCal.get(Calendar.YEAR), utcCal.get(Calendar.MONTH), utcCal.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        dateFormat.format(Date(localCal.timeInMillis))
    }
    val selectedTimeLabel = "%02d:%02d".format(selectedHour, selectedMinute)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Weight") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = selectedDateLabel,
                        onValueChange = {},
                        label = { Text("Date") },
                        readOnly = true,
                        trailingIcon = { Icon(Icons.Default.CalendarMonth, null) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = false
                    )
                    Box(modifier = Modifier.matchParentSize().clickable { showDatePicker = true })
                }
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = selectedTimeLabel,
                        onValueChange = {},
                        label = { Text("Time") },
                        readOnly = true,
                        trailingIcon = { Icon(Icons.Default.Schedule, null) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = false
                    )
                    Box(modifier = Modifier.matchParentSize().clickable { showTimePicker = true })
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = Format.decimalInput(it) },
                    label = { Text("Weight (kg)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val w = kg ?: return@TextButton
                    val utcMs = selectedDateUtcMs ?: return@TextButton
                    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMs }
                    val finalMs = Calendar.getInstance().apply {
                        set(
                            utcCal.get(Calendar.YEAR),
                            utcCal.get(Calendar.MONTH),
                            utcCal.get(Calendar.DAY_OF_MONTH),
                            selectedHour,
                            selectedMinute,
                            0
                        )
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    onConfirm(w, finalMs)
                },
                enabled = kg != null && kg > 0
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedDateUtcMs)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    selectedDateUtcMs = datePickerState.selectedDateMillis ?: selectedDateUtcMs
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = selectedHour,
            initialMinute = selectedMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Select time") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(onClick = {
                    selectedHour = timePickerState.hour
                    selectedMinute = timePickerState.minute
                    showTimePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            }
        )
    }
}

private fun formatKg(kg: Float): String =
    if (kg % 1f == 0f) "${kg.toInt()}" else "${"%.1f".format(kg)}"
