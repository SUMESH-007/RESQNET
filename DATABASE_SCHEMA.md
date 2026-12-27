# Database schema (Room v2)

Database file: `resqnet.db` in the app's private storage. Version **2**, 14 entities, `exportSchema =
true` (schemas are written to `app/schemas/com.resqnet.data.database.ResqNetDatabase/`). No destructive
migration is configured; `ResqNetMigrations.ALL` contains `MIGRATION_1_2`.

The whole file is **SQLCipher-encrypted** (`net.zetetic:sqlcipher-android` 4.20.0): AES-256 in CBC
mode with a per-page HMAC, SQLCipher 4 defaults. The passphrase is 32 random bytes wrapped by a
non-exportable Android Keystore AES-256-GCM key, so the stored value is ciphertext and the key never
leaves the Keystore. An extracted `resqnet.db` therefore has no readable header, schema, row counts,
names, coordinates or timestamps.

Inside that, a second and independent layer encrypts free text: columns marked *(encrypted)* hold
`enc1:` + Base64 AES-256-GCM ciphertext under a separate per-install Keystore key. Legacy plaintext is
read transparently and re-encrypted in place at service start. The columns are described below as
"in the clear" only in the sense of being stored as ordinary SQLite values once the file itself has
been decrypted — they are not plaintext on disk.

## Tables

### `users`
| Column | Type | Notes |
| --- | --- | --- |
| `userId` | TEXT PK | random device id, never a hardware serial |
| `displayName` | TEXT | 2–40 characters |
| `role` | TEXT | `CITIZEN`, `VOLUNTEER`, `COORDINATOR` |
| `pinHash` | TEXT | Base64 PBKDF2-HMAC-SHA256, 120k iterations |
| `pinSalt` | TEXT | Base64, 16 random bytes |
| `emergencyContactName` | TEXT? | *(encrypted)* |
| `emergencyContactPhone` | TEXT? | *(encrypted)* |
| `photoPath` | TEXT? | app-private file path |
| `createdAt`, `updatedAt` | INTEGER | epoch millis |

### `devices` (index: `lastSeenAt`)
Known peers: `deviceId` PK, `displayName`, `role`, `publicKey`, `transport`, `lastAddress`,
`firstSeenAt`, `lastSeenAt`, `connectCount`, `isSelf`.

### `known_peers`
TOFU pin table: `deviceId` PK, `displayName`, `role`, `publicKey`, `firstSeenAt`, `lastSeenAt`,
`trustState` (`UNKNOWN` / `TOFU_PINNED` / `KEY_CHANGED`), `handshakeCount`.

### `messages` (indices: `conversationKey`, `createdAt`, `status`)
`id` PK, `conversationKey`, `senderId`, `senderName`, `recipientId`, `type`
(`CHAT`/`SOS`/`BROADCAST`/`SAFETY_STATUS`/`ACKNOWLEDGEMENT`/`SOS_CANCELLATION`), `body` *(encrypted)*,
`latitude`, `longitude`, `createdAt`, `receivedAt`, `ttl`, `hopCount`, `status`
(`QUEUED`/`SENT`/`FORWARDED`/`DELIVERED`/`RECEIVED`/`FAILED`), `isMine`, `acknowledgedAt`,
`failureReason`.

v2 additions:

| Column | Type | Notes |
| --- | --- | --- |
| `locationAccuracyMeters` | REAL? | accuracy of an attached chat location |
| `locationTimestamp` | INTEGER? | when that fix was taken |
| `locationIsStale` | INTEGER NOT NULL DEFAULT 0 | stale-fix flag |
| `archived` | INTEGER NOT NULL DEFAULT 0 | exempt from the retention sweep |

### `sos_alerts` (indices: `createdAt`, `status`)
`id` PK, sender, category, `description` *(encrypted)*, coordinates + `locationAccuracyMeters` +
`locationTimestamp` + `locationIsStale`, `priority`, `status` (7 states including `CANCELLED`),
`deliveryStatus`, assignment (`assignedTo`, `assignedToName`), `notes` *(encrypted)*, `updatedAt`,
`acknowledgedAt`, `hopCount`.

v2 addition: `archived` INTEGER NOT NULL DEFAULT 0.

### `sos_cancellations` (indices: `sosId`, `createdAt`) — new in v2
Audit and transport record of a distributed cancellation. `id` PK (also the envelope id, so the same
event arriving over two paths is stored once), `sosId`, `cancelledBy`, `cancelledByName`,
`reason` *(encrypted)*, `createdAt`, `receivedAt`, `isMine`, `deliveryStatus`, `acknowledgedAt`,
`acknowledgedByName`. The alert row is never deleted by a cancellation; it moves to `CANCELLED`.

### `rescue_trust` (index: `publicKey`) — new in v2
Local, out-of-band trust enrolment for rescue authority (prototype model). `deviceId` PK,
`displayName`, `publicKey`, `role`, `issuedByDeviceId`, `issuedByName`, `issuedAt`, `revokedAt`
(null = active, set = revoked but kept for audit), `note`.

### `emergency_broadcasts` (index: `createdAt`)
`id` PK, sender, `category` (6 kinds), `content` *(encrypted)*, `priority`, `createdAt`, `expiresAt`,
`receivedAt`, `isMine`, `deliveryStatus`, `hopCount`.

### `rescue_assignments` (index: `sosId`)
`id` PK, `sosId`, `assignedBy`, `assignedByName`, `assignedTo`, `assignedToName`, `status`, `note`,
`createdAt`, `updatedAt`. One row per coordination event; the newest row is shown. `note` is not
encrypted here (the encrypted note lives on `sos_alerts.notes`).

### `safety_statuses` (index: `updatedAt`)
`deviceId` PK, `displayName`, `role`, `status` (`SAFE`/`NEED_HELP`/`INJURED`/`TRAPPED`/`MISSING`),
`note` *(encrypted)*, coordinates, `updatedAt`, `isMine`.

### `message_delivery_records` (index: `messageId`)
Per-hop evidence: auto id, `messageId`, `peerId`, `transport`, `hopCount`, `state`, `recordedAt`.

### `network_events` (index: `timestamp`)
Diagnostic log, capped at 400 rows: auto id, `timestamp`, `type` (includes `RESCUE_UNTRUSTED`),
`detail`, `transport`, `peerId`.

### `seen_envelopes` (index: `seenAt`)
Persistent duplicate-detection cache: `envelopeId` PK, `originId`, `seenAt`, `hopCount`. Bounded by
`MeshConstants.SEEN_CACHE_LIMIT`; oldest entries are pruned by count.

### `outbox` (index: `nextAttemptAt`)
Store-and-forward queue: `envelopeId` PK, `targetId`, `kind`, `refId`, `envelopeJson`, `createdAt`,
`expiresAt`, `ttl`, `attempts`, `lastAttemptAt`, `nextAttemptAt`, `state`, `lastError`. A retry writes
a **new** `envelopeId` with the same `refId` (the domain id), which is what keeps acknowledgement
handling and the UI bound to one chat/alert/broadcast.

## Relationships

- `users.userId` == `devices.deviceId` for this device (marked `isSelf` when used).
- `sos_alerts.id` == `outbox.refId` for that alert's envelope; `sos_cancellations.id` == the
  cancellation envelope id, and `sos_cancellations.sosId` → `sos_alerts.id`.
- `messages.conversationKey` is the peer device id, or `*` for the broadcast channel.
- `rescue_assignments.sosId` → `sos_alerts.id`.
- `rescue_trust.deviceId` → `known_peers.deviceId` conceptually (the pinned key must match); there is
  intentionally no FK, because trust outlives a peer directory cleanup and is checked by key equality.

## Migration policy

`ResqNetMigrations.ALL` contains one real migration. Every schema change must:

1. bump `@Database(version = ...)`,
2. add a `Migration(old, new)` and register it in `ResqNetMigrations.ALL`,
3. keep `exportSchema = true` and commit the generated JSON,
4. declare `@ColumnInfo(defaultValue = ...)` for a new non-null column, so Room's schema validation
   matches the `ALTER TABLE ... NOT NULL DEFAULT` statement.

so that pending SOS alerts and queued messages are never lost on upgrade. Destructive fallback is not
used.

### `MIGRATION_1_2` (implemented)

```kotlin
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `locationAccuracyMeters` REAL")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `locationTimestamp` INTEGER")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `locationIsStale` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `archived` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `archived` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sos_cancellations` (" +
                "`id` TEXT NOT NULL, `sosId` TEXT NOT NULL, `cancelledBy` TEXT NOT NULL, " +
                "`cancelledByName` TEXT NOT NULL, `reason` TEXT, `createdAt` INTEGER NOT NULL, " +
                "`receivedAt` INTEGER, `isMine` INTEGER NOT NULL, `deliveryStatus` TEXT NOT NULL, " +
                "`acknowledgedAt` INTEGER, `acknowledgedByName` TEXT, PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sos_cancellations_sosId` ON `sos_cancellations` (`sosId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sos_cancellations_createdAt` ON `sos_cancellations` (`createdAt`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `rescue_trust` (" +
                "`deviceId` TEXT NOT NULL, `displayName` TEXT NOT NULL, `publicKey` TEXT NOT NULL, " +
                "`role` TEXT NOT NULL, `issuedByDeviceId` TEXT NOT NULL, `issuedByName` TEXT NOT NULL, " +
                "`issuedAt` INTEGER NOT NULL, `revokedAt` INTEGER, `note` TEXT, PRIMARY KEY(`deviceId`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_rescue_trust_publicKey` ON `rescue_trust` (`publicKey`)")
    }
}
```

Every statement is additive, so v1 rows survive. The generated `2.json` was compared column by column
against these statements (`NOT NULL`/default/index names) so Room's open-time validation passes.

### Migration tests

`app/src/androidTest/java/com/resqnet/data/ResqNetMigrationTest.kt` uses `MigrationTestHelper` with the
committed schema assets (wired through `sourceSets["androidTest"].assets.srcDir("$projectDir/schemas")`)
and covers:

1. v1 database with a user, queued message and SOS alert → migrate to v2 → all rows and values intact,
   new columns defaulted to `0`, new tables present;
2. reopen at v2 through Room (no destructive fallback) and query the new DAOs.

Both have been executed on an Android 13 (API 33, x86_64) emulator:

| Test | Result |
| --- | --- |
| `migrate1To2_keepsMessagesAlertsDeliveryRecordsAndOutbox` | **pass** |
| `migratedFile_staysReadableThroughRoomWithoutDestructiveFallback` | **pass** |

`connectedDebugAndroidTest` ran 10 tests in total (4 database, 2 migration, 4 encryption) with 0
failures and 0 errors. Running them was worth it: it exposed two defects a compile-only check would
have missed — a `message_delivery_records` fixture that wrote a text id into an `INTEGER`
autoincrement primary key (`SQLiteDatatypeMismatchException`), and an assertion that expected a
location accuracy on a v1 message row, where the migrated column must be `NULL`. Both are fixed.

What this proves is that `MIGRATION_1_2` preserves real rows and that Room's open-time validation
accepts the migrated file. It does not prove an upgrade over production history on a physical device.

## Encrypting an existing installation

The database is opened through `SupportOpenHelperFactory` with the passphrase from
`DatabaseKeyStore` (`app/src/main/java/com/resqnet/security/DatabaseKeyStore.kt`).
`DatabaseProtection.ensure()` runs from `ResqNetApp.onCreate`, before Hilt builds the database, and
decides once per process how the file must be opened. When it finds a plaintext `resqnet.db` — an
install that predates this pass — it encrypts it in place, once:

1. checkpoint the plaintext write-ahead log (`PRAGMA wal_checkpoint(TRUNCATE)`) so recent writes,
   including an SOS queued seconds earlier, are in the main file;
2. write a `.migrating` marker next to the database;
3. `ATTACH DATABASE '<db>.enc-tmp' AS plaintext KEY ''` and `SELECT sqlcipher_export('main',
   'plaintext')`, then copy `user_version` across so Room reads the same schema version;
4. verify the new file with `PRAGMA integrity_check` and a `sqlite_master` count, opening it with the
   real key;
5. rename the plaintext file to `.plaintext-bak`, move the encrypted file into place, delete the
   backup and the marker.

The plaintext file is moved aside rather than overwritten, which is what makes the swap crash-safe: a
failure anywhere before step 5 leaves the original file in place and the app keeps running on
plaintext. Recovery on the next start is driven by the marker — if the encrypted file landed it is
kept and the leftovers deleted; if the plaintext file was moved aside but the encrypted one never
landed, the backup is renamed back.

**Degraded mode is deliberate.** If the SQLCipher native library cannot be loaded or the Keystore key
cannot be unwrapped, `ensure()` reports "unencrypted" and the app opens the database without a
factory. It never deletes data to satisfy a security invariant: losing pending SOS alerts is worse
than a temporarily unencrypted file. A failed encryption pass returns `false` and is retried on the
next start.

One consequence is worth stating plainly: if a database is *already* encrypted and its key is then
lost, the fallback opens an encrypted file as plaintext and the open fails. The rows are not deleted
— with `allowBackup=false` they are unrecoverable in practice, and the app cannot start until the data
is cleared. This is recorded as R8 in `SECURITY.md`.

`app/src/androidTest/java/com/resqnet/data/DatabaseEncryptionTest.kt` covers this path with four
tests, all passing on the emulator: `plaintextDatabaseIsEncryptedAndStaysReadableThroughRoom`,
`encryptedFileCannotBeReadWithAnotherKey`, `databaseKeyIsStableAndStoredOnlyAsCiphertext` and
`interruptedMigrationRestoresThePlaintextDatabase`.

## Access rules

All queries are parameterised. Nothing is uploaded: the database never leaves the device except via
explicitly constructed, encrypted mesh envelopes. Clearing the profile deletes the `users` row and
the DataStore preferences; message, SOS, cancellation and trust history remain until the app data is
cleared or the user applies a retention period (default: keep everything). Archived records and
pending records are never removed by retention.

Losing the database key (Keystore reset, a restore to another device, or a corrupted
`resqnet_database_key` preferences file) makes the file unreadable. There is no recovery path by
design: a wrapped key that could be recovered without the Keystore would defeat the encryption. Do not
"repair" such an installation by deleting the database — export or inspect it first if the data
matters.
