package com.qingyou.swpu.ui.tools

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.R
import com.qingyou.swpu.data.model.ElectricityBill
import com.qingyou.swpu.data.model.ElectricityBuilding
import com.qingyou.swpu.data.model.ElectricityCampus
import com.qingyou.swpu.data.model.ElectricityCaptcha
import com.qingyou.swpu.data.model.ElectricityException
import com.qingyou.swpu.data.net.ElectricityClient
import com.qingyou.swpu.ui.ScreenScaffold
import com.qingyou.swpu.ui.settings.SettingsAccents
import com.qingyou.swpu.ui.settings.SettingsCard
import com.qingyou.swpu.ui.settings.SettingsPage
import com.qingyou.swpu.ui.settings.SettingsSectionTitle
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SWPU_LOGISTICS_URL = "https://hqfw.swpu.edu.cn/"
private const val PAYMENT_DISCLAIMER_PREFIX = "缴费说明与免责声明："
private const val PAYMENT_DISCLAIMER_BODY =
    "轻柚是非官方开源工具。开发者和贡献者仅提供查询与跳转入口，不代收、保管或经手款项。余额与到账情况以学校和银行记录为准。付款前请核对网址、收款单位、校区、楼栋、房间和金额。信息不符请停止付款，通过学校后勤服务网核实。如有扣款异常，请保留凭证并联系学校后勤或银行。"

private data class PendingElectricityQuery(
    val building: String,
    val room: String,
    val session: ElectricityClient.QuerySession,
    val captcha: ElectricityCaptcha,
    val confirmStage: Boolean,
    val message: String? = null,
)

