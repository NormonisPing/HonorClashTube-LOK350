package com.example.honorclashtube

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Proxy
import android.net.ProxyInfo
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature

class YouTubeActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!MihomoManager.isRunning) {
            Toast.makeText(this, "代理内核未运行，请先返回检查配置", Toast.LENGTH_LONG).show()
        }

        webView = WebView(this)
        setContentView(webView)

        val targetUrl = intent.getStringExtra("url") ?: "https://www.youtube.com/tv"
        val tvMode = intent.getBooleanExtra("tv_mode", true)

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

        // 优先使用标准接口，不支持则自动降级为 Android 9 反射代理注入
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            val proxyConfig = ProxyConfig.Builder()
                .addProxyRule("http://127.0.0.1:7890")
                .addBypassRule("127.0.0.1")
                .addBypassRule("localhost")
                .build()
            ProxyController.getInstance().setProxyOverride(proxyConfig, { it.run() }) {
                runOnUiThread { webView.loadUrl(targetUrl) }
            }
        } else {
            val ok = setWebViewProxyLegacy("127.0.0.1", 7890)
            Toast.makeText(
                this,
                if (ok) "已启用兼容模式代理 (127.0.0.1:7890)" else "代理注入失败，尝试加载",
                Toast.LENGTH_SHORT
            ).show()
            webView.loadUrl(targetUrl)
        }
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
