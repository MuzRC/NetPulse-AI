package com.muzrc.netpulseai.shizuku

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Shizuku UserService running in shell UID (2000).
 * Executes bounded shell commands and streams APK upgrades via ParcelFileDescriptor
 * without exposing private cache files on shared storage.
 */
@Keep
class ShellUserService() : IShellUserService.Stub() {

    @Suppress("unused")
    constructor(context: Context) : this()

    override fun destroy() {
        exitProcess(0)
    }

    override fun execCommand(command: String?, timeoutSec: Int): String {
        val cmd = command?.trim().orEmpty()
        if (cmd.isEmpty()) return "EXIT:-1\nEmpty command"

        val clampedTimeout = timeoutSec.coerceIn(2, 60).toLong()
        var process: Process? = null
        return try {
            process = ProcessBuilder("sh", "-c", cmd)
                .redirectErrorStream(true)
                .start()

            val sb = StringBuilder()
            val readerThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line = reader.readLine()
                        while (line != null) {
                            if (sb.length < MAX_OUTPUT_CHARS) {
                                sb.append(line).append('\n')
                            }
                            line = reader.readLine()
                        }
                    }
                }
            }
            readerThread.start()

            val finished = process.waitFor(clampedTimeout, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(500)
                return "EXIT:-2\nCommand timed out after ${clampedTimeout}s"
            }

            readerThread.join(1000)
            val exitCode = process.exitValue()
            "EXIT:$exitCode\n${sb.toString().trim()}"
        } catch (e: Exception) {
            "EXIT:-3\n${e.javaClass.simpleName}: ${e.message.orEmpty()}"
        } finally {
            runCatching { process?.destroy() }
        }
    }

    override fun installApkFd(pfd: ParcelFileDescriptor?, sizeBytes: Long): String {
        if (pfd == null || sizeBytes <= 0L) {
            return "EXIT:-1\nInvalid APK descriptor or size"
        }

        var process: Process? = null
        return try {
            process = ProcessBuilder("pm", "install", "-r", "-S", sizeBytes.toString())
                .redirectErrorStream(true)
                .start()

            val sb = StringBuilder()
            val readerThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line = reader.readLine()
                        while (line != null) {
                            if (sb.length < MAX_OUTPUT_CHARS) {
                                sb.append(line).append('\n')
                            }
                            line = reader.readLine()
                        }
                    }
                }
            }
            readerThread.start()

            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                process.outputStream.use { out ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                    }
                    out.flush()
                }
            }

            val finished = process.waitFor(90, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(500)
                return "EXIT:-2\npm install timed out"
            }

            readerThread.join(1500)
            val exitCode = process.exitValue()
            "EXIT:$exitCode\n${sb.toString().trim()}"
        } catch (e: Exception) {
            runCatching { pfd.close() }
            "EXIT:-3\n${e.javaClass.simpleName}: ${e.message.orEmpty()}"
        } finally {
            runCatching { process?.destroy() }
        }
    }

    companion object {
        private const val MAX_OUTPUT_CHARS = 32_768
    }
}
