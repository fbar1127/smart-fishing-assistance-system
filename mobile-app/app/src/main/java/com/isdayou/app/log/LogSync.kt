package com.isdayou.app.log

import androidx.room.withTransaction

/**
 * The upload's view of the log database (Step 5b): which rows still have to be sent, and marking them sent.
 * Each "mark" runs in a transaction and only marks the row if it is still exactly what was sent, so an edit
 * (or a GPS fix) that happens during an upload is never lost; that row simply goes out again next time.
 */
class LogSyncStore(private val db: LogDatabase) {
    private val dao = db.logs()

    suspend fun identificationsToUpload(): List<IdentificationRecord> = dao.identificationsToUpload()
    suspend fun catchesToUpload(): List<CatchLog> = dao.catchesToUpload()
    suspend fun pendingDeletes(): List<PendingDelete> = dao.pendingDeletes()
    suspend fun removePendingDelete(id: String) = dao.removePendingDelete(id)

    /** True when this phone has the identification but the server does not have it yet. */
    suspend fun identificationNotOnServer(id: String): Boolean = dao.identificationNotOnServer(id)

    /**
     * Marks [sent] as uploaded at [at]. Returns false (still pending) if the row changed meanwhile. If it was deleted
     * on the phone while it was being sent, the server now has it, so a server delete is queued.
     */
    suspend fun markIdentificationUploaded(sent: IdentificationRecord, at: Long): Boolean = db.withTransaction {
        val current = dao.identification(sent.id)
        when {
            current == null -> { dao.insertPendingDelete(PendingDelete(sent.id, PendingDelete.IDENTIFICATIONS)); false }
            current == sent -> { dao.setIdentificationUploaded(sent.id, at); true }
            else -> false
        }
    }

    /**
     * Marks [sent] as uploaded at [at]. Returns false if the row changed meanwhile. If the catch was deleted on the
     * phone while it was being sent, the server now has it, so a server delete is queued.
     */
    suspend fun markCatchUploaded(sent: CatchLog, at: Long): Boolean = db.withTransaction {
        val current = dao.catchById(sent.id)
        when {
            current == null -> { dao.insertPendingDelete(PendingDelete(sent.id, PendingDelete.CATCH_LOGS)); false }
            current == sent -> { dao.setCatchUploaded(sent.id, at); true }
            else -> false
        }
    }

    /** Deletes a catch on the phone; if the server has it, remembers to delete it there too. */
    suspend fun deleteCatch(id: String) = db.withTransaction {
        val c = dao.catchById(id)
        if (c?.uploadedAt != null) dao.insertPendingDelete(PendingDelete(id, PendingDelete.CATCH_LOGS))
        dao.deleteCatch(id)
    }

    /** Deletes an identification on the phone; if the server has it, remembers to delete it there too. */
    suspend fun deleteIdentification(id: String) = db.withTransaction {
        val r = dao.identification(id)
        if (r?.uploadedAt != null) dao.insertPendingDelete(PendingDelete(id, PendingDelete.IDENTIFICATIONS))
        dao.deleteIdentification(id)
    }

    /**
     * Marks a whole synced batch (deletes + identifications + catches) in one Room transaction.
     * Rows edited or deleted while the request was in flight stay pending (or queue a delete) as usual.
     */
    suspend fun markBatchSynced(
        deletes: List<PendingDelete>,
        identifications: List<IdentificationRecord>,
        catches: List<CatchLog>,
        at: Long,
    ) = db.withTransaction {
        deletes.forEach { dao.removePendingDelete(it.id) }
        identifications.forEach { sent ->
            val current = dao.identification(sent.id)
            when {
                current == null -> dao.insertPendingDelete(PendingDelete(sent.id, PendingDelete.IDENTIFICATIONS))
                current == sent -> dao.setIdentificationUploaded(sent.id, at)
            }
        }
        catches.forEach { sent ->
            val current = dao.catchById(sent.id)
            when {
                current == null -> dao.insertPendingDelete(PendingDelete(sent.id, PendingDelete.CATCH_LOGS))
                current == sent -> dao.setCatchUploaded(sent.id, at)
            }
        }
    }

    /** After the server deleted everything of this install: every log is "never uploaded" again. */
    suspend fun resetAfterServerDelete() = db.withTransaction {
        dao.resetIdentificationsSync()
        dao.resetCatchesSync()
        dao.clearPendingDeletes()
    }
}
