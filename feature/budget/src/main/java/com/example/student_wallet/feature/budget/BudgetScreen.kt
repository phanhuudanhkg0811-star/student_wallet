package com.example.student_wallet.feature.budget

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.ui.components.BudgetProgressBar
import org.koin.compose.koinInject
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.atan2

private fun money(value: Long) = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(value) + " đ"
private fun amount(value: String): Long = value.toLongOrNull()?.takeIf { it in 0..BudgetEngine.MAX_AMOUNT }
    ?: throw IllegalArgumentException("Nhập số nguyên từ 0 đến 999000000")

@Composable
fun BudgetScreen(modifier: Modifier = Modifier, model: BudgetViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val repository: TransactionRepository = koinInject()
    val transactions by remember(repository) { repository.observeTransactions() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by remember(repository) { repository.observeCategories() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val expenses = remember(transactions) { transactions.filter { !it.isDeleted && it.type == TransactionType.EXPENSE }.map {
        Spending(it.id, it.categoryId, it.categoryName, it.amount, Instant.ofEpochMilli(it.timestampEpochMillis).atZone(ZoneId.systemDefault()).toLocalDate())
    } }
    val workspace = state.workspace
    val today = LocalDate.now()
    val periodSpending = expenses.filter { workspace.period.contains(it.date) && !it.date.isAfter(today) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Ngân sách", "Tiết kiệm", "Cảnh báo", "Điều chuyển", "Biểu đồ", "Nhận diện")
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); model.message(null) } }
    Scaffold(modifier = modifier, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text("Kế hoạch tài chính", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
            Text("Bản nháp trên thiết bị • đọc giao dịch thật • chưa thay đổi ví", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tabs.forEachIndexed { index, title -> FilterChip(selected = tab == index, onClick = { tab = index }, label = { Text(title) }) }
            }
            if (!state.ready) { Text(state.message ?: "Đang đọc bản nháp…", Modifier.padding(16.dp)); return@Column }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                fun safely(block: () -> Unit) { runCatching(block).onFailure { model.message(it.message ?: "Dữ liệu không hợp lệ") } }
                when (tab) {
                    0 -> {
                        var income by rememberSaveable { mutableStateOf(workspace.income.takeIf { it > 0 }?.toString() ?: "") }
                        var start by rememberSaveable { mutableStateOf(workspace.period.start.toString()) }
                        var end by rememberSaveable { mutableStateOf(workspace.period.end.toString()) }
                        AmountField("Thu nhập kế hoạch (VND)", income) { income = it }
                        Field("Từ ngày (yyyy-MM-dd)", start) { start = it }
                        Field("Đến ngày (yyyy-MM-dd)", end) { end = it }
                        Button(onClick = { safely { model.plan(amount(income), LocalDate.parse(start), LocalDate.parse(end)) } }, enabled = !state.busy) { Text("Lưu / chuyển kỳ ngân sách nháp") }
                        Text("Đổi ngày để tạo kỳ khác. Hạn mức và lịch sử kỳ cũ được giữ lại.", style = MaterialTheme.typography.bodySmall)
                        workspace.otherPlans.forEach { saved ->
                            TextButton(onClick = {
                                income = saved.income.toString(); start = saved.period.start.toString(); end = saved.period.end.toString()
                                model.plan(saved.income, saved.period.start, saved.period.end)
                            }, enabled = !state.busy) { Text("Mở kỳ ${saved.period.start} → ${saved.period.end}") }
                        }
                        val summary = BudgetEngine.summary(workspace.period, workspace.allocations.sumOf { it.limit }, expenses, today)
                        InfoCard("Trong kỳ ${workspace.period.start} → ${workspace.period.end}", "Đã chi: ${money(summary.spent)}\nCòn lại: ${money(summary.remaining)}\nAn toàn mỗi ngày: ${money(summary.dailySafe)} / ${summary.daysLeft} ngày")
                        Text("Hạn mức theo danh mục", style = MaterialTheme.typography.titleMedium)
                        val available = categories.filter { it.type == TransactionType.EXPENSE }
                        var selected by rememberSaveable { mutableStateOf<Long?>(null) }
                        CategoryPicker(available.map { it.id to "${it.emoji} ${it.name}" }, selected) { selected = it }
                        var limit by rememberSaveable { mutableStateOf("") }
                        AmountField("Hạn mức (VND)", limit) { limit = it }
                        val sliderMax = workspace.income.coerceAtLeast(1).toFloat()
                        Slider(value = (limit.toLongOrNull() ?: 0L).toFloat().coerceIn(0f, sliderMax), onValueChange = { limit = it.toLong().toString() }, valueRange = 0f..sliderMax)
                        Button(onClick = { safely {
                            val category = available.find { it.id == selected } ?: error("Chọn danh mục")
                            model.allocate(category.id, category.name, amount(limit))
                        } }, enabled = !state.busy) { Text("Lưu hạn mức nháp") }
                        if (available.isEmpty()) Text("Chưa có danh mục. Không tự tạo dữ liệu giao dịch mẫu.")
                        workspace.allocations.forEach { allocation ->
                            val spent = periodSpending.filter { it.categoryId == allocation.categoryId }.sumOf { it.amount }
                            BudgetProgressBar(allocation.name, "${money(spent)} / ${money(allocation.limit)}", spent, allocation.limit)
                        }
                    }
                    1 -> {
                        Text("Nạp tiền ở đây là mô phỏng, không trừ số dư thật.", color = MaterialTheme.colorScheme.primary)
                        var name by rememberSaveable { mutableStateOf("") }
                        var target by rememberSaveable { mutableStateOf("") }
                        var daily by rememberSaveable { mutableStateOf("") }
                        Field("Tên mục tiêu", name) { name = it }
                        AmountField("Số tiền mục tiêu", target) { target = it }
                        AmountField("Dự kiến tiết kiệm mỗi ngày", daily) { daily = it }
                        Button(onClick = { safely { model.goal(name, amount(target), amount(daily)) } }, enabled = !state.busy) { Text("Thêm mục tiêu kế hoạch") }
                        workspace.goals.forEach { goal -> key(goal.id) {
                            var deposit by rememberSaveable { mutableStateOf("") }
                            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(goal.name, style = MaterialTheme.typography.titleMedium)
                                BudgetProgressBar(goal.name, "${money(goal.saved)} / ${money(goal.target)}", goal.saved, goal.target)
                                Text("Dự kiến đạt: ${goal.forecast(today)?.toString() ?: "Chưa có mức tiết kiệm mỗi ngày"}")
                                if (goal.saved == goal.target) {
                                    GoalCelebration()
                                    Text("🎉 Đã đạt mục tiêu mô phỏng!", style = MaterialTheme.typography.titleLarge)
                                }
                                else {
                                    AmountField("Số tiền mô phỏng nạp", deposit) { deposit = it }
                                    OutlinedButton(onClick = { safely { model.simulateDeposit(goal.id, amount(deposit)) } }, enabled = !state.busy) { Text("Mô phỏng nạp") }
                                }
                            } }
                        } }
                    }
                    2 -> {
                        Text("Kiểm tra các mốc 80% / 90% / 100%. Chưa gửi thông báo nền; hiện cảnh báo trong màn hình.")
                        workspace.allocations.forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(row.name, Modifier.weight(1f).padding(top = 12.dp))
                            Switch(checked = row.alerts, onCheckedChange = { model.toggleAlert(row.categoryId) }, enabled = !state.busy)
                        } }
                        val events = BudgetEngine.alerts(workspace.period, workspace.allocations, periodSpending, workspace.delivered)
                        events.forEach { InfoCard("${it.category}: đạt ${it.threshold}%", "Kiểm tra lại mức chi và hạn mức còn lại.") }
                        if (events.isEmpty()) Text("Không có cảnh báo mới.")
                        BudgetAlertButton(events, state.busy, { model.markAlerts(events) }, { model.message(it) })
                        Button(onClick = { model.markAlerts(events) }, enabled = events.isNotEmpty() && !state.busy) { Text("Đã đọc các cảnh báo") }
                    }
                    3 -> TransferPanel(workspace, periodSpending, state.busy, model)
                    4 -> SpendingCharts(workspace.period, periodSpending)
                    5 -> NotificationReview(workspace, state.busy, model)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = change, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
}
@Composable
private fun AmountField(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = { if (it.length <= 9 && it.all(Char::isDigit)) change(it) }, label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
}
@Composable
private fun InfoCard(title: String, body: String) {
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium); Text(body)
    } }
}
@Composable
private fun CategoryPicker(rows: List<Pair<Long, String>>, selected: Long?, choose: (Long) -> Unit) {
    Column { rows.forEach { (id, name) -> FilterChip(selected = selected == id, onClick = { choose(id) }, label = { Text(name) }) } }
}

