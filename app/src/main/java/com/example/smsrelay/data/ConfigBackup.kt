package com.example.smsrelay.data

import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** 配置导入导出：导出时脱敏所有密钥，导入时保留同名通道的原密钥。 */
object ConfigBackup {
    private val SECRET_KEYS = listOf("password", "secret", "token", "botToken", "sendKey")

    fun exportJson(rules: List<RuleEntity>, targets: List<TargetEntity>, prefs: Preferences): String {
        val root = JSONObject()
            .put("app", "sms-relay")
            .put("version", 1)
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
        require(root.optInt("version", 1) <= 1) { "配置文件版本过新" }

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
            val dbId = if (matched != null) {
                val original = runCatching { JSONObject(matched.configJson) }.getOrNull()
                restoreSecrets(incoming, original)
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
                    stopOnMatch = o.optBoolean("stopOnMatch", false)
                )
            )
            ruleCount++
        }

        root.optJSONObject("preferences")?.let { prefs.importPrefs(it) }
        return "已导入 $ruleCount 条规则、$targetCount 个通道（密钥留空的通道已保留原密钥）"
    }

    private fun redact(json: String): String = runCatching {
        val o = JSONObject(json)
        SECRET_KEYS.forEach { key -> if (o.has(key)) o.put(key, "") }
        o.toString()
    }.getOrDefault("{}")

    private fun restoreSecrets(target: JSONObject, original: JSONObject?) {
        if (original == null) return
        SECRET_KEYS.forEach { key ->
            val value = target.optString(key, "")
            if (value.isBlank() && original.has(key)) {
                target.put(key, original.optString(key, ""))
            }
        }
    }
}
