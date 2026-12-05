package com.example.honorclashtube

import android.content.Context
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

object MihomoManager {
    private var process: Process? = null
    private val logLines = CopyOnWriteArrayList<String>()
    @Volatile
    var isRunning: Boolean = false
        private set

    var onStatusChanged: ((running: Boolean, latestLog: String) -> Unit)? = null

    fun getConfigFile(context: Context): File {
        val dir = File(context.filesDir, "mihomo")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "config.yaml")
    }

    fun getRecentLogs(): String = logLines.takeLast(15).joinToString("\n")

    @Synchronized
    fun start(context: Context): Boolean {
        stop()
        val configFile = getConfigFile(context)
        if (!configFile.exists()) {
            appendLog("尚未保存代理配置，请先通过手机浏览器配置")
            return false
        }

        val binFile = File(context.applicationInfo.nativeLibraryDir, "libmihomo.so")
        if (!binFile.exists()) {
            appendLog("错误：未找到内核文件 ${binFile.absolutePath}")
            return false
        }

        return try {
            val pb = ProcessBuilder(
                binFile.absolutePath,
                "-d", configFile.parentFile!!.absolutePath,
                "-f", configFile.absolutePath
            )
            pb.redirectErrorStream(true)
            val proc = pb.start()
            process = proc
            isRunning = true
            appendLog("Mihomo 内核已启动 (代理端口 127.0.0.1:7890)")

            Thread {
                try {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line -> appendLog(line) }
                    }
                } catch (_: Throwable) {
                } finally {
                    isRunning = false
                    appendLog("Mihomo 内核已退出")
                }
            }.start()
            true
        } catch (t: Throwable) {
            isRunning = false
            appendLog("内核启动失败: ${t.message}")
            false
        }
    }

    @Synchronized
    fun stop() {
        try {
            process?.destroy()
        } catch (_: Throwable) {
        }
        process = null
        isRunning = false
    }

    private fun appendLog(msg: String) {
        logLines.add(msg)
        while (logLines.size > 50) {
            logLines.removeAt(0)
        }
        onStatusChanged?.invoke(isRunning, msg)
    }
}
