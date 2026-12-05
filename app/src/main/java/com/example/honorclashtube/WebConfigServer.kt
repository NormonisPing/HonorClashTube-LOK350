package com.example.honorclashtube

import android.content.Context
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class WebConfigServer(
    private val context: Context,
    private val port: Int = 8899
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread {
            try {
                val server = ServerSocket(port)
                serverSocket = server
                while (running.get()) {
                    val client = server.accept()
                    Thread { handleClient(client) }.start()
                }
            } catch (_: Throwable) {
            }
        }.start()
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Throwable) {}
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 10000
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val headerBytes = ArrayList<Byte>()
            var b: Int
            var endSeq = 0
            while (input.read().also { b = it } != -1) {
                headerBytes.add(b.toByte())
                endSeq = when {
                    endSeq == 0 && b == 13 -> 1
                    endSeq == 1 && b == 10 -> 2
                    endSeq == 2 && b == 13 -> 3
                    endSeq == 3 && b == 10 -> 4
                    else -> 0
                }
                if (endSeq == 4) break
            }
            if (headerBytes.isEmpty()) return

            val headerText = String(headerBytes.toByteArray(), Charsets.UTF_8)
            val lines = headerText.split("\r\n")
            val requestParts = (lines.firstOrNull() ?: return).split(" ")
            val method = requestParts.getOrNull(0) ?: "GET"
            val path = requestParts.getOrNull(1) ?: "/"

            var contentLength = 0
            for (line in lines.drop(1)) {
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            val body = if (contentLength > 0) {
                val buf = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = input.read(buf, readTotal, contentLength - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                String(buf, 0, readTotal, Charsets.UTF_8)
            } else ""

            when {
                method == "GET" && path == "/" -> sendResponse(output, "text/html; charset=utf-8", buildHtmlPage())
                method == "GET" && path == "/api/status" -> {
                    val json = JSONObject().apply {
                        put("running", MihomoManager.isRunning)
                        put("logs", MihomoManager.getRecentLogs())
                    }
                    sendResponse(output, "application/json; charset=utf-8", json.toString())
                }
                method == "POST" && path == "/api/save" -> {
                    val res = handleSaveConfig(body)
                    sendResponse(output, "application/json; charset=utf-8", res.toString())
                }
                else -> sendResponse(output, "text/plain; charset=utf-8", "Not Found", "404 Not Found")
            }
        } catch (_: Throwable) {
        } finally {
            try { socket.close() } catch (_: Throwable) {}
        }
    }

    private fun handleSaveConfig(body: String): JSONObject {
        return try {
            val req = JSONObject(body)
            val type = req.optString("type")
            val content = req.optString("content").trim()
            if (content.isEmpty()) {
                return JSONObject().put("ok", false).put("msg", "内容不能为空")
            }

            val finalYaml = when (type) {
                "url" -> ConfigBuilder.buildFromUrl(content)
                "yaml" -> ConfigBuilder.buildFromYaml(content)
                "link" -> ConfigBuilder.buildFromLinks(content)
                else -> throw RuntimeException("未知配置类型")
            }

            MihomoManager.getConfigFile(context).writeText(finalYaml, Charsets.UTF_8)
            val started = MihomoManager.start(context)
            JSONObject()
                .put("ok", started)
                .put("msg", if (started) "配置已保存并成功启动代理！现在可以在电视上打开 YouTube 了。" else "配置已保存，但内核启动失败，请查看日志。")
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("msg", "处理失败：${t.message}")
        }
    }

    private fun sendResponse(output: OutputStream, contentType: String, body: String, status: String = "200 OK") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun buildHtmlPage(): String = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>荣耀智慧屏代理配置</title>
