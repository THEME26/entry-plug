package com.example.wifitransfer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TransferRepository.init(this)
        startForegroundService(Intent(this, TransferService::class.java))
        requestNotificationPermissionIfNeeded()
        setContent { EvaScreen() }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001)
        }
    }
}

@Composable
private fun EvaScreen(vm: TransferViewModel = viewModel()) {
    val context = LocalContext.current
    val devices by vm.devices.collectAsState()
    val transfer by vm.transferState.collectAsState()
    val discovering by vm.isDiscovering.collectAsState()
    val deviceName by vm.localDeviceName.collectAsState()
    val location by vm.downloadLocation.collectAsState()
    val logs by vm.logs.collectAsState()
    val telemetry by vm.telemetry.collectAsState()
    val boot = rememberBoot()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedName by remember { mutableStateOf("") }
    var selectedSize by remember { mutableStateOf(0L) }
    var receiveOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refreshDownloadLocation(context) }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            selectedName = FileHelper.getDisplayName(context, uri)
            selectedSize = FileHelper.getFileSize(context, uri)
        }
    }

    val pickDir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val label = runCatching {
                DocumentsContract.getTreeDocumentId(uri)?.substringAfterLast(':')
                    ?: context.getString(R.string.default_dir_label)
            }.getOrDefault(context.getString(R.string.default_dir_label))
            vm.setDownloadLocation(context, uri, label)
            Toast.makeText(context, context.getString(R.string.toast_receive_dir, label), Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            val text = when (event) {
                is UiEvent.Message -> event.text
                is UiEvent.FileReceived ->
                    context.getString(R.string.toast_file_received, event.name, FileHelper.formatSize(event.size))
            }
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Eva.BG0)
            .drawBehind { drawEvaBackground() },
    ) {
        // header 只负责「身份 + 服务在线」，扫描状态交给下方单行，避免信息重复
        EvaHeader(deviceName = deviceName, boot = boot, telemetry = telemetry)

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = Eva.GUTTER.dp),
            verticalArrangement = Arrangement.spacedBy(Eva.GAP.dp),
            contentPadding = PaddingValues(top = 20.dp, bottom = 16.dp),
        ) {
            item(key = "transmit") {
                TransmitSection(
                    hasSelection = selectedUri != null,
                    selectedName = selectedName,
                    selectedSize = selectedSize,
                    transfer = transfer,
                    onPick = { pickFile.launch(arrayOf("*/*")) },
                )
            }

            item(key = "scan") {
                ScanRow(
                    discovering = discovering,
                    count = devices.size,
                    onToggle = { vm.toggleDiscovery() },
                )
            }

            item(key = "log") {
                LogPanel(
                    entries = logs,
                    rows = 4,
                    title = stringResource(R.string.label_log),
                )
            }

            item(key = "units-header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MicroLabel(stringResource(R.string.label_detected_units), Eva.TEXT3)
                    BigValue(
                        text = countUp(devices.size).toString().padStart(2, '0'),
                        color = if (devices.isEmpty()) Eva.TEXT3 else Eva.TEXT,
                        fontSize = Eva.VALUE_SM_SP,
                    )
                }
            }

            if (devices.isEmpty()) {
                item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        MicroLabel(
                            if (discovering) stringResource(R.string.state_scanning_placeholder) else stringResource(R.string.state_no_signal),
                            Eva.TEXT3,
                        )
                        Spacer(Modifier.height(8.dp))
                        BodyText(
                            text = stringResource(R.string.hint_network),
                            color = Eva.TEXT2,
                            maxLines = 3,
                        )
                        Spacer(Modifier.height(12.dp))
                        Hairline(Eva.LINE)
                    }
                }
            }

            itemsIndexed(devices, key = { _, d -> d.host }) { index, device ->
                DeviceRow(
                    index = index,
                    device = device,
                    hasSelection = selectedUri != null,
                    busy = transfer != null,
                    modifier = Modifier.animateItem(),
                    onSend = {
                        val uri = selectedUri
                        if (uri == null) {
                            Toast.makeText(context, context.getString(R.string.toast_pick_file_first), Toast.LENGTH_SHORT).show()
                        } else {
                            vm.send(context, device, uri)
                        }
                    },
                )
            }

        }

        // 底部常驻：接收位置（默认折叠）+ 版本尾注。钉底后首屏不再出现大片空洞。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Eva.BG0)
                .navigationBarsPadding()
                .padding(horizontal = Eva.GUTTER.dp),
        ) {
            Hairline(Eva.LINE)
            ReceiveNode(
                location = location,
                expanded = receiveOpen,
                onToggle = { receiveOpen = !receiveOpen },
                onPick = { pickDir.launch(null) },
                onReset = {
                    vm.resetDownloadLocation(context)
                    Toast.makeText(context, context.getString(R.string.toast_reset_done), Toast.LENGTH_SHORT).show()
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MicroLabel(stringResource(R.string.footer_system), Eva.TEXT3)
                MicroLabel("v" + BuildConfig.VERSION_NAME, Eva.TEXT3)
            }
        }
    }
}

