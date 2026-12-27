package app.scanova.feature.documents.privacy

import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.privacy.PrivateAccess
import java.lang.reflect.Proxy
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PrivateGuardViewModelTest {

    private val privateIds = MutableSharedFlow<Set<String>>()
    private val access = PrivateAccess { Duration.ZERO }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `nothing is decided before the private documents are known`() {
        assertNull(PrivateGuardViewModel(libraryWith(privateIds), access).isPrivate.value)
    }

    @Test
    fun `a document that becomes private while it is open is known to be`() = runTest {
        val viewModel = PrivateGuardViewModel(libraryWith(privateIds), access)
        privateIds.emit(emptySet())
        assertEquals(false, viewModel.isPrivate.value?.invoke("a"))
        privateIds.emit(setOf("a"))
        assertEquals(true, viewModel.isPrivate.value?.invoke("a"))
        assertEquals(false, viewModel.isPrivate.value?.invoke("b"))
    }

    @Test
    fun `only the owner opens the folder`() {
        val viewModel = PrivateGuardViewModel(libraryWith(privateIds), access)
        assertFalse(viewModel.isOpen.value)
        viewModel.onOwnerConfirmed()
        assertTrue(viewModel.isOpen.value)
        access.close()
        assertFalse(viewModel.isOpen.value)
    }

    private fun libraryWith(ids: Flow<Set<String>>): DocumentRepository = Proxy.newProxyInstance(
        DocumentRepository::class.java.classLoader,
        arrayOf(DocumentRepository::class.java),
    ) { _, method, _ -> if (method.name == "observePrivateIds") ids else error("not asked for: ${method.name}") } as DocumentRepository
}
