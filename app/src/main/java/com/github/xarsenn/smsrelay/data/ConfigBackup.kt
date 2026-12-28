package com.github.xarsenn.smsrelay.data

import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** 配置导入导出：导出时脱敏所有密钥（含 Webhook URL 参数与认证请求头），导入时保留同名通道的原密钥。 */
object ConfigBackup {
    private val SECRET_KEYS = listOf("password", "secret", "token", "botToken", "sendKey", "deviceKey", "pushKey")
    private val URL_SECRET_PARAMS = setOf("key", "access_token", "token", "secret", "code", "sign", "signature")
    private val HEADER_SECRET_KEYS = setOf("authorization", "token", "secret", "api-key", "x-api-key", "cookie")
    private const val REDACTED = "__REDACTED__"

    fun exportJson(rules: List<RuleEntity>, targets: List<TargetEntity>, prefs: Preferences): String {
        val root = JSONObject()
            .put("app", "sms-relay")
            .put("version", 4)
            .put("exportedAt", System.currentTimeMillis())
            .put("preferences", prefs.exportPrefs())

        val ruleArray = JSONArray()
        rules.forEach { rule ->
            ruleArray.put(
                JSONObject()
                    .put("name", rule.name)
                    .put("senderPattern", rule.senderPattern)
                    .put("bodyPattern", rule.bodyPattern)
                    .put("targetIdsJson", rule.targetIdsJson)
                    .put("enabled", rule.enabled)
                    .put("matchMode", rule.matchMode)
                    .put("priority", rule.priority)
                    .put("stopOnMatch", rule.stopOnMatch)
                    .put("simPattern", rule.simPattern)
                    .put("excludePattern", rule.excludePattern)
                    .put("matchLogic", rule.matchLogic)
                    .put("timeStart", rule.timeStart)
                    .put("timeEnd", rule.timeEnd)
                    .put("weekdays", rule.weekdays)
                    .put("groupName", rule.groupName)
            )
        }
        root.put("rules", ruleArray)

        val targetArray = JSONArray()
        targets.forEach { target ->
            targetArray.put(
                JSONObject()
                    .put("exportId", target.id)
                    .put("name", target.name)
                    .put("type", target.type)
                    .put("configJson", redact(target.configJson))
                    .put("enabled", target.enabled)
                    .put("template", target.template)
                    .put("payloadTemplate", target.payloadTemplate)
            )
        }
        root.put("targets", targetArray)
        return root.toString(2)
    }

    suspend fun importJson(
        json: String,
        db: SmsRelayDatabase,
        store: TargetStore,
        prefs: Preferences
    ): String {
        val root = JSONObject(json)
        require(root.optString("app") == "sms-relay") { "不是 SmsRelay 导出的配置文件" }
        require(root.optInt("version", 1) <= 4) { "配置文件版本过新" }

        val existingTargets = store.observeAll().first()
        var targetCount = 0
        val targetArray = root.optJSONArray("targets") ?: JSONArray()
        val idByExportId = mutableMapOf<Long, Long>()
        for (i in 0 until targetArray.length()) {
            val o = targetArray.optJSONObject(i) ?: continue
            val name = o.optString("name", "导入通道")
            val type = o.optString("type")
            if (type !in TargetType.all) continue
            val incoming = runCatching { JSONObject(o.optString("configJson", "{}")) }.getOrNull() ?: continue
            val matched = existingTargets.firstOrNull { it.name == name && it.type == type }
            val original = runCatching {
                matched?.let { JSONObject(it.configJson) }
            }.getOrNull()
            restoreSecrets(incoming, original)
            val dbId = if (matched != null) {
                store.upsert(
                    TargetEntity(
                        id = matched.id,
                        name = name,
                        type = type,
                        configJson = incoming.toString(),
                        enabled = o.optBoolean("enabled", matched.enabled),
                        template = o.optString("template", matched.template),
                        payloadTemplate = o.optString("payloadTemplate", matched.payloadTemplate)
                    )
                )
                matched.id
            } else {
                store.upsert(
                    TargetEntity(
                        name = name,
                        type = type,
                        configJson = incoming.toString(),
                        enabled = o.optBoolean("enabled", true),
                        template = o.optString("template", ""),
                        payloadTemplate = o.optString("payloadTemplate", "")
                    )
                )
            }
            val exportId = o.optLong("exportId", -1)
            if (exportId >= 0) idByExportId[exportId] = dbId
            targetCount++
        }

        val existingRules = db.ruleDao().observeAll().first()
        var ruleCount = 0
        val ruleArray = root.optJSONArray("rules") ?: JSONArray()
        for (i in 0 until ruleArray.length()) {
            val o = ruleArray.optJSONObject(i) ?: continue
            val name = o.optString("name", "导入规则")
            val oldIds = runCatching { JSONArray(o.optString("targetIdsJson", "[]")) }.getOrDefault(JSONArray())
            val mapped = JSONArray()
            for (j in 0 until oldIds.length()) {
                val oldId = oldIds.optLong(j, -1)
                val newId = idByExportId[oldId] ?: oldId
                if (newId > 0) mapped.put(newId)
            }
            val matched = existingRules.firstOrNull { it.name == name }
            db.ruleDao().upsert(
                RuleEntity(
                    id = matched?.id ?: 0,
                    name = name,
                    senderPattern = o.optString("senderPattern", ""),
                    bodyPattern = o.optString("bodyPattern", ""),
                    targetIdsJson = mapped.toString(),
                    enabled = o.optBoolean("enabled", true),
                    matchMode = o.optString("matchMode", RuleMode.REGEX),
                    priority = o.optInt("priority", 100),
                    stopOnMatch = o.optBoolean("stopOnMatch", false),
                    simPattern = o.optString("simPattern", ""),
                    excludePattern = o.optString("excludePattern", ""),
                    matchLogic = o.optString("matchLogic", RuleLogic.AND),
                    timeStart = o.optString("timeStart", ""),
                    timeEnd = o.optString("timeEnd", ""),
                    weekdays = o.optString("weekdays", ""),
                    groupName = o.optString("groupName", "")
                )
            )
            ruleCount++
        }

        root.optJSONObject("preferences")?.let { prefs.importPrefs(it) }
        return "已导入 $ruleCount 条规则、$targetCount 个通道（密钥留空的通道已保留原密钥）"
    }

