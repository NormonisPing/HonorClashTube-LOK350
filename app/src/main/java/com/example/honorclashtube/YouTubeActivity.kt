package com.example.honorclashtube

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Proxy
import android.net.ProxyInfo
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.net.URLEncoder

class YouTubeActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var topBar: LinearLayout
    private var homeUrl: String = "https://www.youtube.com/tv"
    private var tvMode: Boolean = true

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!MihomoManager.isRunning) {
            Toast.makeText(this, "代理内核未运行，请先返回检查配置", Toast.LENGTH_LONG).show()
        }

        homeUrl = intent.getStringExtra("url") ?: "https://www.youtube.com/tv"
        tvMode = intent.getBooleanExtra("tv_mode", true)

        // 构建“顶部工具栏 + 下方全屏 WebView”布局
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F1115"))
        }

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#181C24"))
            setPadding(16, 8, 16, 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        topBar.addView(createBarButton("← 后退") {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                Toast.makeText(this, "已经是第一页了", Toast.LENGTH_SHORT).show()
            }
        })

        topBar.addView(createBarButton("⌂ 主页") {
            webView.loadUrl(homeUrl)
        })

        topBar.addView(createBarButton("🔍 搜索") {
            showSearchDialog()
        })

        topBar.addView(createBarButton("↻ 刷新") {
            webView.reload()
        })

        topBar.addView(createBarButton("隐藏栏") {
            topBar.visibility = View.GONE
            webView.requestFocus()
            Toast.makeText(this, "已隐藏工具栏，按遥控器【菜单键】可重新显示", Toast.LENGTH_LONG).show()
        })

        topBar.addView(createBarButton("退出") {
            finish()
        })

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        rootLayout.addView(topBar)
        rootLayout.addView(webView)
        setContentView(rootLayout)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            if (tvMode) {
                userAgentString = "Mozilla/5.0 (SMART-TV; Linux; Tizen 5.0) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/2.2 Chrome/63.0.3239.84 TV Safari/537.36"
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) error?.description else "加载失败"
                    Toast.makeText(this@YouTubeActivity, "页面加载失败: $desc", Toast.LENGTH_LONG).show()
                }
            }
        }
        webView.webChromeClient = WebChromeClient()

        // 注入本机 Mihomo 代理 (127.0.0.1:7890)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            val proxyConfig = ProxyConfig.Builder()
                .addProxyRule("http://127.0.0.1:7890")
                .addBypassRule("127.0.0.1")
                .addBypassRule("localhost")
                .build()
            ProxyController.getInstance().setProxyOverride(proxyConfig, { it.run() }) {
                runOnUiThread { webView.loadUrl(homeUrl) }
            }
        } else {
            val ok = setWebViewProxyLegacy("127.0.0.1", 7890)
            Toast.makeText(
                this,
                if (ok) "已启用兼容模式代理 (127.0.0.1:7890)" else "代理注入失败，尝试加载",
                Toast.LENGTH_SHORT
            ).show()
            webView.loadUrl(homeUrl)
        }
    }

    private fun createBarButton(label: String, onClick: () -> Unit): Button {
        val focusedBg = GradientDrawable().apply {
            setColor(Color.parseColor("#E50914"))
            cornerRadius = 12f
            setStroke(3, Color.WHITE)
        }
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#2B3240"))
            cornerRadius = 12f
        }
        val selector = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusedBg)
            addState(intArrayOf(), normalBg)
        }

        return Button(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            background = selector
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(24, 8, 24, 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                72
            ).apply {
                marginEnd = 14
            }
            setOnClickListener { onClick() }
        }
    }

    private fun showSearchDialog() {
        val input = EditText(this).apply {
            hint = "输入搜索关键词（如 4K HDR / 音乐）"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("搜索 YouTube")
            .setView(input)
            .setPositiveButton("搜索") { _, _ ->
                val kw = input.text.toString().trim()
                if (kw.isNotEmpty()) {
                    val encoded = URLEncoder.encode(kw, "UTF-8")
                    val searchUrl = if (tvMode) {
                        "https://www.youtube.com/tv#/search?q=$encoded"
                    } else {
                        "https://m.youtube.com/results?search_query=$encoded"
                    }
                    webView.loadUrl(searchUrl)
                    webView.requestFocus()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun setWebViewProxyLegacy(host: String, port: Int): Boolean {
        return try {
            System.setProperty("http.proxyHost", host)
            System.setProperty("http.proxyPort", port.toString())
            System.setProperty("https.proxyHost", host)
            System.setProperty("https.proxyPort", port.toString())

            val appContext = applicationContext
            val appClass = Class.forName("android.app.Application")
            val loadedApkField = appClass.getDeclaredField("mLoadedApk").apply { isAccessible = true }
            val loadedApk = loadedApkField.get(appContext)
            val loadedApkClass = Class.forName("android.app.LoadedApk")
            val receiversField = loadedApkClass.getDeclaredField("mReceivers").apply { isAccessible = true }
            val receivers = receiversField.get(loadedApk) as Map<*, *>

            for (receiverMap in receivers.values) {
                val map = receiverMap as? Map<*, *> ?: continue
                for (rec in map.keys) {
                    val clazz = rec?.javaClass ?: continue
                    if (clazz.name.contains("ProxyChangeListener")) {
                        val onReceiveMethod = clazz.getDeclaredMethod(
                            "onReceive",
                            Context::class.java,
                            Intent::class.java
                        )
                        val intent = Intent(Proxy.PROXY_CHANGE_ACTION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                            val proxyInfo = ProxyInfo.buildDirectProxy(host, port)
                            intent.putExtra("android.intent.extra.PROXY_INFO", proxyInfo)
                        }
                        onReceiveMethod.invoke(rec, appContext, intent)
                    }
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // 按遥控器菜单键：随时显示/隐藏顶部工具栏
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            topBar.visibility = if (topBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (topBar.visibility == View.VISIBLE) {
                topBar.getChildAt(0)?.requestFocus()
            } else {
                webView.requestFocus()
            }
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && webView.canGoBack()) {
            webView.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        super.onDestroy()
        webView.destroy()
    }
}
