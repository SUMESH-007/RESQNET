package com.resqnet.data.repository

import com.resqnet.data.database.dao.NetworkEventDao
import com.resqnet.data.database.entity.NetworkEventEntity
import com.resqnet.data.model.TransportType
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkEventRepository @Inject constructor(
    private val eventDao: NetworkEventDao
) {
    fun observeRecent(limit: Int = 60): Flow<List<NetworkEventEntity>> = eventDao.observeRecent(limit)

    suspend fun recent(limit: Int = 60): List<NetworkEventEntity> = eventDao.recent(limit)

    suspend fun log(
        type: String,
        detail: String,
        transport: TransportType? = null,
        peerId: String? = null
    ) {
        eventDao.insert(
            NetworkEventEntity(
                timestamp = System.currentTimeMillis(),
                type = type,
                detail = detail,
                transport = transport?.name,
                peerId = peerId
            )
        )
        eventDao.prune(EVENT_LIMIT)
    }

    private companion object {
        const val EVENT_LIMIT = 400
    }
}