// ============================ Header：身份 + 在线 ============================

@Composable
private fun EvaHeader(deviceName: String, boot: BootState, telemetry: Telemetry) {
    val shortId = deviceName.substringAfterLast('-').ifBlank { "----" }
    // 标题：clip-path 从下揭示（420ms）
    val reveal = bootProgress(boot, delayMs = 80, durationMs = 420)

    Column(Modifier.fillMaxWidth().background(Eva.BG0).statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Eva.GUTTER.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                MicroLabel(stringResource(R.string.brand_magi), Eva.PURPLE)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.brand_entry),
                    color = Eva.TEXT,
                    fontFamily = Eva.LABEL,
                    fontSize = Eva.VALUE_SM_SP.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.drawWithContent {
                        // clip-path: inset(0 0 100% 0) -> inset(0)
                        val hidden = size.height * (1f - reveal)
                        clipRect(top = hidden, bottom = size.height) {
                            this@drawWithContent.drawContent()
                        }
                    },
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                MicroLabel(stringResource(R.string.label_unit_id), Eva.TEXT3)
                Spacer(Modifier.height(4.dp))
                // 身份层用紫（橙保留给可操作元素）
                BigValue(shortId, Eva.PURPLE, Eva.VALUE_SM_SP)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Eva.GUTTER.dp)
                .padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(color = Eva.GREEN)
            Spacer(Modifier.width(8.dp))
            MicroLabel(stringResource(R.string.status_online), Eva.GREEN)
        }

        // 遥测条：header 分隔线下方，右对齐，10sp
        TelemetryBar(
            telemetry,
            modifier = Modifier.padding(horizontal = Eva.GUTTER.dp).padding(bottom = 8.dp),
        )

        Hairline()
    }
}

// ============================ 发送区 ============================

@Composable
private fun TransmitSection(
    hasSelection: Boolean,
    selectedName: String,
    selectedSize: Long,
    transfer: TransferInfo?,
    onPick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MicroLabel(stringResource(R.string.label_transmit), Eva.TEXT3)
            if (hasSelection) MicroLabel(stringResource(R.string.state_payload_ready), Eva.ORANGE)
        }

        // 未选文件：唯一实心橙主操作
        AnimatedVisibility(
            visible = !hasSelection,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(100)),
        ) {
            PrimaryButton(
                text = stringResource(R.string.action_select_payload),
                onClick = onPick,
            )
        }

        // 已选文件：压成一行载荷读数，把视觉重量让给设备行的 SEND
        AnimatedVisibility(
            visible = hasSelection,
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 4 },
            exit = fadeOut(tween(100)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    BodyText(
                        text = selectedName,
                        color = Eva.TEXT,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = FileHelper.formatSize(selectedSize),
                        color = Eva.TEXT2,
                        fontFamily = Eva.MONO,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(12.dp))
                MiniButton(
                    text = stringResource(R.string.action_swap),
                    onClick = onPick,
                )
            }
        }

        AnimatedVisibility(
            visible = transfer != null,
            enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { -it / 5 },
            exit = fadeOut(tween(160)),
        ) {
            transfer?.let { TransferReadout(it) }
        }
    }
}

@Composable
private fun TransferReadout(info: TransferInfo) {
    val ratio = if (info.totalBytes > 0) {
        info.bytesDone.toFloat() / info.totalBytes
    } else 0f
    val sending = info.direction == Direction.SEND
    val accent = if (sending) Eva.ORANGE else Eva.GREEN
    val percent = (ratio * 100).toInt()

    EvaPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(accent, pulsing = true)
                Spacer(Modifier.width(8.dp))
                val dirLabel = if (sending) {
                    stringResource(R.string.dir_uplink)
                } else {
                    stringResource(R.string.dir_downlink)
                }
                // 状态文字：方向变化时闪 3 次后停，不常驻闪
                val flash = flashOnChange(dirLabel, times = 3)
                MicroLabel(dirLabel, accent.copy(alpha = flash))
            }
            MicroLabel(
                "${FileHelper.formatSize(info.bytesDone)} / ${FileHelper.formatSize(info.totalBytes)}",
                Eva.TEXT2,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            // 数值与 % 拆两档：64sp 粗体 + 24sp，按文字基线对齐（不是底边对齐）
            Row {
                Text(
                    text = "$percent",
                    color = accent,
                    fontFamily = Eva.MONO,
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1).sp,
                    maxLines = 1,
                )
                Text(
                    text = "%",
                    color = accent,
                    fontFamily = Eva.MONO,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline().padding(start = 2.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            BodyText(
                text = info.fileName,
                color = Eva.TEXT,
                modifier = Modifier.weight(1f).padding(bottom = 6.dp),
                maxLines = 1,
            )
        }

        SegmentBar(progress = ratio, color = accent)
    }
}

