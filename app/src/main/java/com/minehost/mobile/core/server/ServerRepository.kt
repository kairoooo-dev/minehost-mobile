package com.minehost.mobile.core.server

import com.minehost.mobile.core.db.ServerDao
import com.minehost.mobile.core.db.ServerEntity
import com.minehost.mobile.core.model.ServerStatus
import kotlinx.coroutines.flow.Flow

class ServerRepository(
    private val dao: ServerDao,
    private val files: ServerFiles,
) {
    val servers: Flow<List<ServerEntity>> = dao.observeAll()

    fun observe(id: Long): Flow<ServerEntity?> = dao.observe(id)

    suspend fun get(id: Long): ServerEntity? = dao.get(id)

    suspend fun all(): List<ServerEntity> = dao.getAll()

    suspend fun save(server: ServerEntity): ServerEntity {
        val id = dao.upsert(server)
        val saved = if (server.id == 0L) server.copy(id = id) else server
        if (saved.eulaAccepted) files.writeEula(saved)
        files.writeServerProperties(saved)
        return saved
    }

    suspend fun updateStatus(id: Long, status: ServerStatus, detail: String = "") {
        dao.updateStatus(id, status, detail)
    }

    suspend fun markStarted(id: Long) {
        dao.markStarted(id, System.currentTimeMillis())
    }

    suspend fun markStopped(id: Long) {
        dao.markStopped(id, System.currentTimeMillis())
    }

    suspend fun markInstalled(id: Long) {
        dao.markInstalled(id, System.currentTimeMillis(), 0)
    }

    suspend fun delete(id: Long) {
        files.deleteDirectory(id)
        dao.delete(id)
    }
}
