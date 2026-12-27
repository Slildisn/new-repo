package com.cyrene.ember3

import com.cyrene.ember3.core.Json
import com.cyrene.ember3.core.RunState
import com.cyrene.ember3.core.RunSummary
import com.cyrene.ember3.core.SaveCodec
import com.cyrene.ember3.core.TuningParams

/** 导入存档后解析出的内容。 */
class ImportedSave(val params: TuningParams, val squadIds: List<String>, val summary: RunSummary)

/**
 * 存档 / 参数 JSON 的应用层封装。
 *
 * 说明：core 的 `SaveCodec.decode` 固定把 `nightWon` 反序列化为 true（纯逻辑层的实现细节），
 * 这里在调用 core 解码前先校验根结构，并从原始 JSON 的 `summary.nightWon` 还原真实胜负，
 * 避免“守夜失败”的存档在标题页/回执里显示成成功。
 */
object SaveSupport {
    fun encode(run: RunState, summary: RunSummary): String = SaveCodec.encode(run, summary)

    /** 严格校验并解析存档；字段缺失/格式不对/小队为空都返回 null，而不是悄悄回退到默认值。 */
    fun decode(text: String): ImportedSave? {
        val parsed = try { Json.parse(text) } catch (e: Exception) { null }
        val root = parsed as? Map<*, *> ?: return null
        val summaryNode = root["summary"] as? Map<*, *> ?: return null
        val squadNode = root["squad"] as? List<*> ?: return null
        if (squadNode.isEmpty()) return null
        if (squadNode.any { it !is String }) return null
        if (root["params"] !is Map<*, *>) return null
        if (summaryNode["score"] !is Number) return null
        val saved = SaveCodec.decode(text) ?: return null
        val won = summaryNode["nightWon"] as? Boolean ?: true
        val summary = saved.summary.copy(nightWon = won)
        return ImportedSave(saved.params, saved.squadIds, summary)
    }

    fun summaryToJson(s: RunSummary): String = Json.stringify(linkedMapOf(
        "nightWon" to s.nightWon,
        "waveReached" to s.waveReached,
        "barricadeLeft" to s.barricadeLeft,
        "score" to s.score,
        "scrapLeft" to s.scrapLeft,
        "repair" to s.repair,
        "noise" to s.noise,
        "specialKills" to s.specialKills,
        "specialsTotal" to s.specialsTotal,
        "noiseEnemies" to s.noiseEnemies,
        "noiseJam" to s.noiseJam,
        "squadNames" to s.squadNames,
        "kills" to s.kills
    ))

    fun summaryFromJson(text: String?): RunSummary? {
        if (text.isNullOrBlank()) return null
        val parsed = try { Json.parse(text) } catch (e: Exception) { null }
        val m = Json.obj(parsed)
        val won = m["nightWon"] as? Boolean ?: return null
        if (m["score"] !is Number) return null
        return RunSummary(
            nightWon = won,
            waveReached = Json.int(m, "waveReached", 0),
            barricadeLeft = Json.dbl(m, "barricadeLeft", 0.0),
            score = Json.int(m, "score", 0),
            scrapLeft = Json.int(m, "scrapLeft", 0),
            repair = Json.int(m, "repair", 0),
            noise = Json.int(m, "noise", 0),
            specialKills = Json.int(m, "specialKills", 0),
            specialsTotal = Json.int(m, "specialsTotal", 0),
            noiseEnemies = Json.int(m, "noiseEnemies", 0),
            noiseJam = Json.dbl(m, "noiseJam", 0.0),
            squadNames = Json.arr(m["squadNames"]).mapNotNull { it as? String },
            kills = Json.arr(m["kills"]).mapNotNull { (it as? Number)?.toInt() }
        )
    }
}
