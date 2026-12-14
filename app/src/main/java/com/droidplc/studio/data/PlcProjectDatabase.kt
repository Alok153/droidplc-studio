package com.droidplc.studio.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.droidplc.studio.engine.BrandProfile
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private fun freshId(raw: String): String = raw.ifEmpty { UUID.randomUUID().toString() }

/** One row of the saved project list. */
data class SavedProject(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val json: String,
)

/** Full persisted app state: ladder program + brand profile + plant scene. */
data class ProjectBundle(
    val program: LadderProgram,
    val brand: BrandProfile,
    val plantScene: Int,
)

/**
 * 100% offline project storage: a single private SQLite database holding every
 * saved program as serialized JSON (all rungs, brand profile, plant scene).
 */
class PlcProjectDatabase(context: Context) : SQLiteOpenHelper(context, "droidplc_projects.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE projects (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                json TEXT NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun save(name: String, json: String): Long =
        writableDatabase.use { db ->
            val cv = android.content.ContentValues().apply {
                put("name", name)
                put("created_at", System.currentTimeMillis())
                put("json", json)
            }
            db.insert("projects", null, cv)
        }

    fun list(): List<SavedProject> =
        readableDatabase.use { db ->
            val out = mutableListOf<SavedProject>()
            db.rawQuery(
                "SELECT _id, name, created_at, json FROM projects ORDER BY created_at DESC",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    out += SavedProject(
                        id = cursor.getLong(0),
                        name = cursor.getString(1),
                        createdAt = cursor.getLong(2),
                        json = cursor.getString(3),
                    )
                }
            }
            out
        }

    fun delete(id: Long) {
        writableDatabase.use { db ->
            db.delete("projects", "_id = ?", arrayOf(id.toString()))
        }
    }
}

// ---------------------------------------------------------------------------
// JSON codec (org.json is bundled with Android - zero extra dependencies)
// ---------------------------------------------------------------------------

object ProjectJson {

    const val FORMAT_VERSION = 1

    fun encode(program: LadderProgram, brand: BrandProfile, plantScene: Int): String {
        val root = JSONObject()
        root.put("format", FORMAT_VERSION)
        root.put("brand", brand.name)
        root.put("plantScene", plantScene)
        root.put("name", program.name)
        val rungs = JSONArray()
        program.rungs.forEach { rung -> rungs.put(encodeRung(rung)) }
        root.put("rungs", rungs)
        return root.toString()
    }

    fun decode(text: String): ProjectBundle? = try {
        val root = JSONObject(text)
        val brand = BrandProfile.valueOf(root.optString("brand", BrandProfile.SIEMENS.name))
        val scene = root.optInt("plantScene", 0)
        val name = root.optString("name", "RESTORED PROJECT")
        val rungs = mutableListOf<LadderRung>()
        val arr = root.optJSONArray("rungs") ?: JSONArray()
        for (i in 0 until arr.length()) {
            decodeRung(arr.getJSONObject(i))?.let { rungs += it }
        }
        if (rungs.isEmpty()) null
        else ProjectBundle(
            program = LadderProgram(name = name, rungs = rungs),
            brand = brand,
            plantScene = scene,
        )
    } catch (e: Exception) {
        null
    }

    // -- rung / element -------------------------------------------------------

    private fun encodeRung(rung: LadderRung): JSONObject {
        val o = JSONObject()
        o.put("title", rung.title)
        o.put("comment", rung.comment)
        o.put("main", encodeList(rung.mainBranch))
        o.put("parallel", encodeList(rung.parallelBranch))
        o.put("output", encodeOutput(rung.outputElement))
        return o
    }

    private fun decodeRung(o: JSONObject): LadderRung? {
        val outObj = o.optJSONObject("output") ?: return null
        return LadderRung(
            id = freshId(o.optString("id")),
            title = o.optString("title", "RUNG"),
            comment = o.optString("comment", ""),
            mainBranch = decodeList(o.optJSONArray("main")),
            parallelBranch = decodeList(o.optJSONArray("parallel")),
            outputElement = decodeOutput(outObj) ?: return null,
        )
    }

    private fun encodeList(elements: List<LadderElement>): JSONArray {
        val arr = JSONArray()
        elements.forEach { el ->
            val o = JSONObject()
            o.put("id", el.id)
            o.put("type", el.type.name)
            o.put("operand", el.operandKind.name)
            o.put("loc", el.location.name)
            o.put("bit", el.bitIndex)
            o.put("ai", el.aiChannel)
            o.put("k", el.compareConstant)
            o.put("desc", el.description)
            arr.put(o)
        }
        return arr
    }

    private fun decodeList(arr: JSONArray?): List<LadderElement> {
        if (arr == null) return emptyList()
        val out = mutableListOf<LadderElement>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out += LadderElement(
                id = freshId(o.optString("id")),
                type = enumOrNull<LadderElementType>(o.optString("type")) ?: continue,
                operandKind = enumOrNull<OperandKind>(o.optString("operand")) ?: OperandKind.BIT,
                location = enumOrNull<MemoryLocation>(o.optString("loc")) ?: MemoryLocation.I,
                bitIndex = o.optInt("bit", 0),
                aiChannel = o.optInt("ai", 0),
                compareConstant = o.optInt("k", 500),
                description = o.optString("desc", ""),
            )
        }
        return out
    }

    private fun encodeOutput(out: LadderOutputElement): JSONObject {
        val o = JSONObject()
        o.put("id", out.id)
        o.put("type", out.type.name)
        o.put("loc", out.location.name)
        o.put("bit", out.bitIndex)
        o.put("timer", out.timerIndex)
        o.put("counter", out.counterIndex)
        o.put("resTimer", out.resetIsTimer)
        o.put("resIndex", out.resetIndex)
        o.put("pt", out.presetMs)
        o.put("pv", out.presetCount)
        o.put("desc", out.description)
        return o
    }

    private fun decodeOutput(o: JSONObject): LadderOutputElement? {
        val type = enumOrNull<LadderOutputType>(o.optString("type")) ?: return null
        return LadderOutputElement(
            id = freshId(o.optString("id")),
            type = type,
            location = enumOrNull<MemoryLocation>(o.optString("loc")) ?: MemoryLocation.Q,
            bitIndex = o.optInt("bit", 0),
            timerIndex = o.optInt("timer", 0),
            counterIndex = o.optInt("counter", 0),
            resetIsTimer = o.optBoolean("resTimer", false),
            resetIndex = o.optInt("resIndex", 0),
            presetMs = o.optLong("pt", 1000L),
            presetCount = o.optInt("pv", 5),
            description = o.optString("desc", ""),
        )
    }

    private inline fun <reified T : Enum<T>> enumOrNull(name: String): T? =
        runCatching { enumValueOf<T>(name) }.getOrNull()
}