@Composable
fun ElectricityScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val app = QingYouApplication.deps(ctx)
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val isDark = isSystemInDarkTheme()

    var campus by remember { mutableStateOf(ElectricityCampus.Chengdu) }
    var buildings by remember { mutableStateOf<List<ElectricityBuilding>>(emptyList()) }
    var buildingsLoading by remember { mutableStateOf(false) }
    var buildingPickerOpen by remember { mutableStateOf(false) }
    var selectedBuilding by remember { mutableStateOf<String?>(null) }
    var room by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var bill by remember { mutableStateOf<ElectricityBill?>(null) }
    var pending by remember { mutableStateOf<PendingElectricityQuery?>(null) }
    var activeSession by remember { mutableStateOf<ElectricityClient.QuerySession?>(null) }
    var campusJob by remember { mutableStateOf<Job?>(null) }
    var queryJob by remember { mutableStateOf<Job?>(null) }
    var savingQr by remember { mutableStateOf(false) }
    var permissionQr by remember { mutableStateOf<Int?>(null) }
    val client = app.electricityClient

    fun loadCampus(target: ElectricityCampus, refresh: Boolean = false) {
        campusJob?.cancel()
        queryJob?.cancel()
        loading = false
        pending = null
        buildings = emptyList()
        selectedBuilding = null
        buildingPickerOpen = false
        bill = null
        error = null
        notice = ""
        buildingsLoading = true
        val session = client.newQuerySession(target)
        activeSession = session
        campusJob = scope.launch {
            try {
                val info = client.fetchCampusInfo(session, refresh)
                buildings = info.buildings
                selectedBuilding = buildings.firstOrNull()?.label
                notice = info.notice
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "楼栋列表加载失败，请检查网络"
            }
            buildingsLoading = false
        }
    }

    LaunchedEffect(Unit) { loadCampus(campus) }

    suspend fun requestBill(
        building: String,
        roomNo: String,
        session: ElectricityClient.QuerySession,
        canRequestConfirmation: Boolean = true,
    ) {
        try {
            bill = client.queryBill(building, roomNo, session)
        } catch (e: ElectricityException) {
            if (!e.needVerify || !canRequestConfirmation) throw e
            pending = PendingElectricityQuery(
                building, roomNo, session, client.fetchCaptcha(session), confirmStage = true,
            )
        }
    }

    fun doQuery() {
        val building = selectedBuilding ?: return
        val roomNo = room.trim()
        val target = campus
        if (roomNo.isEmpty() || target == ElectricityCampus.Nanchong && roomNo.length != 4) {
            val message = if (target == ElectricityCampus.Nanchong) "请输入 4 位房间号" else "请输入房间号"
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
            return
        }
        bill = null
        error = null
        loading = true
        queryJob = scope.launch {
            try {
                val session = activeSession?.takeIf { it.campus == target && !it.isExpired() }
                    ?: client.newQuerySession(target).also { activeSession = it }
                val captcha = client.fetchEntryCaptchaIfRequired(session)
                if (captcha == null) {
                    requestBill(building, roomNo, session)
                } else {
                    pending = PendingElectricityQuery(building, roomNo, session, captcha, confirmStage = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                activeSession = null
                error = e.message ?: "账单查询失败，请稍后重试"
            }
            loading = false
        }
    }

    fun verify(query: PendingElectricityQuery, position: Int) {
        pending = null
        loading = true
        queryJob = scope.launch {
            try {
                val passed = client.verifyCaptcha(position, query.session, query.confirmStage)
                if (passed) {
                    requestBill(query.building, query.room, query.session, canRequestConfirmation = !query.confirmStage)
                } else {
                    pending = query.copy(
                        captcha = client.fetchCaptcha(query.session),
                        message = "验证未通过，请拖动新的滑块重试。",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                activeSession = null
                error = e.message ?: "图形校验失败，请重新查询"
            }
            loading = false
        }
    }

    fun saveQr(drawable: Int) {
        savingQr = true
        scope.launch {
            val message = try {
                withContext(Dispatchers.IO) { saveElectricityQr(ctx, drawable) }
                "已保存到相册，可在微信扫一扫中选取"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "二维码保存失败，请重试"
            }
            savingQr = false
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun openExternalUrl(url: String) {
        runCatching { uriHandler.openUri(url) }
            .onFailure {
                Toast.makeText(ctx, "无法打开浏览器", Toast.LENGTH_SHORT).show()
            }
    }

    val requestStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val drawable = permissionQr
        permissionQr = null
        if (granted && drawable != null) {
            saveQr(drawable)
        } else {
            Toast.makeText(ctx, "需要存储权限才能保存二维码", Toast.LENGTH_SHORT).show()
        }
    }
    val qrDrawable = if (campus == ElectricityCampus.Chengdu) {
        R.drawable.electricity_qr_chengdu
    } else {
        R.drawable.electricity_qr_nanchong
    }

    pending?.let { query ->
        ElectricityCaptchaDialog(
            query = query,
            onDismiss = { pending = null },
            onVerify = { verify(query, it) },
        )
    }
    ScreenScaffold(hideBottomBar = true, opaqueBackdrop = false) {
        SettingsPage(
            title = "宿舍电费",
            onBack = onBack,
            allowWallpaper = true,
            actions = {
                IconButton(
                    onClick = { loadCampus(campus, refresh = true) },
                    enabled = !buildingsLoading && !loading && pending == null,
                ) { Icon(Icons.Filled.Refresh, "刷新楼栋列表") }
            },
        ) {
            Spacer(Modifier.height(8.dp))
            SettingsSectionTitle("校区与房间", onWallpaper = true)
            SettingsCard(transparentForWallpaper = true) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 校区切换：左成都、右南充
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ElectricityCampus.entries.forEach { item ->
                            CampusPill(
                                label = item.label,
                                selected = campus == item,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (campus != item) {
                                        campus = item
                                        room = ""
                                        loadCampus(item)
                                    }
                                },
                            )
                        }
                    }

                    // 楼栋号：只允许从接口返回的列表里选
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "楼栋号",
                                fontSize = 12.5.sp,
                                color = scheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                            )
                            if (buildingsLoading) {
                                Spacer(Modifier.width(8.dp))
                                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp)
                            }
                        }
                        BuildingSelector(
                            buildings = buildings,
                            selected = selectedBuilding,
                            expanded = buildingPickerOpen,
                            isDark = isDark,
                            onToggle = {
                                if (buildings.isEmpty()) {
                                    Toast.makeText(ctx, "楼栋列表为空，请点右上角重试", Toast.LENGTH_SHORT).show()
                                } else {
                                    buildingPickerOpen = !buildingPickerOpen
                                }
                            },
                            onSelect = { label ->
                                selectedBuilding = label
                                buildingPickerOpen = false
                            },
                        )
                    }

                    // 房间号：手动输入
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "房间号",
                            fontSize = 12.5.sp,
                            color = scheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )
                        OutlinedTextField(
                            value = room,
                            onValueChange = { input ->
                                room = if (campus == ElectricityCampus.Nanchong) {
                                    input.filter { it in '0'..'9' }.take(4)
                                } else {
                                    input
                                }
                            },
                            singleLine = true,
                            placeholder = { Text("如 0101", fontSize = 13.sp) },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (campus == ElectricityCampus.Nanchong) KeyboardType.Number else KeyboardType.Text,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Button(
                        onClick = { doQuery() },
                        enabled = !loading && !buildingsLoading && selectedBuilding != null,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SettingsAccents.Orange,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("正在查询账单…", fontSize = 14.sp)
                        } else {
                            Icon(Icons.Filled.Refresh, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("查询剩余度数", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    if (notice.isNotEmpty()) {
                        Text(notice, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                }
            }

            bill?.let { b ->
                Spacer(Modifier.height(14.dp))
                SettingsSectionTitle("账单信息", onWallpaper = true)
                SettingsCard(transparentForWallpaper = true) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Bolt,
                                null,
                                Modifier.size(18.dp),
                                tint = SettingsAccents.Orange,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${b.buildingLabel} · ${b.room}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                            )
                        }

                        BillRow(
                            label = if (b.remaining == null && b.remark.isNotBlank()) "账单备注" else "剩余度数",
                            value = b.remaining?.let { "$it 度" } ?: b.remark.ifBlank { "未获取" },
                            highlight = true,
                        )
                    }
                }

            }

            if (error != null) {
                Spacer(Modifier.height(14.dp))
                SettingsCard(transparentForWallpaper = true) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Outlined.ErrorOutline,
                            null,
                            Modifier.size(34.dp),
                            tint = SettingsAccents.Orange,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            error ?: "",
                            fontSize = 13.sp,
                            color = scheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { openExternalUrl(campus.officialQueryUrl) },
                        ) { Text("打开农行官方查询") }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            SettingsSectionTitle("充值", onWallpaper = true)
            SettingsCard(transparentForWallpaper = true) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painter = painterResource(qrDrawable),
                        contentDescription = "缴费二维码",
                        modifier = Modifier
                            .size(220.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .padding(8.dp),
                    )
                    Text(
                        "微信扫描二维码充值",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SettingsAccents.Orange.copy(alpha = 0.09f))
                            .border(
                                width = 1.dp,
                                color = SettingsAccents.Orange.copy(alpha = 0.28f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .padding(12.dp),
                    ) {
                        Text(
                            buildAnnotatedString {
                                withStyle(
                                    SpanStyle(
                                        fontWeight = FontWeight.SemiBold,
                                        color = SettingsAccents.Orange,
                                    ),
                                ) {
                                    append(PAYMENT_DISCLAIMER_PREFIX)
                                }
                                append(PAYMENT_DISCLAIMER_BODY)
                            },
                            fontSize = 12.5.sp,
                            lineHeight = 18.5.sp,
                            color = scheme.onSurface,
                        )
                    }
                    TextButton(
                        enabled = !savingQr && permissionQr == null,
                        onClick = {
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                                ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                            ) {
                                permissionQr = qrDrawable
                                requestStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            } else {
                                saveQr(qrDrawable)
                            }
                        },
                    ) { Text(if (savingQr) "正在保存…" else "保存到相册") }
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OfficialSourceUrlRow(
                            label = "学校后勤服务网 → 快速通道 → 电费充值",
                            url = SWPU_LOGISTICS_URL,
                            onClick = { openExternalUrl(SWPU_LOGISTICS_URL) },
                        )
                        OfficialSourceUrlRow(
                            label = "农行缴费原页（${campus.label}）",
                            url = campus.officialQueryUrl,
                            onClick = { openExternalUrl(campus.officialQueryUrl) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(100.dp))
        }
    }
}

