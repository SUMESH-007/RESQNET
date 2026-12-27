package com.resqnet.data.repository

import com.resqnet.core.IdFactory
import com.resqnet.data.database.dao.RescueDao
import com.resqnet.data.database.entity.RescueAssignmentEntity
import com.resqnet.data.model.SosStatus
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RescueRepository @Inject constructor(
    private val rescueDao: RescueDao
) {
    fun observeForSos(sosId: String): Flow<List<RescueAssignmentEntity>> = rescueDao.observeForSos(sosId)

    fun observeAll(): Flow<List<RescueAssignmentEntity>> = rescueDao.observeAll()

    suspend fun record(
        sosId: String,
        assignedBy: String,
        assignedByName: String,
        assignedTo: String,
        assignedToName: String,
        status: SosStatus,
        note: String?
    ): RescueAssignmentEntity {
        val now = System.currentTimeMillis()
        val assignment = RescueAssignmentEntity(
            id = IdFactory.assignment(),
            sosId = sosId,
            assignedBy = assignedBy,
            assignedByName = assignedByName,
            assignedTo = assignedTo,
            assignedToName = assignedToName,
            status = status,
            note = note,
            createdAt = now,
            updatedAt = now
        )
        rescueDao.insert(assignment)
        return assignment
    }
}
