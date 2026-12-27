package com.resqnet.di

import android.content.Context
import androidx.room.Room
import com.resqnet.data.database.DatabaseProtection
import com.resqnet.data.database.ResqNetDatabase
import com.resqnet.data.database.ResqNetMigrations
import com.resqnet.data.database.dao.BroadcastDao
import com.resqnet.data.database.dao.DeliveryRecordDao
import com.resqnet.data.database.dao.DeviceDao
import com.resqnet.data.database.dao.KnownPeerDao
import com.resqnet.data.database.dao.MapPackDao
import com.resqnet.data.database.dao.MessageDao
import com.resqnet.data.database.dao.NetworkEventDao
import com.resqnet.data.database.dao.OutboxDao
import com.resqnet.data.database.dao.RescueDao
import com.resqnet.data.database.dao.RescueTrustDao
import com.resqnet.data.database.dao.SafetyDao
import com.resqnet.data.database.dao.SeenEnvelopeDao
import com.resqnet.data.database.dao.SosDao
import com.resqnet.data.database.dao.SosCancellationDao
import com.resqnet.data.database.dao.UserDao
import com.resqnet.mesh.MeshEnvelopeCodec
import com.resqnet.security.KeystoreSecretBox
import com.resqnet.security.SecretBox
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Suppress("DEPRECATION")
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * The database is opened through SQLCipher whenever [DatabaseProtection] could prepare a
     * Keystore-backed key. If it could not (unsupported ABI, unavailable Keystore, a failed
     * plaintext migration) the same file is opened unencrypted so the app still works and no data is
     * discarded; SECURITY.md records that degraded mode.
     */
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): ResqNetDatabase {
        val protection = DatabaseProtection.ensure(context)
        val builder = Room.databaseBuilder(
            context,
            ResqNetDatabase::class.java,
            DatabaseProtection.DB_NAME
        ).addMigrations(*ResqNetMigrations.ALL)
        protection.passphrase?.let { builder.openHelperFactory(SupportOpenHelperFactory(it)) }
        return builder.build()
    }

    @Provides
    fun provideUserDao(database: ResqNetDatabase): UserDao = database.userDao()

    @Provides
    fun provideDeviceDao(database: ResqNetDatabase): DeviceDao = database.deviceDao()

    @Provides
    fun provideKnownPeerDao(database: ResqNetDatabase): KnownPeerDao = database.knownPeerDao()

    @Provides
    fun provideMessageDao(database: ResqNetDatabase): MessageDao = database.messageDao()

    @Provides
    fun provideDeliveryRecordDao(database: ResqNetDatabase): DeliveryRecordDao =
        database.deliveryRecordDao()

    @Provides
    fun provideSosDao(database: ResqNetDatabase): SosDao = database.sosDao()

    @Provides
    fun provideBroadcastDao(database: ResqNetDatabase): BroadcastDao = database.broadcastDao()

    @Provides
    fun provideRescueDao(database: ResqNetDatabase): RescueDao = database.rescueDao()

    @Provides
    fun provideSafetyDao(database: ResqNetDatabase): SafetyDao = database.safetyDao()

    @Provides
    fun provideNetworkEventDao(database: ResqNetDatabase): NetworkEventDao = database.networkEventDao()

    @Provides
    fun provideSeenEnvelopeDao(database: ResqNetDatabase): SeenEnvelopeDao = database.seenEnvelopeDao()

    @Provides
    fun provideOutboxDao(database: ResqNetDatabase): OutboxDao = database.outboxDao()

    @Provides
    fun provideSosCancellationDao(database: ResqNetDatabase): SosCancellationDao =
        database.sosCancellationDao()

    @Provides
    fun provideRescueTrustDao(database: ResqNetDatabase): RescueTrustDao =
        database.rescueTrustDao()

    @Provides
    fun provideMapPackDao(database: ResqNetDatabase): MapPackDao = database.mapPackDao()

    @Provides
    @Singleton
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @Singleton
    fun provideSecretBox(@ApplicationContext context: Context): SecretBox = KeystoreSecretBox(context)

    @Provides
    @Singleton
    fun provideMeshEnvelopeCodec(): MeshEnvelopeCodec = MeshEnvelopeCodec()
}
