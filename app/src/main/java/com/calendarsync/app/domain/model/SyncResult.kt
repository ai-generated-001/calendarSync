package com.calendarsync.app.domain.model

data class SyncResult(
    val mappingId: Long,
    val mappingName: String = "",
    val createdLocal: Int = 0,
    val updatedLocal: Int = 0,
    val deletedLocal: Int = 0,
    val createdRemote: Int = 0,
    val updatedRemote: Int = 0,
    val deletedRemote: Int = 0,
    val linkedExisting: Int = 0,
    val conflictsResolved: Int = 0,
    val isDryRun: Boolean = false,
    val success: Boolean = true,
    val errorMessage: String? = null,
)
