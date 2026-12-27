package com.resqnet.data.database

import android.content.Context
import android.util.Log
import com.resqnet.security.DatabaseKeyStore
import net.zetetic.database.sqlcipher.SQLiteDatabase as SqlCipherDatabase
import java.io.File
import java.io.FileInputStream

/**
 * Whole-database encryption at rest with SQLCipher, keyed by a Keystore-wrapped random passphrase.
 *
 * Two layers protect local data:
 *  - this file-level encryption, which hides *everything* in `resqnet.db` (names, coordinates,
 *    timestamps, device identifiers, keys, row counts' contents) from anything reading the file;
 *  - [com.resqnet.data.repository.ContentProtection], which keeps the free-text columns encrypted
 *    with a second, independent Keystore key. It stays in place as defence in depth and because the
 *    outbox and chat payloads are shared with the wire format.
 *
 * Upgrading an installation that already has a plaintext `resqnet.db` is the delicate part, so the
 * procedure is deliberately conservative:
 *  1. checkpoint and close the plaintext database (WAL merged into the main file),
 *  2. export it into a new encrypted file with `sqlcipher_export`,
 *  3. verify the new file (integrity check + schema readable with the key),
 *  4. only then swap: plaintext → `.plaintext-bak`, encrypted → `resqnet.db`,
 *  5. delete the backup.
 *
 * A `.migrating` marker makes an interrupted run recoverable: if the process dies before the swap
 * the plaintext database is still in place; if it dies after, the backup is restored or dropped
 * depending on which file is a valid database. A failed migration always leaves the plaintext
 * database usable and simply returns `false`, so the app keeps working without encryption rather
 * than losing an in-progress SOS.
 */
object DatabaseProtection {

    const val DB_NAME = "resqnet.db"

    private const val TAG = "DatabaseProtection"
    private const val PLAINTEXT_HEADER = "SQLite format 3\u0000"
    private const val HEADER_BYTES = 16
    private const val TEMP_SUFFIX = ".enc-tmp"
    private const val BACKUP_SUFFIX = ".plaintext-bak"
    private const val MARKER_SUFFIX = ".migrating"

    /** Result of preparing the database for this process. */
    class State(val encrypted: Boolean, val passphrase: ByteArray?)

    @Volatile
    private var cached: State? = null

    /**
     * Decides how the database must be opened, migrating a plaintext file the first time it runs.
     * Idempotent and cached per process; safe to call from [android.app.Application.onCreate].
     */
    @Synchronized
    fun ensure(context: Context): State {
        cached?.let { return it }
        val app = context.applicationContext
        val file = app.getDatabasePath(DB_NAME)

        if (!loadSqlCipher()) {
            val state = State(encrypted = false, passphrase = null)
            Log.w(TAG, "SQLCipher native library unavailable; using an unencrypted database")
            cached = state
            return state
        }

        val passphrase = DatabaseKeyStore(app).passphraseOrNull()
        if (passphrase == null) {
            val state = State(encrypted = false, passphrase = null)
            Log.w(TAG, "Keystore key unavailable; using an unencrypted database")
            cached = state
            return state
        }

        val state = when {
            !file.exists() -> State(encrypted = true, passphrase = passphrase)
            isPlaintextFile(file) ->
                if (encryptExistingFile(file, passphrase)) {
                    State(encrypted = true, passphrase = passphrase)
                } else {
                    // Keep the data usable in plaintext and retry on the next start.
                    State(encrypted = false, passphrase = null)
                }
            else -> State(encrypted = true, passphrase = passphrase)
        }
        cached = state
        return state
    }