// ============================ 扫描状态：折叠成一行 ============================

@Composable
private fun ScanRow(discovering: Boolean, count: Int, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(
                color = if (discovering) Eva.ORANGE else Eva.GREEN,
                pulsing = discovering,
            )
            Spacer(Modifier.width(8.dp))
            MicroLabel(
                if (discovering) stringResource(R.string.state_scanning) else stringResource(R.string.state_standby),
                if (discovering) Eva.ORANGE else Eva.TEXT2,
            )
            Spacer(Modifier.width(8.dp))
            MicroLabel(stringResource(R.string.fmt_units, count), Eva.TEXT3)
            Spacer(Modifier.weight(1f))
            GhostButton(
                text = if (discovering) stringResource(R.string.action_stop) else stringResource(R.string.action_scan),
                color = Eva.ORANGE,
                onClick = onToggle,
            )
        }
        if (discovering) {
            SweepBar(Eva.ORANGE, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        Hairline(Eva.LINE)
    }
}

// ============================ 设备行：一行一台，无卡片嵌套 ============================

@Composable
private fun DeviceRow(
    index: Int,
    device: DiscoveredDevice,
    hasSelection: Boolean,
    busy: Boolean,
    modifier: Modifier = Modifier,
    onSend: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(
        targetValue = if (pressed) Eva.BG2 else Color.Transparent,
        animationSpec = tween(80),
        label = "rowBg",
    )
    val barAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed || (hasSelection && !busy)) 1f else 0.35f,
        animationSpec = tween(140),
        label = "rowBar",
    )
    val barColor = if (hasSelection && !busy) Eva.ORANGE else Eva.LINE

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onSend)
            .drawBehind {
                val barW = 2.dp.toPx()
                val h = size.height * 0.56f
                drawRect(
                    color = barColor.copy(alpha = barAlpha),
                    topLeft = Offset(0f, (size.height - h) / 2f),
                    size = Size(barW, h),
                )
                drawLine(
                    color = Eva.LINE,
                    start = Offset(0f, size.height - 0.5f),
                    end = Offset(size.width, size.height - 0.5f),
                    strokeWidth = 1f,
                )
            }
            .padding(start = 16.dp, end = 0.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = (index + 1).toString().padStart(2, '0'),
            color = Eva.TEXT3,
            fontFamily = Eva.MONO,
            fontSize = 11.sp,
            modifier = Modifier.width(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            BodyText(
                text = device.name,
                color = Eva.TEXT,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${device.host}:${device.port}",
                color = Eva.TEXT2,
                fontFamily = Eva.MONO,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        TargetButton(
            text = if (busy) {
                stringResource(R.string.state_busy)
            } else {
                stringResource(R.string.action_send)
            },
            enabled = hasSelection && !busy,
            onClick = onSend,
        )
    }
}

// ============================ 接收位置：默认折叠 ============================

@Composable
private fun ReceiveNode(
    location: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPick: () -> Unit,
    onReset: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggle,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MicroLabel(stringResource(R.string.label_receive_node), Eva.TEXT3)
            Spacer(Modifier.weight(1f))
            MicroLabel(
                if (expanded) "${stringResource(R.string.action_collapse)} ▲" else "${stringResource(R.string.action_expand)} ▼",
                if (expanded) Eva.ORANGE else Eva.TEXT3,
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(160)) + expandVertically(tween(200)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(160)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = location.ifBlank { FileHelper.RECEIVE_DIR },
                    color = Eva.GREEN,
                    fontFamily = Eva.MONO,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    GhostButton(stringResource(R.string.action_change_dir), Eva.ORANGE, onClick = onPick)
                    GhostButton(stringResource(R.string.action_reset), Eva.TEXT3, onClick = onReset)
                }
            }
        }

        Hairline(Eva.LINE)
    }
}
