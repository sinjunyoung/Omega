package com.sinjunyoung.omega.probe

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * One file of a PS Vita game's PFS decrypted, as psvpfstools (psvpfsparser) does it for game data and DLC
 * (unicv.db, image spec 1 or 4), with the klicensee of the dump's sce_sys/package/work.bin (a NoNpDrm license).
 *
 * Only what reading a single file needs is here. psvpfstools' PfsPageMapper finds which unicv.db table is which
 * file by the HMAC of the file's first sector against each table's first signature; that is done here for the one
 * file asked for. Its type in files.db only matters for its NENC, NICV and DIR bits, which are all clear for an
 * encrypted file (types 0, 1, 6 and 7; FilesDbParser takes a file with type 0 to be encrypted too), so files.db is
 * read only for its header. Every sector is checked against its signature before it is decrypted (icv_gd_verify),
 * so a wrong license or table gives null and never garbage.
 */
object VitaPfs {
    private const val PAGE = 0x400
    private const val SIGNATURE = 0x14
    private const val SIG_HEADER = 0x10
    private const val LICENSE_KEY = 0x50

    // PfsKeys.cpp
    private val HMAC_KEY0 = bytes("E462258B1F3121560745DB62B1436723D2BF80FE")
    private val HMAC_KEY1 = bytes("AFE656BB3C17256A3C809F6E9BF19FDD5A388543")
    private val IV0 = bytes("74D20CC39881C213EE770B1010E4BEA7")

    // F00DNativeKeyEncryptor.cpp: what F00D's kprx_auth_service 0x50001 does to a key with key id 0
    private val CONTRACT_KEY0 = bytes("E12213B48016B0E99AB81F8EC02AD4A2")

    private class Table(val salt: Int, val version: Int, val sectors: Int, val sectorSize: Int, val dbseed: ByteArray, val signatures: ByteArray)

    /** The decrypted file, or null when it is not part of this PFS, the PFS is not game data or a check fails. */
    fun decrypt(encrypted: ByteArray, filesDb: ByteArray, unicvDb: ByteArray, workBin: ByteArray): ByteArray? {
        if (encrypted.isEmpty() || workBin.size < LICENSE_KEY + 0x10 || filesDb.size < 0x20) {
            return null
        }
        val header = ByteBuffer.wrap(filesDb).order(ByteOrder.LITTLE_ENDIAN)
        if (String(filesDb, 0, 8, Charsets.ISO_8859_1) != "SCENGPFS") {
            return null
        }
        val imageSpec = header.getShort(0x0C).toInt() and 0xFFFF
        val keyId = header.getShort(0x0E).toInt() and 0xFFFF
        val filesSalt = header.getInt(0x1C)
        // unicv.db is game data (1) or a DLC (4); savedata and ADDCONT roots use icv.db, and only key id 0 exists
        if ((imageSpec != 1 && imageSpec != 4) || keyId != 0) {
            return null
        }
        val klicensee = workBin.copyOfRange(LICENSE_KEY, LICENSE_KEY + 0x10)
        // CRYPTO_ENGINE_CRYPTO_USE_KEYGEN: every AES of game data is done with the key F00D makes of the klicensee
        val key = SecretKeySpec(aes(Cipher.DECRYPT_MODE, "AES/ECB/NoPadding", SecretKeySpec(CONTRACT_KEY0, "AES"), null, klicensee), "AES")
        val tables = tables(unicvDb) ?: return null
        for (table in tables) {
            if (table.sectors == 0 || table.sectorSize <= 0) {
                continue
            }
            val secret = secret(key, filesSalt, table.salt)
            val first = minOf(encrypted.size, table.sectorSize)
            if (!hmac(hmac(secret, le32(0)), encrypted, 0, first).contentEquals(table.signatures.copyOf(SIGNATURE))) {
                continue
            }
            val sectors = (encrypted.size + table.sectorSize - 1) / table.sectorSize
            return if (sectors == table.sectors) decryptFile(encrypted, table, key, secret, filesSalt) else null
        }
        return null
    }

    /**
     * The SCEIFTBL tables of a unicv.db (sce_irodb_t::read): a header page, then per table a header page and its
     * signature pages, blank pages skipped. A table's salt is the page after its header counted without the
     * database's own header page (off2page), which is its header's page number.
     */
    private fun tables(db: ByteArray): List<Table>? {
        if (db.size < PAGE || String(db, 0, 8, Charsets.ISO_8859_1) != "SCEIRODB") {
            return null
        }
        val buffer = ByteBuffer.wrap(db).order(ByteOrder.LITTLE_ENDIAN)
        if (buffer.getInt(0x0C) != PAGE) {
            return null
        }
        val tables = ArrayList<Table>()
        var page = 1
        val pages = db.size / PAGE
        while (page < pages) {
            val at = page * PAGE
            when (String(db, at, 8, Charsets.ISO_8859_1)) {
                "SCEIFTBL" -> {
                    val version = buffer.getInt(at + 0x08)
                    val pageSize = buffer.getInt(at + 0x0C)
                    val perPage = buffer.getInt(at + 0x10)
                    val sectors = buffer.getInt(at + 0x14)
                    val sectorSize = buffer.getInt(at + 0x18)
                    if (pageSize != PAGE || perPage <= 0 || sectors < 0) {
                        return null
                    }
                    val signaturePages = if (sectors == 0) 0 else (sectors + perPage - 1) / perPage
                    if (page + 1 + signaturePages > pages) {
                        return null
                    }
                    val signatures = ByteArray(sectors * SIGNATURE)
                    var filled = 0
                    for (index in 0 until signaturePages) {
                        val sig = (page + 1 + index) * PAGE
                        val count = buffer.getInt(sig + 8)
                        if (buffer.getInt(sig + 4) != SIGNATURE || count <= 0 || filled + count * SIGNATURE > signatures.size) {
                            return null
                        }
                        System.arraycopy(db, sig + SIG_HEADER, signatures, filled, count * SIGNATURE)
                        filled += count * SIGNATURE
                    }
                    if (filled != signatures.size) {
                        return null
                    }
                    tables += Table(page, version, sectors, sectorSize, db.copyOfRange(at + 0x34, at + 0x48), signatures)
                    page += 1 + signaturePages
                }
                "SCEINULL" -> page++
                else -> {
                    if ((at until at + PAGE).any { db[it].toInt() != 0 }) {
                        return null
                    }
                    page++
                }
            }
        }
        return tables
    }

