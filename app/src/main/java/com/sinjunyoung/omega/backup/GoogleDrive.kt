package com.sinjunyoung.omega.backup

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

data class DriveFile(val id: String, val name: String, val modified: Long)

class GoogleDrive(private val token: String) {
    fun folder(name: String, parent: String?): String =
        find(name, parent, FOLDER_MIME) ?: create(name, parent)

    fun files(folder: String): List<DriveFile> {
        val query = "'${escape(folder)}' in parents and trashed=false and mimeType!='$FOLDER_MIME'"
        val result = mutableListOf<DriveFile>()
        var page: String? = null
        do {
            val url = "$API/files?q=${encode(query)}&fields=${encode("nextPageToken,files(id,name,modifiedTime)")}&pageSize=1000" +
                (page?.let { "&pageToken=${encode(it)}" } ?: "")
            val json = JSONObject(text("GET", url))
            val files = json.optJSONArray("files")
            for (index in 0 until (files?.length() ?: 0)) {
                val item = files!!.getJSONObject(index)
                result += DriveFile(
                    id = item.getString("id"),
                    name = item.getString("name"),
                    modified = runCatching { Instant.parse(item.getString("modifiedTime")).toEpochMilli() }.getOrDefault(0L),
                )
            }
            page = json.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (page != null)
        return result
    }

    fun upload(name: String, folder: String, source: File): String {
        val boundary = "omega${System.nanoTime()}"
        val metadata = JSONObject().put("name", name).put("parents", org.json.JSONArray().put(folder)).toString()
        val head = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n" +
            "--$boundary\r\nContent-Type: application/zip\r\n\r\n"
        val tail = "\r\n--$boundary--\r\n"
        val connection = open("POST", "$UPLOAD/files?uploadType=multipart&fields=id")
        try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            val headBytes = head.toByteArray()
            val tailBytes = tail.toByteArray()
            connection.setFixedLengthStreamingMode(headBytes.size + source.length() + tailBytes.size)
            connection.outputStream.use { output ->
                output.write(headBytes)
                source.inputStream().use { it.copyTo(output) }
                output.write(tailBytes)
            }
            return JSONObject(read(connection)).getString("id")
        } finally {
            connection.disconnect()
        }
    }

    fun download(id: String, destination: File) {
        val connection = open("GET", "$API/files/${encode(id)}?alt=media")
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Drive HTTP $code ${connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()}")
            }
            destination.parentFile?.mkdirs()
            connection.inputStream.use { input -> destination.outputStream().use { input.copyTo(it) } }
        } finally {
            connection.disconnect()
        }
    }

    fun delete(id: String) {
        val connection = open("DELETE", "$API/files/${encode(id)}")
        try {
            val code = connection.responseCode
            if (code !in 200..299 && code != HttpURLConnection.HTTP_NOT_FOUND) {
                throw IOException("Drive HTTP $code")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun find(name: String, parent: String?, mime: String): String? {
        val query = "name='${escape(name)}' and mimeType='$mime' and trashed=false and '${escape(parent ?: "root")}' in parents"
        val json = JSONObject(text("GET", "$API/files?q=${encode(query)}&fields=${encode("files(id)")}"))
        return json.optJSONArray("files")?.takeIf { it.length() > 0 }?.getJSONObject(0)?.getString("id")
    }

    private fun create(name: String, parent: String?): String {
        val body = JSONObject().put("name", name).put("mimeType", FOLDER_MIME)
        parent?.let { body.put("parents", org.json.JSONArray().put(it)) }
        return JSONObject(text("POST", "$API/files?fields=id", body.toString())).getString("id")
    }

    private fun text(method: String, url: String, body: String? = null): String {
        val connection = open(method, url)
        try {
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun read(connection: HttpURLConnection): String {
        val code = connection.responseCode
        if (code == HttpURLConnection.HTTP_UNAUTHORIZED) {
            throw BackupAuthException("Drive HTTP 401")
        }
        val stream: InputStream? = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IOException("Drive HTTP $code $text")
        }
        return text
    }

    private fun open(method: String, url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 120_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("User-Agent", "Omega")
        }

    private fun escape(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
    }
}
