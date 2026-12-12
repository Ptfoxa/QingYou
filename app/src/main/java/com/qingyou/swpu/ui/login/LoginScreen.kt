package com.qingyou.swpu.ui.login

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.qingyou.swpu.QingYouApplication
import com.qingyou.swpu.data.net.WiseduSwpuClient
import com.qingyou.swpu.ui.glass.CardGlassPipeline
import com.qingyou.swpu.ui.glass.DynamicGradientBackground
import com.qingyou.swpu.ui.glass.GlassActionButton
import com.qingyou.swpu.ui.glass.rememberCardBlurColors
import com.qingyou.swpu.ui.settings.SectionLabel
import com.qingyou.swpu.ui.settings.settingsCardBase
import com.qingyou.swpu.ui.settings.settingsPageBase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported

/**
 * 登录页（方案 C）：
 * - 默认展示轻柚欢迎卡与本机隐私说明；
 * - 点击后在应用内打开西南石油大学官方 HTTPS 教务登录页（支持账号密码+验证码 / 统一身份认证）；
 * - 登录成功后提取会话 Cookie 存入本机加密存储（[com.qingyou.swpu.data.net.SessionCookieStore]），
 *   不保存任何明文密码，不经过任何第三方服务器。
 */
@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    hint: String? = null,
) {
    val ctx = LocalContext.current
    val app = QingYouApplication.deps(ctx)
    val scope = rememberCoroutineScope()
    var showWebView by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(hint) }

    fun captureCookiesAndVerify(auto: Boolean) {
        if (verifying) return
        val cm = CookieManager.getInstance()
        cm.flush()

        // 按路径从宽到窄采集，确保 /jwapp 与 /jwapp/sys/homeapp 作用域 Cookie（如 JSESSIONID / _WEU）均被导入
        val urlsToRead = buildList {
            add(WiseduSwpuClient.DEFAULT_BASE_URL)
            add("${WiseduSwpuClient.DEFAULT_BASE_URL}/jwapp/")
            add("${WiseduSwpuClient.DEFAULT_BASE_URL}/jwapp/sys/homeapp/")
            add("${WiseduSwpuClient.DEFAULT_BASE_URL}/jwapp/sys/homeapp/home/index.html")
            add("${WiseduSwpuClient.DEFAULT_BASE_URL}/jwapp/sys/homeapp/api/home/currentUser.do")
        }.distinct()

        val headers = urlsToRead.mapNotNull { url ->
            cm.getCookie(url)?.let { url.removePrefix(WiseduSwpuClient.DEFAULT_BASE_URL) to it }
        }
        if (!app.cookieStore.importPortalCookies(headers)) {
            if (!auto) error = "尚未检测到登录 Cookie，请先完成登录"
            return
        }
        verifying = true
        error = null
        scope.launch {
            if (auto) delay(500)
            val failReason = runCatching { app.client.verifySession() }
                .getOrElse { "校验异常：${it.message ?: it.javaClass.simpleName}" }
            verifying = false
            if (failReason == null) {
                error = null
                showWebView = false
                onLoggedIn()
            } else if (!auto) {
                error = "会话验证未通过：$failReason"
            }
        }
    }

    if (showWebView) {
        BackHandler { showWebView = false }
        SwpuWebLoginView(
            verifying = verifying,
            error = error,
            onBack = { showWebView = false },
            onHomeReached = { captureCookiesAndVerify(auto = true) },
            onManualConfirm = { captureCookiesAndVerify(auto = false) },
        )
        return
    }

    val scheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val surfaceBase = settingsPageBase()
    val glass = isRuntimeShaderSupported()
    val bgBackdrop = rememberLayerBackdrop()
    val cardShape = remember { RoundedCornerShape(24.dp) }
    val cardColors = rememberCardBlurColors()
    val cardPipeline = remember(cardShape, cardColors) { CardGlassPipeline(cardShape, cardColors) }

    Box(Modifier.fillMaxSize()) {
        DynamicGradientBackground(
            isDark = dark,
            surface = surfaceBase,
            modifier = Modifier.fillMaxSize().layerBackdrop(bgBackdrop),
        )
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
            val lead = (maxHeight / 2 - 110.dp).coerceAtLeast(150.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .widthIn(max = 440.dp)
                        .fillMaxWidth()
                        .height(lead)
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BrandLockup()
                }
                Column(
                    Modifier
                        .widthIn(max = 440.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SectionLabel("西南石油大学 · 教务登录")
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (glass) {
                                    Modifier.drawBackdrop(backdrop = bgBackdrop, pipeline = cardPipeline)
                                } else {
                                    Modifier
                                },
                            ),
                        cornerRadius = 24.dp,
                        insideMargin = PaddingValues(18.dp),
                        colors = CardDefaults.defaultColors(
                            color = if (glass) Color.Transparent else settingsCardBase(),
                            contentColor = scheme.onSurface,
                        ),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Outlined.Lock,
                                    null,
                                    Modifier.size(18.dp),
                                    tint = scheme.primary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "本机隐私与直连承诺",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                )
                            }
                            Text(
                                "将直连官方本科教学服务平台（deanservices.swpu.edu.cn），" +
                                    "支持学号密码、验证码及统一身份认证登录。",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                "本应用不保存明文密码、不接入任何第三方中转服务器；" +
                                    "会话凭据与课表、考试、成绩数据仅加密/私有保存在您的手机本地，退出登录即彻底清除。",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                            )
                        }
                    }

                    error?.let {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            it,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = scheme.error,
                            modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    GlassActionButton(
                        label = "前往教务平台登录",
                        icon = Icons.AutoMirrored.Outlined.Login,
                        enabled = !verifying,
                        loading = verifying,
                        onClick = {
                            error = null
                            showWebView = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        "非西南石油大学官方客户端 · 基于 HZzzHe/GzmtuView (Apache-2.0)",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(36.dp))
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SwpuWebLoginView(
    verifying: Boolean,
    error: String?,
    onBack: () -> Unit,
    onHomeReached: () -> Unit,
    onManualConfirm: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageLoading by remember { mutableStateOf(true) }
    var triggeredSuccess by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .systemBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "教务平台登录",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                Text(
                    if (verifying) "正在校验会话…" else "登录成功进入首页后将自动同步",
                    fontSize = 11.5.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = {
                triggeredSuccess = false
                webViewRef?.reload()
            }) {
                Icon(Icons.Filled.Refresh, "刷新")
            }
            TextButton(
                onClick = onManualConfirm,
                enabled = !verifying,
            ) {
                Icon(Icons.Filled.Check, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("已完成")
            }
        }

        if (error != null) {
            Text(
                error,
                fontSize = 12.sp,
                color = scheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(scheme.errorContainer.copy(alpha = 0.25f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            allowFileAccess = false
                            allowContentAccess = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean {
                                val url = request.url.toString()
                                // 学校未登录跳转会发 http:// 导致 80 端口断连超时，强制升级 HTTPS
                                if (url.startsWith("http://${WiseduSwpuClient.DEFAULT_HOST}")) {
                                    view.loadUrl("https://" + url.removePrefix("http://"))
                                    return true
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                pageLoading = true
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                pageLoading = false
                                CookieManager.getInstance().flush()
                                if (!triggeredSuccess && url != null && isPortalHomeUrl(url)) {
                                    triggeredSuccess = true
                                    onHomeReached()
                                }
                            }
                        }
                        loadUrl(WiseduSwpuClient.LOGIN_URL)
                        webViewRef = this
                    }
                },
            )
            if (pageLoading || verifying) {
                CircularProgressIndicator(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .size(28.dp),
                    strokeWidth = 2.5.dp,
                )
            }
        }
    }
}

private fun isPortalHomeUrl(url: String): Boolean {
    if (url.contains("jwauthapp") || url.contains("login")) return false
    return url.startsWith("${WiseduSwpuClient.DEFAULT_BASE_URL}/jwapp/sys/homeapp/")
}