@Composable
private fun TransferPanel(workspace: BudgetWorkspace, spending: List<Spending>, busy: Boolean, model: BudgetViewModel) {
    var from by rememberSaveable { mutableStateOf<Long?>(null) }
    var to by rememberSaveable { mutableStateOf<Long?>(null) }
    var value by rememberSaveable { mutableStateOf("") }
    var dragging by remember { mutableStateOf<Long?>(null) }
    val bounds = remember { mutableStateMapOf<Long, Rect>() }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    Text("Nhấn giữ thẻ nguồn, kéo lên thẻ đích rồi nhập số tiền. Bạn cũng có thể chọn bằng nút bên dưới.")
    workspace.allocations.forEach { allocation ->
        Card(Modifier.fillMaxWidth().onGloballyPositioned { bounds[allocation.categoryId] = it.boundsInRoot() }
            .pointerInput(allocation.categoryId, busy) {
                detectDragGesturesAfterLongPress(onDragStart = { position ->
                    if (!busy) { dragging = allocation.categoryId; pointer = (bounds[allocation.categoryId]?.topLeft ?: Offset.Zero) + position }
                }, onDrag = { change, delta -> change.consume(); pointer += delta }, onDragCancel = { dragging = null }, onDragEnd = {
                    val target = bounds.entries.firstOrNull { it.key != dragging && it.value.contains(pointer) }?.key
                    if (target != null && dragging != null) { from = dragging; to = target }
                    dragging = null
                })
            }) { Column(Modifier.padding(12.dp)) {
            Text(if (dragging == allocation.categoryId) "Đang kéo: ${allocation.name}" else allocation.name)
            Text("Chưa chi: ${money((allocation.limit - spending.filter { it.categoryId == allocation.categoryId }.sumOf { it.amount }).coerceAtLeast(0))}")
            Row { TextButton(onClick = { from = allocation.categoryId }) { Text("Nguồn") }; TextButton(onClick = { to = allocation.categoryId }) { Text("Đích") } }
        } }
    }
    Text("Từ: ${workspace.allocations.find { it.categoryId == from }?.name ?: "Chưa chọn"} → ${workspace.allocations.find { it.categoryId == to }?.name ?: "Chưa chọn"}")
    AmountField("Số tiền điều chuyển", value) { value = it }
    Button(onClick = { runCatching { model.transfer(from ?: error("Chọn nguồn"), to ?: error("Chọn đích"), amount(value), spending) }.onFailure { model.message(it.message) } }, enabled = !busy) { Text("Điều chuyển bản nháp") }
    Text("Lịch sử", style = MaterialTheme.typography.titleMedium)
    workspace.history.asReversed().forEach { row ->
        Text("${row.date}: ${workspace.allocations.find { it.categoryId == row.from }?.name} → ${workspace.allocations.find { it.categoryId == row.to }?.name}: ${money(row.amount)}")
    }
}