    /**
     * PfsFile::decrypt_unicv_file through the crypt engine's read path (icv_gd_verify, then cbc_dec): sector i
     * is checked with HMAC-SHA1 keyed by HMAC-SHA1(secret, i), then decrypted with AES-CBC whose IV is the sector's
     * byte offset (little-endian, upper half zero) XOR the tweak key, a tail under 16 bytes XORed with the
     * encrypted last cipher block (AESCBCDecryptWithKeygen_base).
     */
    private fun decryptFile(encrypted: ByteArray, table: Table, key: SecretKeySpec, secret: ByteArray, filesSalt: Int): ByteArray? {
        // scePfsUtilGetGDKeys2 for a table with dbseed (version > 1), else scePfsUtilGetGDKeys (gen_iv)
        val tweakKey = if (table.version > 1) hmac(HMAC_KEY0, table.dbseed) else hmac(HMAC_KEY0, salts(filesSalt, table.salt))
        val out = ByteArray(encrypted.size)
        val cbc = Cipher.getInstance("AES/CBC/NoPadding")
        val ecb = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        for (sector in 0 until table.sectors) {
            val offset = sector.toLong() * table.sectorSize
            val start = offset.toInt()
            val size = minOf(table.sectorSize, encrypted.size - start)
            val signature = table.signatures.copyOfRange(sector * SIGNATURE, (sector + 1) * SIGNATURE)
            if (!hmac(hmac(secret, le32(sector)), encrypted, start, size).contentEquals(signature)) {
                return null
            }
            val iv = ByteArray(16)
            ByteBuffer.wrap(iv).order(ByteOrder.LITTLE_ENDIAN).putLong(0, offset)
            for (i in 0 until 16) {
                iv[i] = (iv[i].toInt() xor tweakKey[i].toInt()).toByte()
            }
            val blocks = size and 0xF.inv()
            if (blocks > 0) {
                cbc.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv))
                cbc.doFinal(encrypted, start, blocks, out, start)
            }
            val tail = size - blocks
            if (tail > 0) {
                val last = if (blocks > 0) encrypted.copyOfRange(start + blocks - 16, start + blocks) else iv
                val mask = ecb.doFinal(last)
                for (i in 0 until tail) {
                    out[start + blocks + i] = (encrypted[start + blocks + i].toInt() xor mask[i].toInt()).toByte()
                }
            }
        }
        return out
    }

    /**
     * scePfsUtilGetSecret for game data (generate_secret_np): HMAC-SHA1 of the salts with hmac_key1, encrypted
     * with the keygen key and iv0 (16 bytes CBC, the last 4 XORed with the encrypted first block).
     */
    private fun secret(key: SecretKeySpec, filesSalt: Int, salt: Int): ByteArray {
        val combo = hmac(HMAC_KEY1, salts(filesSalt, salt))
        val first = aes(Cipher.ENCRYPT_MODE, "AES/CBC/NoPadding", key, IV0, combo.copyOf(16))
        val mask = aes(Cipher.ENCRYPT_MODE, "AES/ECB/NoPadding", key, null, first)
        return first + ByteArray(4) { (combo[16 + it].toInt() xor mask[it].toInt()).toByte() }
    }

    // files.db before version 4 has no salt of its own, and then only the table's is hashed
    private fun salts(filesSalt: Int, salt: Int): ByteArray = if (filesSalt == 0) le32(salt) else le32(filesSalt) + le32(salt)

    private fun le32(value: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private fun hmac(key: ByteArray, data: ByteArray, offset: Int = 0, length: Int = data.size): ByteArray =
        Mac.getInstance("HmacSHA1").run {
            init(SecretKeySpec(key, "HmacSHA1"))
            update(data, offset, length)
            doFinal()
        }

    private fun aes(mode: Int, transformation: String, key: SecretKeySpec, iv: ByteArray?, data: ByteArray): ByteArray =
        Cipher.getInstance(transformation).run {
            if (iv == null) init(mode, key) else init(mode, key, IvParameterSpec(iv))
            doFinal(data)
        }

    private fun bytes(hex: String): ByteArray = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
