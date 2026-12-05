package com.example.honorclashtube

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvWebUrl: TextView
    private lateinit var tvLogPreview: TextView
    private var webServer: WebConfigServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tv_proxy_status)
        tvWebUrl = findViewById(R.id.tv_web_url)
        tvLogPreview = findViewById(R.id.tv_log_preview)

        val ip = getLocalIpAddress() ?: "127.0.0.1"
        tvWebUrl.text = "手机/电脑浏览器打开：http://$ip:8899"

        MihomoManager.onStatusChanged = { running, _ ->
            runOnUiThread {
                tvStatus.text = if (running) "代理状态：运行中 (127.0.0.1:7890)" else "代理状态：未运行 / 等待配置"
                tvLogPreview.text = MihomoManager.getRecentLogs()
            }
        }

        // 启动局域网网页配置服务
        webServer = WebConfigServer(this, 8899).also { it.start() }

        // 如果已有本地配置，自动启动内核
        if (MihomoManager.getConfigFile(this).exists()) {
            MihomoManager.start(this)
        } else {
            tvStatus.text = "代理状态：未配置，请用手机访问上方网址"
        }

        findViewById<Button>(R.id.btn_youtube_tv).setOnClickListener {
            openYouTube("https://www.youtube.com/tv", true)
        }

        findViewById<Button>(R.id.btn_youtube_web).setOnClickListener {
            openYouTube("https://m.youtube.com", false)
        }

        findViewById<Button>(R.id.btn_restart_core).setOnClickListener {
            MihomoManager.start(this)
        }
    }

    private fun openYouTube(url: String, tvMode: Boolean) {
        val intent = Intent(this, YouTubeActivity::class.java).apply {
            putExtra("url", url)
            putExtra("tv_mode", tvMode)
        }
        startActivity(intent)
    }

    private fun getLocalIpAddress(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (iface.isLoopback || !iface.isUp) continue
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        webServer?.stop()
        MihomoManager.onStatusChanged = null
    }
}
