package com.example.smsrelay.forwarder

import android.util.Base64
import com.example.smsrelay.data.EmailConfig
import com.example.smsrelay.data.TargetConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket
import java.nio.charset.StandardCharsets
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** 原生 SMTP 实现，避免引入 JavaMail 在 Android 上的兼容问题 */
object SmtpForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is EmailConfig)
        withContext(Dispatchers.IO) { sendBlocking(config, payload) }
    }

    private fun b64(text: String): String =
        Base64.encodeToString(text.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)

    private fun b64Bytes(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun sendBlocking(config: EmailConfig, payload: ForwardPayload) {
        require(config.smtpHost.isNotBlank()) { "SMTP 服务器为空" }
        val recipients = config.recipients()
        require(recipients.isNotEmpty()) { "收件人为空" }
        val from = config.from.ifBlank { config.username }

        var socket: Socket? = null
        var reader: BufferedReader? = null
        var writer: BufferedWriter? = null
        try {
            val connected: Socket = if (config.security == "SSL") {
                (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(config.smtpHost, config.smtpPort)
            } else {
                Socket(config.smtpHost, config.smtpPort)
            }
            socket = connected
            connected.soTimeout = 20_000
            reader = BufferedReader(InputStreamReader(connected.getInputStream(), StandardCharsets.UTF_8))
            writer = BufferedWriter(OutputStreamWriter(connected.getOutputStream(), StandardCharsets.UTF_8))

            fun readResponse(): String {
                val lines = mutableListOf<String>()
                while (true) {
                    val line = reader!!.readLine() ?: throw IOException("SMTP 连接被关闭")
                    lines.add(line)
                    if (line.length < 4 || line[3] != '-') break
                }
                return lines.joinToString("\n")
            }

            fun command(cmd: String): String {
                writer!!.write(cmd)
                writer!!.write("\r\n")
                writer!!.flush()
                return readResponse()
            }

            fun requireCode(response: String, code: String) {
                if (!response.startsWith(code)) {
                    throw ForwardException("期望 $code，收到: ${response.take(200)}")
                }
            }

            requireCode(readResponse(), "220")
            requireCode(command("EHLO android.local"), "250")

            if (config.security == "STARTTLS") {
                requireCode(command("STARTTLS"), "220")
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(
                    socket, config.smtpHost, config.smtpPort, true
                ) as SSLSocket
                ssl.startHandshake()
                socket = ssl
                reader = BufferedReader(InputStreamReader(ssl.getInputStream(), StandardCharsets.UTF_8))
                writer = BufferedWriter(OutputStreamWriter(ssl.getOutputStream(), StandardCharsets.UTF_8))
                requireCode(command("EHLO android.local"), "250")
            }

            if (config.username.isNotBlank()) {
                requireCode(command("AUTH LOGIN"), "334")
                requireCode(command(b64(config.username)), "334")
                requireCode(command(b64(config.password)), "235")
            }

            requireCode(command("MAIL FROM:<$from>"), "250")
            recipients.forEach { addr ->
                val resp = command("RCPT TO:<$addr>")
                if (!resp.startsWith("250") && !resp.startsWith("251")) {
                    throw ForwardException("RCPT TO 失败: ${resp.take(200)}")
                }
            }
            requireCode(command("DATA"), "354")

            val subject = "短信转发：${payload.sender}"
            val encodedBody = b64Bytes(payload.formatted().toByteArray(StandardCharsets.UTF_8))
                .chunked(76).joinToString("\r\n")
            val mime = buildString {
                append("From: <$from>\r\n")
                append("To: ${recipients.joinToString(", ")}\r\n")
                append("Subject: =?UTF-8?B?${b64(subject)}?=\r\n")
                append("MIME-Version: 1.0\r\n")
                append("Content-Type: text/plain; charset=UTF-8\r\n")
                append("Content-Transfer-Encoding: base64\r\n")
                append("\r\n")
                append(encodedBody)
                append("\r\n.\r\n")
            }
            writer.write(mime)
            writer.flush()
            requireCode(readResponse(), "250")
            runCatching { command("QUIT") }
        } finally {
            runCatching { writer?.close() }
            runCatching { reader?.close() }
            runCatching { socket?.close() }
        }
    }
}