@Composable
private fun NotificationReview(workspace: BudgetWorkspace, busy: Boolean, model: BudgetViewModel) {
    Text("Thử bộ phân tích • chưa kết nối NotificationListenerService • không lưu giao dịch thật.")
    var text by rememberSaveable { mutableStateOf("TK 1234 giam 50.000 VND. Noi dung: Thanh toan an trua") }
    var source by rememberSaveable { mutableStateOf("demo.bank") }
    var notificationId by rememberSaveable { mutableStateOf("sample-1") }
    var draft by remember { mutableStateOf<BankDraft?>(null) }
    var editedAmount by rememberSaveable { mutableStateOf("") }
    var editedNote by rememberSaveable { mutableStateOf("") }
    var income by rememberSaveable { mutableStateOf(false) }
    Field("Ứng dụng nguồn thử nghiệm (không phải xác minh ngân hàng)", source) { source = it; draft = null }
    Field("Khóa thông báo (giữ nguyên khi kiểm tra trùng)", notificationId) { notificationId = it; draft = null }
    Field("Nội dung thông báo thử nghiệm", text) { text = it; draft = null }
    Button(onClick = {
        draft = BankNotificationParser.parse(source, text, setOf(source), notificationId)
        draft?.let { editedAmount = it.amount.toString(); editedNote = it.note; income = it.direction == BankDirection.INCOME }
        if (draft == null) model.message("Không nhận diện chắc chắn: cần một khoản VND và dấu hiệu thu/chi rõ ràng")
    }) { Text("Phân tích") }
    draft?.let { parsed ->
        AmountField("Số tiền nhận diện", editedAmount) { editedAmount = it }
        Field("Nội dung giao dịch", editedNote) { editedNote = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(income, { income = true }, label = { Text("Thu") })
            FilterChip(!income, { income = false }, label = { Text("Chi") })
        }
        val duplicate = parsed.fingerprint in workspace.reviewed
        if (duplicate) Text("Thông báo này đã được kiểm tra.")
        Button(onClick = { runCatching {
            val value = amount(editedAmount); require(value > 0) { "Số tiền phải lớn hơn 0" }
            model.review(parsed.copy(amount = value, note = editedNote, direction = if (income) BankDirection.INCOME else BankDirection.EXPENSE))
        }.onFailure { model.message(it.message) } }, enabled = !busy && !duplicate) { Text("Đánh dấu đã kiểm tra (chưa lưu giao dịch)") }
    }
}