    /** True when [file] starts with the unencrypted SQLite header. */
    fun isPlaintextFile(file: File): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        return runCatching {
            FileInputStream(file).use { input ->
                val header = ByteArray(HEADER_BYTES)
                val read = input.read(header)
                read == HEADER_BYTES && String(header, Charsets.ISO_8859_1) == PLAINTEXT_HEADER
            }
        }.getOrDefault(false)
    }

    /**
     * Encrypts [file] in place, preserving every row and the schema version. Returns false (with the
     * original file untouched) when anything goes wrong. Must not be called while the database is
     * open, including from a Room migration.
     */
    fun encryptExistingFile(file: File, passphrase: ByteArray): Boolean {
        val parent = file.parentFile
        if (parent == null) {
            Log.e(TAG, "Database file has no parent directory")
            return false
        }
        if (!parent.exists() && !parent.mkdirs()) {
            Log.e(TAG, "Could not create the database directory")
            return false
        }

        val temp = File(parent, file.name + TEMP_SUFFIX)
        val backup = File(parent, file.name + BACKUP_SUFFIX)
        val marker = File(parent, file.name + MARKER_SUFFIX)

        recoverInterrupted(file, temp, backup, marker)
        if (!isPlaintextFile(file)) return file.exists()

        return runCatching {
            checkpointPlaintext(file)
            deleteSidecars(file)
            temp.delete()

            marker.writeText("migrating:${System.currentTimeMillis()}")
            exportToEncrypted(source = file, target = temp, passphrase = passphrase)
            check(verifyEncrypted(temp, passphrase)) { "Encrypted copy failed its integrity check" }

            check(file.renameTo(backup)) { "Could not move the plaintext database aside" }
            if (!temp.renameTo(file)) {
                check(backup.renameTo(file)) { "Plaintext database could not be restored" }
                error("Could not install the encrypted database")
            }
            deleteSidecars(file)
            backup.delete()
            marker.delete()
            Log.i(TAG, "Database encrypted with SQLCipher")
            true
        }.getOrElse { failure ->
            Log.e(TAG, "Encryption failed, keeping the plaintext database: ${failure.javaClass.simpleName}")
            runCatching { temp.delete() }
            runCatching { marker.delete() }
            if (!file.exists() && backup.exists()) runCatching { backup.renameTo(file) }
            false
        }
    }

    /** Test hook: forget the per-process decision. Never used by production code paths. */
    fun resetCache() {
        cached = null
    }

    private fun loadSqlCipher(): Boolean = runCatching { System.loadLibrary("sqlcipher") }.isSuccess

    /**
     * Merges the plaintext write-ahead log into the main file and closes it, so the exported copy
     * cannot miss the most recent writes (an SOS queued seconds before an update, for example).
     */
    private fun checkpointPlaintext(file: File) {
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
        )
        try {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        } finally {
            runCatching { db.close() }
        }
    }

    /**
     * Copies the plaintext database into a new SQLCipher file. `sqlcipher_export` duplicates the
     * schema (including Room's identity table, which is what lets Room validate the file) and all
     * data; the schema version has to be carried over separately.
     */
    private fun exportToEncrypted(source: File, target: File, passphrase: ByteArray) {
        // A null passphrase opens the existing file unkeyed, which is what sqlcipher_export needs
        // as a plaintext source.
        val sourceDb = SqlCipherDatabase.openDatabase(
            source.absolutePath,
            null as ByteArray?,
            null,
            SqlCipherDatabase.OPEN_READONLY,
            null
        )
        val version = try {
            sourceDb.version
        } finally {
            runCatching { sourceDb.close() }
        }

        val targetDb = SqlCipherDatabase.openOrCreateDatabase(target.absolutePath, passphrase, null, null)
        try {
            val attach = targetDb.compileStatement("ATTACH DATABASE ? AS plaintext KEY ''")
            try {
                attach.bindString(1, source.absolutePath)
                attach.execute()
            } finally {
                runCatching { attach.close() }
            }
            targetDb.rawExecSQL("SELECT sqlcipher_export('main', 'plaintext')")
            targetDb.rawExecSQL("DETACH DATABASE plaintext")
            targetDb.version = version
        } finally {
            runCatching { targetDb.close() }
        }
    }

    /** Opens the candidate file with the real key and proves it is complete and readable. */
    private fun verifyEncrypted(file: File, passphrase: ByteArray): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        val db = SqlCipherDatabase.openDatabase(
            file.absolutePath,
            passphrase,
            null,
            SqlCipherDatabase.OPEN_READONLY,
            null
        )
        return try {
            val integrity = db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
            }
            val objects = db.rawQuery("SELECT COUNT(*) FROM sqlite_master", null).use { cursor ->
                cursor.moveToFirst() && cursor.getInt(0) > 0
            }
            integrity && objects
        } catch (failure: Throwable) {
            Log.e(TAG, "Encrypted copy could not be verified: ${failure.javaClass.simpleName}")
            false
        } finally {
            runCatching { db.close() }
        }
    }

    /**
     * Cleans up after a run that was killed mid-migration. The `.migrating` marker is only written
     * once the plaintext file is known to be intact, so it is always safe to fall back to it.
     */
    private fun recoverInterrupted(file: File, temp: File, backup: File, marker: File) {
        if (!marker.exists()) {
            if (temp.exists()) temp.delete()
            return
        }
        Log.w(TAG, "Found an interrupted database encryption; recovering")
        when {
            // The encrypted file made it into place: keep it and drop the leftovers.
            file.exists() && !isPlaintextFile(file) -> {
                backup.delete()
                temp.delete()
            }
            // The plaintext file was moved aside but the encrypted one never landed: put it back.
            backup.exists() -> {
                if (!file.exists()) backup.renameTo(file) else backup.delete()
                temp.delete()
            }
            else -> temp.delete()
        }
        marker.delete()
    }

    private fun deleteSidecars(file: File) {
        listOf("-wal", "-shm").forEach { suffix ->
            val sidecar = File(file.parentFile, file.name + suffix)
            if (sidecar.exists()) sidecar.delete()
        }
    }
}
