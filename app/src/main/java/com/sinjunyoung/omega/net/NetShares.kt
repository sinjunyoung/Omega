package com.sinjunyoung.omega.net

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** The SMB shares added as library sources, in the app's private preferences. */
class NetShares(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("omega_network", Context.MODE_PRIVATE)

    init {
        Smb.init(context)
    }

    fun all(): List<NetShare> = try {
        val array = JSONArray(preferences.getString(KEY_SHARES, "[]"))
        (0 until array.length()).map { read(array.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }

    fun get(id: String): NetShare? = all().firstOrNull { it.id == id }

    /** Adds [share] with a new id, or returns the one already added for the same folder. */
    fun add(share: NetShare): NetShare {
        val current = all()
        current.firstOrNull { same(it, share) }?.let { existing ->
            val updated = existing.copy(user = share.user, password = share.password, domain = share.domain)
            write(current.map { if (it.id == existing.id) updated else it })
            return updated
        }
        val added = share.copy(id = UUID.randomUUID().toString().replace("-", "").take(8))
        write(current + added)
        return added
    }

    fun remove(id: String) = write(all().filter { it.id != id })

    private fun same(a: NetShare, b: NetShare): Boolean =
        a.host.equals(b.host, ignoreCase = true) && a.share.equals(b.share, ignoreCase = true) && a.folder.equals(b.folder, ignoreCase = true)

    private fun read(json: JSONObject) = NetShare(
        id = json.getString("id"),
        host = json.getString("host"),
        share = json.getString("share"),
        folder = json.optString("folder"),
        user = json.optString("user"),
        password = json.optString("password"),
        domain = json.optString("domain"),
    )

    private fun write(shares: List<NetShare>) {
        val array = JSONArray()
        for (share in shares) {
            array.put(
                JSONObject()
                    .put("id", share.id)
                    .put("host", share.host)
                    .put("share", share.share)
                    .put("folder", share.folder)
                    .put("user", share.user)
                    .put("password", share.password)
                    .put("domain", share.domain),
            )
        }
        preferences.edit().putString(KEY_SHARES, array.toString()).apply()
        Smb.forget(shares.map { it.id }.toSet())
    }

    private companion object {
        const val KEY_SHARES = "shares"
    }
}
