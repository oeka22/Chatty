package de.chatty.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Message(
    val role: String, // "user" | "assistant" | "info"
    var text: String,
    val time: Long = System.currentTimeMillis(),
    var provider: String? = null,
    var lang: String? = null,
)

class Conversation(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "Neues Gespräch",
    val created: Long = System.currentTimeMillis(),
    var updated: Long = System.currentTimeMillis(),
    val messages: MutableList<Message> = mutableListOf(),
) {
    fun toJson(): JSONObject {
        val arr = JSONArray()
        messages.forEach {
            arr.put(
                JSONObject().put("role", it.role).put("text", it.text).put("time", it.time)
                    .put("provider", it.provider ?: "").put("lang", it.lang ?: "")
            )
        }
        return JSONObject().put("id", id).put("title", title).put("created", created)
            .put("updated", updated).put("messages", arr)
    }

    companion object {
        fun fromJson(o: JSONObject): Conversation {
            val c = Conversation(
                id = o.getString("id"),
                title = o.optString("title", "Gespräch"),
                created = o.optLong("created"),
                updated = o.optLong("updated"),
            )
            val arr = o.optJSONArray("messages") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                c.messages.add(
                    Message(
                        m.optString("role"), m.optString("text"), m.optLong("time"),
                        m.optString("provider").ifEmpty { null }, m.optString("lang").ifEmpty { null },
                    )
                )
            }
            return c
        }
    }
}

/** Speichert Gespräche als JSON-Dateien im privaten App-Speicher. */
object ConversationStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "chats").apply { mkdirs() }

    fun save(ctx: Context, c: Conversation) {
        if (c.messages.none { it.role == "user" }) return
        c.updated = System.currentTimeMillis()
        try {
            File(dir(ctx), c.id + ".json").writeText(c.toJson().toString())
        } catch (_: Exception) {
        }
    }

    fun load(ctx: Context, id: String): Conversation? = try {
        val f = File(dir(ctx), "$id.json")
        if (f.exists()) Conversation.fromJson(JSONObject(f.readText())) else null
    } catch (_: Exception) {
        null
    }

    fun list(ctx: Context): List<Conversation> = (dir(ctx).listFiles() ?: emptyArray())
        .filter { it.name.endsWith(".json") }
        .mapNotNull {
            try {
                Conversation.fromJson(JSONObject(it.readText()))
            } catch (_: Exception) {
                null
            }
        }
        .sortedByDescending { it.updated }

    fun delete(ctx: Context, id: String) {
        File(dir(ctx), "$id.json").delete()
    }

    fun deleteAll(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
    }
}