@Composable
private fun ElectricityCaptchaDialog(
    query: PendingElectricityQuery,
    onDismiss: () -> Unit,
    onVerify: (Int) -> Unit,
) {
    val captcha = query.captcha
    var position by remember(captcha) { mutableStateOf(0f) }
    var moved by remember(captcha) { mutableStateOf(false) }
    val maxPosition = (captcha.bg.width - captcha.piece.width).toFloat()
    val background = remember(captcha) { captcha.bg.asImageBitmap() }
    val piece = remember(captcha) { captcha.piece.asImageBitmap() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("图形验证码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(query.message ?: "拖动滑块，让拼图对齐缺口。")
                BoxWithConstraints(
                    Modifier.fillMaxWidth().aspectRatio(captcha.bg.width.toFloat() / captcha.bg.height),
                ) {
                    val pixelWidth = maxWidth / captcha.bg.width.toFloat()
                    Image(
                        background,
                        contentDescription = "验证码背景",
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.FillBounds,
                    )
                    Image(
                        piece,
                        contentDescription = null,
                        modifier = Modifier.offset(x = pixelWidth * position)
                            .width(pixelWidth * captcha.piece.width.toFloat()).fillMaxHeight(),
                        contentScale = ContentScale.FillBounds,
                    )
                }
                Slider(
                    value = position,
                    onValueChange = {
                        position = it
                        moved = true
                    },
                    valueRange = 0f..maxPosition,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onVerify(position.roundToInt()) }, enabled = moved) { Text("验证") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun saveElectricityQr(context: Context, drawable: Int) {
    val resolver = context.contentResolver
    val campus = if (drawable == R.drawable.electricity_qr_chengdu) "成都" else "南充"
    val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "轻柚-${campus}电费缴费码.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (modern) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/QingYou")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("无法创建图片")
    try {
        val output = resolver.openOutputStream(uri) ?: throw IOException("无法写入图片")
        output.use { stream ->
            context.resources.openRawResource(drawable).use { it.copyTo(stream) }
        }
        if (modern) {
            val published = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            if (resolver.update(uri, published, null, null) == 0) throw IOException("无法保存图片")
        }
    } catch (e: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        throw e
    }
}

@Composable
private fun CampusPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .background(
                if (selected) SettingsAccents.Orange.copy(alpha = 0.14f)
                else scheme.onSurface.copy(alpha = 0.05f),
            )
            .border(
                width = 1.dp,
                color = if (selected) SettingsAccents.Orange else Color.Transparent,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) SettingsAccents.Orange else scheme.onSurface,
        )
    }
}