<style>
  body { font-family: -apple-system, sans-serif; background: #0f1115; color: #eee; margin: 0; padding: 20px; }
  .card { max-width: 680px; margin: 0 auto; background: #1a1e26; border-radius: 12px; padding: 20px; }
  h2 { margin-top: 0; color: #fff; }
  .tabs { display: flex; gap: 8px; margin-bottom: 16px; }
  .tab { flex: 1; padding: 10px; border: none; border-radius: 8px; background: #2a3140; color: #ccc; cursor: pointer; font-size: 14px; }
  .tab.active { background: #e50914; color: #fff; font-weight: bold; }
  textarea, input[type=text] { width: 100%; box-sizing: border-box; background: #101318; color: #fff; border: 1px solid #333c4d; border-radius: 8px; padding: 12px; font-size: 14px; }
  textarea { height: 200px; font-family: monospace; }
  .btn { width: 100%; margin-top: 14px; padding: 14px; background: #2563eb; color: #fff; border: none; border-radius: 8px; font-size: 16px; font-weight: bold; cursor: pointer; }
  .msg { margin-top: 12px; padding: 10px; border-radius: 8px; display: none; }
  pre { background: #101318; padding: 12px; border-radius: 8px; font-size: 12px; color: #94a3b8; overflow-x: auto; max-height: 220px; }
</style>
</head>
<body>
<div class="card">
  <h2>荣耀智慧屏 · FlClash 内核配置</h2>
  <div class="tabs">
    <button class="tab active" onclick="setMode('url', this)">机场订阅链接</button>
    <button class="tab" onclick="setMode('yaml', this)">本地 YAML 配置</button>
    <button class="tab" onclick="setMode('link', this)">单条节点链接</button>
  </div>
  <div id="hint" style="margin-bottom:8px;color:#94a3b8;font-size:13px;">粘贴你的 Clash / FlClash 机场订阅 URL：</div>
  <input type="file" id="yamlFile" accept=".yaml,.yml,.txt" style="display:none;margin-bottom:10px;" onchange="loadYamlFile(this)">
  <textarea id="content" placeholder="https://..."></textarea>
  <button class="btn" onclick="saveConfig()">保存并启动代理</button>
  <div id="msg" class="msg"></div>
  <h3 style="margin-top:20px;font-size:15px;">内核运行状态与日志</h3>
  <pre id="logs">加载中...</pre>
</div>
<script>
let mode = 'url';
function setMode(m, btn) {
  mode = m;
  document.querySelectorAll('.tab').forEach(b => b.classList.remove('active'));
  btn.classList.add('active');
  const ta = document.getElementById('content');
  const hint = document.getElementById('hint');
  const fileInput = document.getElementById('yamlFile');
  if (m === 'url') {
    hint.innerText = '粘贴你的 Clash / FlClash 机场订阅 URL：';
    ta.placeholder = 'https://example.com/subscribe?...';
    fileInput.style.display = 'none';
  } else if (m === 'yaml') {
    hint.innerText = '直接粘贴 YAML 内容，或选择本地 .yaml 文件：';
    ta.placeholder = 'proxies:\n  - name: ...';
    fileInput.style.display = 'block';
  } else {
    hint.innerText = '粘贴单条或多条节点链接（每行一条，支持 vmess:// vless:// trojan:// ss://）：';
    ta.placeholder = 'vmess://...\nvless://...\ntrojan://...\nss://...';
    fileInput.style.display = 'none';
  }
}
function loadYamlFile(input) {
  const file = input.files[0];
  if (!file) return;
  const reader = new FileReader();
  reader.onload = e => { document.getElementById('content').value = e.target.result; };
  reader.readAsText(file);
}
async function saveConfig() {
  const msg = document.getElementById('msg');
  msg.style.display = 'block';
  msg.style.background = '#334155';
  msg.innerText = '正在保存并启动代理内核...';
  try {
    const res = await fetch('/api/save', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({ type: mode, content: document.getElementById('content').value })
    });
    const data = await res.json();
    msg.style.background = data.ok ? '#166534' : '#991b1b';
    msg.innerText = data.msg;
    refreshStatus();
  } catch (e) {
    msg.style.background = '#991b1b';
    msg.innerText = '请求失败: ' + e;
  }
}
async function refreshStatus() {
  try {
    const res = await fetch('/api/status');
    const data = await res.json();
    document.getElementById('logs').innerText = (data.running ? '[运行中]\n' : '[未运行]\n') + (data.logs || '暂无日志');
  } catch (e) {}
}
refreshStatus();
setInterval(refreshStatus, 4000);
</script>
</body>
</html>"""
}
