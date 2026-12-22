package ru.bookio.bookio.data.local

import java.util.UUID
import kotlin.time.Instant

internal data class CatalogMark(val scope: UUID, val checkedAt: Instant)

internal class StoredToken(
    val accessToken: String,
    val expiresAt: Instant,
    val catalog: CatalogMark? = null,
)

internal interface TokenStore {
    suspend fun read(): StoredToken?
    suspend fun write(token: StoredToken)
    suspend fun clear()
}