private val chartColors = listOf(Color(0xFF006C51), Color(0xFFE08A00), Color(0xFF406376), Color(0xFFBA1A1A), Color(0xFF73549A), Color(0xFF547D22))
@Composable
private fun SpendingCharts(period: BudgetPeriod, spending: List<Spending>) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(spending) { if (selected !in spending.map { it.name }) selected = null }
    val totals = BudgetEngine.categoryTotals(spending).entries.filter { it.value > 0 }.toList()
    val total = totals.sumOf { it.value }
    Text("Chi tiêu ${period.start} → ${period.end}", style = MaterialTheme.typography.titleMedium)
    if (total == 0L) { Text("Chưa có giao dịch chi tiêu trong kỳ."); return }
    Text("Chạm lát Donut hoặc danh mục để lọc.")
    Canvas(Modifier.fillMaxWidth().height(220.dp).pointerInput(totals) {
        detectTapGestures { point ->
            val center = Offset(size.width / 2f, size.height / 2f)
            val distance = (point - center).getDistance()
            val radius = minOf(size.width, size.height) * .37f
            if (distance in radius * .70f..radius * 1.30f) {
                val degrees = ((Math.toDegrees(atan2((point.y - center.y).toDouble(), (point.x - center.x).toDouble())) + 450) % 360).toFloat()
                var boundary = 0f
                totals.firstOrNull { boundary += it.value.toFloat() / total * 360; degrees < boundary }?.let { selected = if (selected == it.key) null else it.key }
            }
        }
    }) {
        val diameter = size.minDimension * .74f
        val topLeft = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
        var start = -90f
        totals.forEachIndexed { index, entry ->
            val sweep = entry.value.toFloat() / total * 360
            drawArc(chartColors[index % chartColors.size], start, sweep, false, topLeft, androidx.compose.ui.geometry.Size(diameter, diameter), style = Stroke(width = diameter * .22f))
            start += sweep
        }
    }
    totals.forEachIndexed { index, entry -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(chartColors[index % chartColors.size], RoundedCornerShape(3.dp)))
        FilterChip(selected == entry.key, { selected = if (selected == entry.key) null else entry.key }, label = { Text("${entry.key}: ${money(entry.value)}") }, modifier = Modifier.padding(start = 8.dp))
    } }
    val filtered = spending.filter { selected == null || it.name == selected }
    Text("${selected ?: "Tất cả danh mục"} • ${money(filtered.sumOf { it.amount })}")
    Text("Chi theo từng tuần của kỳ (Stacked Bar)")
    val weeks = BudgetEngine.dailyTotals(period, filtered).chunked(7)
    val maxWeek = weeks.maxOf { week -> week.sumOf { it.second } }.coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        val bar = size.width / weeks.size
        weeks.forEachIndexed { index, week ->
            var bottom = size.height
            totals.forEachIndexed { colorIndex, entry ->
                val sum = filtered.filter { it.name == entry.key && it.date >= week.first().first && it.date <= week.last().first }.sumOf { it.amount }
                val height = sum.toFloat() / maxWeek * size.height
                drawRect(chartColors[colorIndex % chartColors.size], Offset(index * bar + 2, bottom - height), androidx.compose.ui.geometry.Size((bar - 4).coerceAtLeast(1f), height))
                bottom -= height
            }
        }
    }
    Text("Trái → phải: ${weeks.size} tuần liên tiếp; cột cao nhất ${money(maxWeek)}", style = MaterialTheme.typography.bodySmall)
    Text("Chi theo ngày (Trend Line)")
    val days = BudgetEngine.dailyTotals(period, filtered)
    val maxDay = days.maxOf { it.second }.coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val path = Path()
        days.forEachIndexed { index, day ->
            val x = index.toFloat() / (days.size - 1).coerceAtLeast(1) * size.width
            val y = size.height - day.second.toFloat() / maxDay * (size.height - 4)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            drawCircle(chartColors[0], 3f, Offset(x, y))
        }
        drawPath(path, chartColors[0], style = Stroke(3f))
    }
    Text("${period.start} → ${period.end} • đỉnh ${money(maxDay)}/ngày", style = MaterialTheme.typography.bodySmall)
    Text("Giao dịch chi tiết", style = MaterialTheme.typography.titleMedium)
    filtered.sortedByDescending { it.date }.take(50).forEach { Text("${it.date} • ${it.name} • ${money(it.amount)}") }
    if (filtered.size > 50) Text("Hiển thị 50/${filtered.size} giao dịch; biểu đồ tính toàn bộ.")
}