@Composable
private fun BuildingSelector(
    buildings: List<ElectricityBuilding>,
    selected: String?,
    expanded: Boolean,
    isDark: Boolean,
    onToggle: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(scheme.onSurface.copy(alpha = if (isDark) 0.10f else 0.06f))
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                selected ?: "请选择楼栋",
                fontSize = 14.sp,
                color = if (selected == null) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if (expanded) "收起列表" else "展开列表",
                Modifier.size(20.dp),
                tint = scheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.onSurface.copy(alpha = if (isDark) 0.06f else 0.03f))
                    .padding(vertical = 4.dp),
            ) {
                val listScroll = rememberScrollState()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .verticalScroll(listScroll),
                ) {
                    buildings.forEach { b ->
                        val chosen = b.label == selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(b.label) }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                b.label,
                                fontSize = 13.5.sp,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (chosen) SettingsAccents.Orange else scheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (chosen) {
                                Text("已选", fontSize = 11.5.sp, color = SettingsAccents.Orange)
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun OfficialSourceUrlRow(
    label: String,
    url: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.onSurface.copy(alpha = 0.04f))
            .border(1.dp, scheme.onSurface.copy(alpha = 0.08f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                label,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
            )
            Text(
                url,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = SettingsAccents.Blue,
                textDecoration = TextDecoration.Underline,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            Icons.Outlined.ChevronRight,
            null,
            Modifier.size(16.dp),
            tint = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BillRow(
    label: String,
    value: String,
    highlight: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            fontSize = if (highlight) 13.5.sp else 12.5.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            fontSize = if (highlight) 15.sp else 13.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
            color = if (highlight) SettingsAccents.Orange else scheme.onSurface,
        )
    }
}
