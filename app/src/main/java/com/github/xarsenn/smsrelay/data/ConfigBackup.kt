package com.github.xarsenn.smsrelay.data

import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import com.github.xarsenn.smsrelay.ui.I18n

/** 配置导入导出：导出时脱敏所有密钥（含 Webhook URL 参数与认证请求头），导入时保留同名通道的原密钥。 */
object ConfigBackup {
    private val SECRET_KEYS = listOf("password", "secret", "token", "botToken", "sendKey", "deviceKey", "pushKey")
    private val SECRET_TERMS = listOf("auth", "token", "key", "secret", "password", "pwd", "sign", "cookie", "credential", "code")
    private val URL_FIELDS = listOf("webhookUrl", "serverUrl")
    private val LONG_OPAQUE_SEGMENT = Regex("^[A-Za-z0-9_-]{24,}$")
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
        require(root.optString("app") == "sms-relay") { I18n.t("不是 SmsRelay 导出的配置文件", "Not an SmsRelay export file") }
        require(root.optInt("version", 1) <= 4) { I18n.t("配置文件版本过新", "Config file version is too new") }

        val existingTargets = store.observeAll().first()
        var targetCount = 0
        val targetArray = root.optJSONArray("targets") ?: JSONArray()
        val idByExportId = mutableMapOf<Long, Long>()
        for (i in 0 until targetArray.length()) {
            val o = targetArray.optJSONObject(i) ?: continue
            val name = o.optString("name", I18n.t("导入通道", "Imported channel"))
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
            val name = o.optString("name", I18n.t("导入规则", "Imported rule"))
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
        return I18n.t(
            "已导入 $ruleCount 条规则、$targetCount 个通道（密钥留空的通道已保留原密钥）",
            "Imported $ruleCount rules and $targetCount channels (blank secrets kept existing keys)"
        )
    }

    /** 供单元测试与导出共用：脱敏配置 JSON 中所有敏感字段。 */
    fun redact(json: String): String = runCatching {
        val o = JSONObject(json)
        o.keys().forEach { key ->
            val value = o.optString(key, "")
            when {
                key == "headers" -> o.put(key, redactHeaders(value))
                key in URL_FIELDS -> o.put(key, redactUrl(value))
                key in SECRET_KEYS -> o.put(key, "")
                // 自定义认证字段：X-Auth / ApiToken / appKey / pwd 等一律按关键字脱敏
                isSecretName(key) -> o.put(key, REDACTED)
                // ntfy 私密 topic 写在 URL 路径里时同样可能是凭据
                key == "topic" && LONG_OPAQUE_SEGMENT.matches(value) -> o.put(key, REDACTED)
            }
        }
        o.toString()
    }.getOrDefault("{}")

    fun restoreSecrets(target: JSONObject, original: JSONObject?) {
        if (original == null) return
        target.keys().forEach { key ->
            val value = target.optString(key, "")
            when {
                key == "headers" -> { /* 由 restoreHeaders 单独处理 */ }
                key in URL_FIELDS -> {
                    if (value.contains(REDACTED) && original.has(key)) {
                        target.put(key, restoreUrlField(value, original.optString(key, "")))
                    }
                }
                // 空串（旧字段）或 REDACTED（新字段）都表示「导出时被脱敏」，从原通道回填；
                // 仅对敏感字段生效，避免覆盖用户主动清空的非敏感配置。
                (value.isBlank() || value == REDACTED) &&
                    (key in SECRET_KEYS || isSecretName(key) || key == "topic") &&
                    original.has(key) -> {
                    target.put(key, original.optString(key, ""))
                }
            }
        }
        restoreHeaders(target, original)
    }

    internal fun redactUrl(url: String): String {
        val q = url.indexOf('?')
        val base = if (q >= 0) url.substring(0, q) else url
        val redactedBase = redactUrlPath(base)
        if (q < 0) return redactedBase
        val query = url.substring(q + 1)
        val parts = query.split("&").map { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) return@map part
            val key = part.substring(0, eq)
            if (isSecretName(key)) "$key=$REDACTED" else part
        }
        return "$redactedBase?${parts.joinToString("&")}"
    }

    /** 脱敏 URL 路径中疑似设备密钥 / 私密 topic 的长不透明片段。 */
    private fun redactUrlPath(base: String): String {
        val schemeIdx = base.indexOf("://")
        if (schemeIdx < 0) return base
        val prefix = base.substring(0, schemeIdx + 3)
        val rest = base.substring(schemeIdx + 3)
        val slash = rest.indexOf('/')
        if (slash < 0) return base
        val host = rest.substring(0, slash)
        val path = rest.substring(slash)
        return prefix + host + path.split('/').joinToString("/") { seg ->
            if (LONG_OPAQUE_SEGMENT.matches(seg)) REDACTED else seg
        }
    }

    private fun isSecretName(name: String): Boolean {
        val lower = name.lowercase()
        return SECRET_TERMS.any { lower.contains(it) }
    }

    /**
     * 还原 URL 中的密钥，但保留用户在导入文件里改过的非密钥参数。
     * 完全一致时直接还原原 URL；否则按路径片段 / 查询参数名逐个回填。
     */
    private fun restoreUrlField(incoming: String, original: String): String {
        if (original.isBlank()) return incoming
        if (redactUrl(original) == incoming) return original
        val q = incoming.indexOf('?')
        val inBase = if (q >= 0) incoming.substring(0, q) else incoming
        val inQuery = if (q >= 0) incoming.substring(q + 1) else ""
        val oq = original.indexOf('?')
        val origBase = if (oq >= 0) original.substring(0, oq) else original
        val origQuery = if (oq >= 0) original.substring(oq + 1) else ""
        val origSegments = origBase.split('/')
        val restoredBase = inBase.split('/').mapIndexed { i, seg ->
            if (seg == REDACTED) origSegments.getOrNull(i) ?: seg else seg
        }.joinToString("/")
        if (q < 0 || inQuery.isEmpty()) return restoredBase
        val origParams = origQuery.split("&").mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq > 0) part.substring(0, eq) to part.substring(eq + 1) else null
        }.toMap()
        val restoredQuery = inQuery.split("&").joinToString("&") { part ->
            val eq = part.indexOf('=')
            if (eq > 0 && part.substring(eq + 1) == REDACTED) {
                val name = part.substring(0, eq)
                val value = origParams[name]
                if (value != null) "$name=$value" else part
            } else part
        }
        return "$restoredBase?$restoredQuery"
    }

    internal fun redactHeaders(headers: String): String = headers
        .lines()
        .joinToString("\n") { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) return@joinToString line
            val key = line.substring(0, idx).trim()
            if (isSecretName(key)) "$key: $REDACTED" else line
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