    /** 供单元测试与导出共用：脱敏配置 JSON 中所有敏感字段。 */
    fun redact(json: String): String = runCatching {
        val o = JSONObject(json)
        SECRET_KEYS.forEach { key -> if (o.has(key)) o.put(key, "") }
        if (o.has("webhookUrl")) o.put("webhookUrl", redactUrl(o.optString("webhookUrl")))
        if (o.has("headers")) o.put("headers", redactHeaders(o.optString("headers")))
        o.toString()
    }.getOrDefault("{}")

    fun restoreSecrets(target: JSONObject, original: JSONObject?) {
        if (original == null) return
        SECRET_KEYS.forEach { key ->
            val value = target.optString(key, "")
            if (value.isBlank() && original.has(key)) {
                target.put(key, original.optString(key, ""))
            }
        }
        restoreUrlSecret(target, original)
        restoreHeaders(target, original)
    }

    internal fun redactUrl(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val base = url.substring(0, q)
        val query = url.substring(q + 1)
        val parts = query.split("&").map { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) return@map part
            val key = part.substring(0, eq)
            if (key.lowercase() in URL_SECRET_PARAMS) "$key=$REDACTED" else part
        }
        return "$base?${parts.joinToString("&")}"
    }

    private fun restoreUrlSecret(target: JSONObject, original: JSONObject?) {
        val key = "webhookUrl"
        val incoming = target.optString(key, "")
        if (!incoming.contains(REDACTED) || original == null) return
        val originalUrl = original.optString(key, "")
        val incomingBase = incoming.substringBefore('?')
        if (originalUrl.substringBefore('?') == incomingBase) {
            target.put(key, originalUrl)
        }
    }

    internal fun redactHeaders(headers: String): String = headers
        .lines()
        .joinToString("\n") { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) return@joinToString line
            val key = line.substring(0, idx).trim()
            if (key.lowercase() in HEADER_SECRET_KEYS) "$key: $REDACTED" else line
        }

    private fun restoreHeaders(target: JSONObject, original: JSONObject?) {
        val key = "headers"
        val incoming = target.optString(key, "")
        if (!incoming.contains(REDACTED) || original == null) return
        val originalLines = original.optString(key, "").lines().associate { line ->
            val idx = line.indexOf(':')
            if (idx > 0) line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim() else "" to ""
        }
        target.put(
            key,
            incoming.lines().joinToString("\n") { line ->
                val idx = line.indexOf(':')
                if (idx <= 0) return@joinToString line
                val headerName = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                if (value == REDACTED) {
                    val restored = originalLines[headerName.lowercase()]
                    if (restored != null) "$headerName: $restored" else line
                } else line
            }
        )
    }
}
