package com.github.xarsenn.smsrelay

import com.github.xarsenn.smsrelay.data.ConfigBackup
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupTest {
    @Test
    fun redactWecomWebhookKey() {
        val original = """{"webhookUrl":"https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=abc-123-secret"}"""
        val redacted = ConfigBackup.redact(original)
        assertFalse(redacted.contains("abc-123-secret"))
        assertTrue(redacted.contains("__REDACTED__"))
        assertTrue(redacted.contains("qyapi.weixin.qq.com"))

        val restored = JSONObject(redacted)
        ConfigBackup.restoreSecrets(
            restored,
            JSONObject(original)
        )
        assertEquals(
            "https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=abc-123-secret",
            restored.getString("webhookUrl")
        )
    }

    @Test
    fun redactGenericHeadersAndPassword() {
        val original = """{"webhookUrl":"https://example.com/hook?access_token=tok999&foo=bar","headers":"Authorization: Bearer secret123\nX-Tag: keep","password":"p@ss"}"""
        val redacted = ConfigBackup.redact(original)
        assertFalse(redacted.contains("tok999"))
        assertFalse(redacted.contains("secret123"))
        assertFalse(redacted.contains("p@ss"))
        assertTrue(redacted.contains("foo=bar"))
        assertTrue(redacted.contains("X-Tag: keep"))

        val restored = JSONObject(redacted)
        ConfigBackup.restoreSecrets(restored, JSONObject(original))
        assertEquals("p@ss", restored.getString("password"))
        assertTrue(restored.getString("headers").contains("Bearer secret123"))
        assertTrue(restored.getString("webhookUrl").contains("access_token=tok999"))
    }

    @Test
    fun redactBarkDeviceKey() {
        val original = """{"serverUrl":"https://api.day.app","deviceKey":"ABCDEFG123456","title":""}"""
        val redacted = ConfigBackup.redact(original)
        assertFalse(redacted.contains("ABCDEFG123456"))
        val restored = JSONObject(redacted)
        ConfigBackup.restoreSecrets(restored, JSONObject(original))
        assertEquals("ABCDEFG123456", restored.getString("deviceKey"))
    }

    @Test
    fun redactWecomAppSecretAndPushDeerPushKey() {
        val app = """{"corpId":"ww123","secret":"wecom-app-secret-xyz","agentId":"1000002","toUser":"@all"}"""
        val redactedApp = ConfigBackup.redact(app)
        assertFalse(redactedApp.contains("wecom-app-secret-xyz"))
        assertEquals("", JSONObject(redactedApp).getString("secret"))
        val restoredApp = JSONObject(redactedApp)
        ConfigBackup.restoreSecrets(restoredApp, JSONObject(app))
        assertEquals("wecom-app-secret-xyz", restoredApp.getString("secret"))

        val deer = """{"serverUrl":"https://api2.pushdeer.com","pushKey":"PD-9999-secret"}"""
        val redactedDeer = ConfigBackup.redact(deer)
        assertFalse(redactedDeer.contains("PD-9999-secret"))
        val restoredDeer = JSONObject(redactedDeer)
        ConfigBackup.restoreSecrets(restoredDeer, JSONObject(deer))
        assertEquals("PD-9999-secret", restoredDeer.getString("pushKey"))
    }

    @Test
    fun redactDoesNotFabricateSecretForNewTarget() {
        val redacted = JSONObject(ConfigBackup.redact("""{"webhookUrl":"https://example.com/hook?key=__REDACTED__"}"""))
        ConfigBackup.restoreSecrets(redacted, null)
        assertTrue(redacted.getString("webhookUrl").contains("__REDACTED__"))
    }
}
