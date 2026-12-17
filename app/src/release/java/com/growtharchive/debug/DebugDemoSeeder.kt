package com.growtharchive.debug

import com.growtharchive.data.ArchiveDatabase

/** No-op release stub: release builds ship zero demo/fixture data. */
object DebugDemoSeeder {
    const val available: Boolean = false

    suspend fun resetAndSeed(db: ArchiveDatabase) = Unit
}
