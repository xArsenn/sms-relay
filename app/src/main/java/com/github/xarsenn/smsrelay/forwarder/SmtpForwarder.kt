package com.github.xarsenn.smsrelay.forwarder

import android.util.Base64
import com.github.xarsenn.smsrelay.data.EmailConfig
import com.github.xarsenn.smsrelay.data.TargetConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import com.github.xarsenn.smsrelay.ui.I18n

/** 原生 SMTP 实现，支持 SSL / STARTTLS 与 AUTH PLAIN / LOGIN 自动协商 */
object SmtpForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is EmailConfig)
        withContext(Dispatchers.IO) { sendBlocking(config, payload) }
    }

    private const val TIMEOUT_MS = 20_000

    private fun b64(text: String): String =
        Base64.encodeToString(text.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)

    private fun b64Bytes(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun sendBlocking(config: EmailConfig, payload: ForwardPayload) {
        require(config.smtpHost.isNotBlank()) { I18n.t("SMTP 服务器为空", "SMTP host is empty") }
        val recipients = config.recipients()
        require(recipients.isNotEmpty()) { I18n.t("收件人为空", "No recipients configured") }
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
            connected.soTimeout = TIMEOUT_MS
            reader = BufferedReader(InputStreamReader(connected.getInputStream(), StandardCharsets.UTF_8))
            writer = BufferedWriter(OutputStreamWriter(connected.getOutputStream(), StandardCharsets.UTF_8))

            fun readResponse(): String {
                val lines = mutableListOf<String>()
                while (true) {
                    val line = reader!!.readLine() ?: throw IOException(I18n.t("SMTP 连接被关闭", "SMTP connection closed"))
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
                    throw ForwardException(I18n.t("期望 $code，收到: ${response.take(200)}",
                        "Expected $code, got: ${response.take(200)}"))
                }
            }

            requireCode(readResponse(), "220")
            var ehlo = command("EHLO android.local")
            requireCode(ehlo, "250")

            if (config.security == "STARTTLS") {
                requireCode(command("STARTTLS"), "220")
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(
                    socket, config.smtpHost, config.smtpPort, true
                ) as SSLSocket
                ssl.soTimeout = TIMEOUT_MS
                ssl.startHandshake()
                socket = ssl
                reader = BufferedReader(InputStreamReader(ssl.getInputStream(), StandardCharsets.UTF_8))
                writer = BufferedWriter(OutputStreamWriter(ssl.getOutputStream(), StandardCharsets.UTF_8))
                ehlo = command("EHLO android.local")
                requireCode(ehlo, "250")
            }

            val authCaps = ehlo.lines()
                .firstOrNull { it.uppercase(Locale.ROOT).contains("AUTH ") }
                .orEmpty()
                .uppercase(Locale.ROOT)
            val supportsPlain = "PLAIN" in authCaps
            val supportsLogin = "LOGIN" in authCaps

            if (config.username.isNotBlank()) {
                authenticate(
                    username = config.username,
                    password = config.password,
                    supportsPlain = supportsPlain,
                    supportsLogin = supportsLogin,
                    command = ::command,
                    requireCode = ::requireCode
                )
            }

            requireCode(command("MAIL FROM:<$from>"), "250")
            recipients.forEach { addr ->
                val resp = command("RCPT TO:<$addr>")
                if (!resp.startsWith("250") && !resp.startsWith("251")) {
                    throw ForwardException(I18n.t("RCPT TO 失败: ${resp.take(200)}", "RCPT TO failed: ${resp.take(200)}"))
                }
            }
            requireCode(command("DATA"), "354")

            val subject = payload.render(config.subject.ifBlank {
            I18n.t("短信转发：{sender}", "SMS Relay: {sender}")
        })
                .replace("\r", " ").replace("\n", " ").take(200)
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

    private fun authenticate(
        username: String,
        password: String,
        supportsPlain: Boolean,
        supportsLogin: Boolean,
        command: (String) -> String,
        requireCode: (String, String) -> Unit
    ) {
        val tryPlain = supportsPlain || (!supportsPlain && !supportsLogin)
        val tryLogin = supportsLogin || (!supportsPlain && !supportsLogin)
        val errors = mutableListOf<String>()
        if (tryPlain) {
            val resp = command("AUTH PLAIN ${b64("\u0000$username\u0000$password")}")
            if (resp.startsWith("235")) return
            errors += "AUTH PLAIN: ${resp.take(120)}"
            if (resp.startsWith("504") || resp.startsWith("502")) {
                // 服务器不认 PLAIN，继续尝试 LOGIN
            } else {
                throw ForwardException(authFailureMessage(resp))
            }
        }
        if (tryLogin) {
            requireCode(command("AUTH LOGIN"), "334")
            requireCode(command(b64(username)), "334")
            val resp = command(b64(password))
            if (!resp.startsWith("235")) throw ForwardException(authFailureMessage(resp))
            return
        }
        throw ForwardException(I18n.t("SMTP 不支持 AUTH PLAIN / LOGIN：${errors.joinToString("; ")}",
            "SMTP does not support AUTH PLAIN / LOGIN: ${errors.joinToString("; ")}"))
    }

    private fun authFailureMessage(resp: String): String = buildString {
        append(I18n.t("SMTP 认证失败: ", "SMTP authentication failed: ")).append(resp.take(200))
        if (resp.contains("535")) {
            append(I18n.t("（腾讯企业邮 / QQ 邮箱需填写「客户端专用密码」或「授权码」，而不是网页登录密码）",
                " (Tencent Exmail / QQ Mail requires an app-specific password or authorization code, not the web login password)"))
        }
    }
}
