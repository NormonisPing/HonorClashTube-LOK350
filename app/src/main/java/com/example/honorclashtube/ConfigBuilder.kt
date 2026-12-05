package com.example.honorclashtube

import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

object ConfigBuilder {

    fun buildFromUrl(subUrl: String): String {
        val conn = (URL(subUrl.trim()).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("User-Agent", "clash-verge/v1.7.7")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            throw RuntimeException("订阅下载失败，HTTP 状态码: $code")
        }
        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        conn.disconnect()

        if (body.contains("proxies:") || body.contains("proxy-groups:")) {
            return buildFromYaml(body)
        }
        val decoded = tryDecodeBase64(body)
        return buildFromLinks(decoded)
    }
    fun buildFromYaml(rawYaml: String): String {
            val topLevelDropKeys = listOf(
                "port:",
                "socks-port:",
                "mixed-port:",
                "allow-lan:",
                "bind-address:",
                "external-controller:",
                "log-level:"
            )
            val filteredLines = rawYaml.removePrefix("\uFEFF").lines().filterNot { line ->
                topLevelDropKeys.any { key -> line.startsWith(key) }
            }
            val header = """
    mixed-port: 7890
    allow-lan: true
    bind-address: "*"
    external-controller: 0.0.0.0:9090
    log-level: info
    """.trimIndent()
            return header + "\n" + filteredLines.joinToString("\n")
        }
//     fun buildFromYaml(rawYaml: String): String {
//         val filteredLines = rawYaml.lines().filterNot { line ->
//             val t = line.trimStart()
//             t.startsWith("port:") ||
//                 t.startsWith("socks-port:") ||
//                 t.startsWith("mixed-port:") ||
//                 t.startsWith("allow-lan:") ||
//                 t.startsWith("external-controller:")
//         }
//         val header = """
// mixed-port: 7890
// allow-lan: true
// bind-address: "*"
// external-controller: 0.0.0.0:9090
// log-level: info
// """.trimIndent()
//         return header + "\n" + filteredLines.joinToString("\n")
//     }

    fun buildFromLinks(rawText: String): String {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val proxyYamls = mutableListOf<String>()
        val proxyNames = mutableListOf<String>()

        lines.forEachIndexed { idx, line ->
            val parsed = parseSingleLink(line, idx + 1)
            if (parsed != null) {
                proxyNames.add(parsed.first)
                proxyYamls.add(parsed.second)
            }
        }

        if (proxyYamls.isEmpty()) {
            throw RuntimeException("未能解析出有效节点（支持 vmess://, vless://, trojan://, ss://）")
        }

        val namesBlock = proxyNames.joinToString("\n") { "      - \"${escapeYaml(it)}\"" }
        return buildString {
            appendLine("mixed-port: 7890")
            appendLine("allow-lan: true")
            appendLine("bind-address: \"*\"")
            appendLine("mode: rule")
            appendLine("log-level: info")
            appendLine("external-controller: 0.0.0.0:9090")
            appendLine("proxies:")
            proxyYamls.forEach { appendLine(it) }
            appendLine("proxy-groups:")
            appendLine("  - name: PROXY")
            appendLine("    type: select")
            appendLine("    proxies:")
            appendLine(namesBlock)
            appendLine("rules:")
            appendLine("  - MATCH,PROXY")
        }
    }

