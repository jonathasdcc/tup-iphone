package com.noop.cloud

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/** Why a copy did not get where it should. Saved by name: do not rename. */
enum class CopyProblem { SIGN_IN, FULL, OFFLINE, NOT_READY, OTHER_PHONE, FOUND, GONE, LOCAL, SERVER, CLOSED }

class CopyStop(val problem: CopyProblem, detail: String? = null) : IOException(detail ?: problem.name)

/** The copy as Google Drive describes it. [install] is the installation of Tup that last wrote it. */
data class DriveCopy(
    val id: String, val bytes: Long, val md5: String?, val modified: String?,
    val install: String?, val firstDay: String?, val days: Int?,
)

/** The few Google Drive calls the copy needs. The permission only lets Tup see files Tup itself made. */
class DriveApi(private val token: String, private val base: String = "https://www.googleapis.com") {

    fun email(): String? = json(get("$base/drive/v3/about?fields=user(emailAddress)")).optJSONObject("user")?.optString("emailAddress")?.ifBlank { null }

    /** The newest copy of Tup in this account, or null. */
    fun find(): DriveCopy? {
        val url = "$base/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = '$NAME' and trashed = false")
            .addQueryParameter("orderBy", "modifiedTime desc").addQueryParameter("pageSize", "1")
            .addQueryParameter("fields", "files($FIELDS)").build().toString()
        return json(get(url)).optJSONArray("files")?.optJSONObject(0)?.let(::read)
    }

    /** This one file, or null when it was deleted or is in the bin. */
    fun copy(id: String): DriveCopy? = try {
        json(get("$base/drive/v3/files/$id?fields=$FIELDS")).takeIf { !it.optBoolean("trashed") }?.let(::read)
    } catch (_: Missing) { null }

    /**
     * Sends [file], over the copy [id] or as a new one. Drive swaps the content only once all of it has
     * arrived, so a connection that drops halfway leaves the copy that was there.
     */
    fun send(file: File, id: String?, install: String, firstDay: String?, days: Int): DriveCopy {
        val about = JSONObject().put("name", NAME).put("mimeType", TYPE).put(
            "appProperties", JSONObject().put(INSTALL, install).put(DAYS, days.toString()).put(FIRST, firstDay ?: JSONObject.NULL),
        )
        val path = if (id == null) "files" else "files/$id"
        val start = Request.Builder().url("$base/upload/drive/v3/$path?uploadType=resumable&fields=$FIELDS")
            .header("X-Upload-Content-Type", TYPE).header("X-Upload-Content-Length", file.length().toString())
            .method(if (id == null) "POST" else "PATCH", about.toString().toRequestBody(JSON))
        val session = call(start) { it.header("Location") } ?: throw CopyStop(CopyProblem.SERVER, "no upload address")
        return read(json(Request.Builder().url(session).put(file.asRequestBody(TYPE.toMediaType()))))
    }

    /** Drive keeps every old version for a month, and they fill the account. Only the [keep] newest stay. */
    fun dropOldVersions(id: String, keep: Int = 2) {
        val all = json(get("$base/drive/v3/files/$id/revisions?pageSize=200&fields=revisions(id,modifiedTime)")).optJSONArray("revisions") ?: JSONArray()
        (0 until all.length()).map { all.getJSONObject(it) }.sortedBy { it.optString("modifiedTime") }.dropLast(keep)
            .forEach { call(Request.Builder().url("$base/drive/v3/files/$id/revisions/${it.getString("id")}").delete()) {} }
    }

    /** Puts an old copy aside under another name, so starting again never deletes it. */
    fun setAside(id: String, name: String) {
        json(Request.Builder().url("$base/drive/v3/files/$id?fields=id").patch(JSONObject().put("name", name).toString().toRequestBody(JSON)))
    }

    fun download(id: String, to: File) = call(get("$base/drive/v3/files/$id?alt=media")) { r ->
        to.outputStream().use { out -> (r.body ?: throw CopyStop(CopyProblem.SERVER)).byteStream().copyTo(out) }
    }

    private class Missing : IOException()

    private fun get(url: String) = Request.Builder().url(url)
    private fun json(b: Request.Builder): JSONObject = call(b) { r -> r.body?.string().orEmpty().let { if (it.isBlank()) JSONObject() else JSONObject(it) } }

    private fun <T> call(b: Request.Builder, use: (Response) -> T): T = try {
        client.newCall(b.header("Authorization", "Bearer $token").build()).execute().use { r ->
            if (r.isSuccessful) use(r) else throw failure(r.code, r.body?.string().orEmpty())
        }
    } catch (e: CopyStop) { throw e } catch (e: Missing) { throw e } catch (e: IOException) {
        throw CopyStop(CopyProblem.OFFLINE, e.message)
    } catch (e: org.json.JSONException) { throw CopyStop(CopyProblem.SERVER, e.message) }

    private fun failure(code: Int, body: String): IOException = when {
        code == 404 -> Missing()
        else -> CopyStop(problemOf(code, body), "HTTP $code")
    }

    companion object {
        const val NAME = "Tup.noopbak"
        private const val TYPE = "application/octet-stream"
        private const val INSTALL = "tupInstall"
        private const val FIRST = "tupFirstDay"
        private const val DAYS = "tupDays"
        private const val FIELDS = "id,size,md5Checksum,modifiedTime,trashed,appProperties"
        private val JSON = "application/json; charset=utf-8".toMediaType()

        // A copy can take minutes on a slow line; what must not happen is waiting for ever on a dead one.
        private val client by lazy {
            OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        }

        fun problemOf(code: Int, body: String): CopyProblem = when {
            code == 401 -> CopyProblem.SIGN_IN
            "storageQuotaExceeded" in body -> CopyProblem.FULL
            "accessNotConfigured" in body || "SERVICE_DISABLED" in body -> CopyProblem.NOT_READY
            "insufficientPermissions" in body || "ACCESS_TOKEN_SCOPE_INSUFFICIENT" in body -> CopyProblem.SIGN_IN
            else -> CopyProblem.SERVER
        }

        private fun read(o: JSONObject): DriveCopy {
            val p = o.optJSONObject("appProperties") ?: JSONObject()
            fun text(from: JSONObject, key: String) = if (from.isNull(key)) null else from.optString(key).ifBlank { null }
            return DriveCopy(
                o.getString("id"), o.optString("size").toLongOrNull() ?: -1, text(o, "md5Checksum"), text(o, "modifiedTime"),
                text(p, INSTALL), text(p, FIRST), text(p, DAYS)?.toIntOrNull(),
            )
        }
    }
}
