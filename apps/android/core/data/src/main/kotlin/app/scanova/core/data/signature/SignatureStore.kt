package app.scanova.core.data.signature

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.security.store.EncryptedKeyValueStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The signature kept for next time, encrypted on this phone only: it is never
 * sent to the server, and signing out forgets it.
 */
interface SignatureStore {
    val signature: Flow<Signature?>

    suspend fun save(signature: Signature)

    suspend fun forget()
}

internal class EncryptedSignatureStore(
    private val values: EncryptedKeyValueStore,
    private val dispatchers: AppDispatchers,
) : SignatureStore {
    override val signature: Flow<Signature?> = values.observe(KEY).map(Signature::decodeOrNull).flowOn(dispatchers.io)

    override suspend fun save(signature: Signature) = withContext(dispatchers.io) { values.put(KEY, signature.encode()) }

    override suspend fun forget() = withContext(dispatchers.io) { values.remove(KEY) }

    private companion object {
        const val KEY = "signature.saved"
    }
}