    private fun parseSingleLink(link: String, index: Int): Pair<String, String>? {
        return try {
            when {
                link.startsWith("vmess://") -> parseVmess(link, index)
                link.startsWith("vless://") -> parseVless(link, index)
                link.startsWith("trojan://") -> parseTrojan(link, index)
                link.startsWith("ss://") -> parseShadowsocks(link, index)
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseVmess(link: String, index: Int): Pair<String, String>? {
        val jsonStr = tryDecodeBase64(link.removePrefix("vmess://"))
        val obj = JSONObject(jsonStr)
        val name = obj.optString("ps").ifEmpty { "VMess-$index" }
        val server = obj.optString("add")
        val port = obj.optInt("port", 443)
        val uuid = obj.optString("id")
        val aid = obj.optInt("aid", 0)
        val net = obj.optString("net", "tcp")
        val tls = obj.optString("tls") == "tls"
        val sni = obj.optString("sni").ifEmpty { obj.optString("host") }
        val path = obj.optString("path", "/")
        val host = obj.optString("host")

        val yaml = buildString {
            appendLine("  - name: \"${escapeYaml(name)}\"")
            appendLine("    type: vmess")
            appendLine("    server: $server")
            appendLine("    port: $port")
            appendLine("    uuid: $uuid")
            appendLine("    alterId: $aid")
            appendLine("    cipher: auto")
            appendLine("    udp: true")
            if (tls) {
                appendLine("    tls: true")
                appendLine("    skip-cert-verify: true")
                if (sni.isNotEmpty()) appendLine("    servername: $sni")
            }
            if (net == "ws") {
                appendLine("    network: ws")
                appendLine("    ws-opts:")
                appendLine("      path: \"${escapeYaml(path)}\"")
                if (host.isNotEmpty()) {
                    appendLine("      headers:")
                    appendLine("        Host: $host")
                }
            }
        }
        return name to yaml.trimEnd()
    }

    private fun parseVless(link: String, index: Int): Pair<String, String>? {
        val uri = Uri.parse(link)
        val name = uri.fragment?.let { urlDecode(it) }?.ifEmpty { "VLESS-$index" } ?: "VLESS-$index"
        val uuid = uri.userInfo ?: return null
        val server = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val security = uri.getQueryParameter("security") ?: ""
        val sni = uri.getQueryParameter("sni") ?: ""
        val type = uri.getQueryParameter("type") ?: "tcp"
        val path = uri.getQueryParameter("path") ?: "/"
        val host = uri.getQueryParameter("host") ?: ""
        val flow = uri.getQueryParameter("flow") ?: ""
        val pbk = uri.getQueryParameter("pbk") ?: ""
        val sid = uri.getQueryParameter("sid") ?: ""
        val fp = uri.getQueryParameter("fp") ?: "chrome"

        val yaml = buildString {
            appendLine("  - name: \"${escapeYaml(name)}\"")
            appendLine("    type: vless")
            appendLine("    server: $server")
            appendLine("    port: $port")
            appendLine("    uuid: $uuid")
            appendLine("    udp: true")
            if (flow.isNotEmpty()) appendLine("    flow: $flow")
            if (security == "tls" || security == "reality") {
                appendLine("    tls: true")
                appendLine("    skip-cert-verify: true")
                appendLine("    client-fingerprint: $fp")
                if (sni.isNotEmpty()) appendLine("    servername: $sni")
            }
            if (security == "reality" && pbk.isNotEmpty()) {
                appendLine("    reality-opts:")
                appendLine("      public-key: $pbk")
                if (sid.isNotEmpty()) appendLine("      short-id: $sid")
            }
            if (type == "ws") {
                appendLine("    network: ws")
                appendLine("    ws-opts:")
                appendLine("      path: \"${escapeYaml(path)}\"")
                if (host.isNotEmpty()) {
                    appendLine("      headers:")
                    appendLine("        Host: $host")
                }
            }
        }
        return name to yaml.trimEnd()
    }

    private fun parseTrojan(link: String, index: Int): Pair<String, String>? {
        val uri = Uri.parse(link)
        val name = uri.fragment?.let { urlDecode(it) }?.ifEmpty { "Trojan-$index" } ?: "Trojan-$index"
        val password = uri.userInfo ?: return null
        val server = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val sni = uri.getQueryParameter("sni") ?: server
        val type = uri.getQueryParameter("type") ?: "tcp"
        val path = uri.getQueryParameter("path") ?: "/"
        val host = uri.getQueryParameter("host") ?: ""

        val yaml = buildString {
            appendLine("  - name: \"${escapeYaml(name)}\"")
            appendLine("    type: trojan")
            appendLine("    server: $server")
            appendLine("    port: $port")
            appendLine("    password: \"${escapeYaml(password)}\"")
            appendLine("    udp: true")
            appendLine("    sni: $sni")
            appendLine("    skip-cert-verify: true")
            if (type == "ws") {
                appendLine("    network: ws")
                appendLine("    ws-opts:")
                appendLine("      path: \"${escapeYaml(path)}\"")
                if (host.isNotEmpty()) {
                    appendLine("      headers:")
                    appendLine("        Host: $host")
                }
            }
        }
        return name to yaml.trimEnd()
    }

    private fun parseShadowsocks(link: String, index: Int): Pair<String, String>? {
        val noScheme = link.removePrefix("ss://")
        val parts = noScheme.split("#", limit = 2)
        val name = if (parts.size == 2 && parts[1].isNotEmpty()) urlDecode(parts[1]) else "SS-$index"
        val mainPart = parts[0].substringBefore("?")

        val (method, password, server, port) = if (mainPart.contains("@")) {
            val userInfoRaw = mainPart.substringBefore("@")
            val hostPort = mainPart.substringAfter("@")
            val decodedUser = if (userInfoRaw.contains(":")) userInfoRaw else tryDecodeBase64(userInfoRaw)
            val m = decodedUser.substringBefore(":")
            val p = decodedUser.substringAfter(":")
            val s = hostPort.substringBeforeLast(":")
            val pt = hostPort.substringAfterLast(":").toIntOrNull() ?: 443
            listOf(m, p, s, pt.toString())
        } else {
            val decoded = tryDecodeBase64(mainPart)
            val userInfo = decoded.substringBefore("@")
            val hostPort = decoded.substringAfter("@")
            val m = userInfo.substringBefore(":")
            val p = userInfo.substringAfter(":")
            val s = hostPort.substringBeforeLast(":")
            val pt = hostPort.substringAfterLast(":").toIntOrNull() ?: 443
            listOf(m, p, s, pt.toString())
        }

        val yaml = buildString {
            appendLine("  - name: \"${escapeYaml(name)}\"")
            appendLine("    type: ss")
            appendLine("    server: $server")
            appendLine("    port: $port")
            appendLine("    cipher: $method")
            appendLine("    password: \"${escapeYaml(password)}\"")
            appendLine("    udp: true")
        }
        return name to yaml.trimEnd()
    }

    private fun tryDecodeBase64(input: String): String {
        val clean = input.trim().replace("-", "+").replace("_", "/")
        val padded = when (clean.length % 4) {
            2 -> "$clean=="
            3 -> "$clean="
            else -> clean
        }
        return try {
            String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Throwable) {
            input
        }
    }

    private fun urlDecode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Throwable) {
        s
    }

    private fun escapeYaml(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
