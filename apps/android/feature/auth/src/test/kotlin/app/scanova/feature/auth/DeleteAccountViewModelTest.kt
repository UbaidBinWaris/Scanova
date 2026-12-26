package app.scanova.feature.auth

import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.auth.AccountDeletion
import app.scanova.core.data.auth.AuthRepository
import app.scanova.core.data.auth.DeletionProgress
import app.scanova.core.data.auth.DeletionResult
import app.scanova.core.data.model.AuthState
import app.scanova.core.data.model.DeviceSession
import app.scanova.core.data.model.User
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeleteAccountViewModelTest {

    /** Goes through the same steps as the real one, each when the test says so. */
    private class FakeDeletion : AccountDeletion {
        val asked = mutableListOf<Pair<String, Boolean>>()
        var serverAsked = 0
        lateinit var report: (DeletionProgress) -> Unit
        private var documentsHere = CompletableDeferred<DeletionResult.Failed?>()
        private var answer = CompletableDeferred<DeletionResult>()

        fun documentsHere(problem: DeletionResult.Failed? = null) = documentsHere.complete(problem)

        fun answer(result: DeletionResult) = answer.complete(result)

        override suspend fun delete(
            currentPassword: String,
            keepDocuments: Boolean,
            onProgress: (DeletionProgress) -> Unit,
        ): DeletionResult {
            asked += currentPassword to keepDocuments
            report = onProgress
            documentsHere = CompletableDeferred()
            answer = CompletableDeferred()
            // A last document that does not notice being cancelled: the narrow moment before asking.
            if (keepDocuments) withContext(NonCancellable) { documentsHere.await() }?.let { return it }
            return withContext(NonCancellable) {
                onProgress(DeletionProgress.Deleting)
                serverAsked++
                answer.await()
            }
        }

        override suspend fun finishInterrupted() = Unit
    }

    private class FakeAuth : AuthRepository {
        val auth = MutableStateFlow<AuthState?>(null)
        override val authState: Flow<AuthState> = auth.filterNotNull()

        override suspend fun signIn(email: String, password: String): AppResult<User> = unused()
        override suspend fun signUp(name: String, email: String, password: String): AppResult<User> = unused()
        override suspend fun changePassword(currentPassword: String, newPassword: String): AppResult<User> = unused()
        override suspend fun recover(email: String, recoveryCode: String, newPassword: String): AppResult<String> = unused()
        override suspend fun createRecoveryCode(currentPassword: String): AppResult<String> = unused()
        override suspend fun refreshUser(): AppResult<User> = unused()
        override suspend fun updateName(name: String): AppResult<User> = unused()
        override suspend fun sessions(): AppResult<List<DeviceSession>> = unused()
        override suspend fun revokeSession(id: String): AppResult<Unit> = unused()
        override suspend fun signOut() = unused()

        private fun unused(): Nothing = throw AssertionError("not for this screen")
    }

    private val deletion = FakeDeletion()
    private val auth = FakeAuth()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.filledIn(keepDocuments: Boolean = true): DeleteAccountViewModel {
        val viewModel = DeleteAccountViewModel(deletion, auth)
        viewModel.onPasswordChange(PASSWORD)
        viewModel.onUnderstoodChange(true)
        viewModel.onKeepDocumentsChange(keepDocuments)
        runCurrent()
        return viewModel
    }

    private fun TestScope.delete(viewModel: DeleteAccountViewModel) {
        viewModel.onDelete()
        runCurrent()
    }

    private val DeleteAccountViewModel.step: DeleteAccountStep get() = state.value.step

    @Test
    fun `keeps the documents unless told otherwise`() = runTest {
        assertTrue(DeleteAccountViewModel(deletion, auth).state.value.keepDocuments)
    }

    @Test
    fun `nothing starts without a password and the tick`() = runTest {
        val viewModel = DeleteAccountViewModel(deletion, auth)

        delete(viewModel)

        assertTrue(viewModel.state.value.passwordMissing)
        assertTrue(viewModel.state.value.understoodMissing)
        viewModel.onPasswordChange(PASSWORD)
        assertFalse(viewModel.state.value.passwordMissing)
        delete(viewModel)
        assertTrue(viewModel.state.value.understoodMissing)
        assertEquals(emptyList<Pair<String, Boolean>>(), deletion.asked)
    }

    @Test
    fun `a deleted account ends with what became of the documents`() = runTest {
        val viewModel = filledIn(keepDocuments = true)
        delete(viewModel)
        assertEquals(DeleteAccountStep.Working(DeletionProgress.Fetching(0)), viewModel.step)

        deletion.documentsHere()
        runCurrent()
        assertEquals(DeleteAccountStep.Working(DeletionProgress.Deleting), viewModel.step)

        deletion.answer(DeletionResult.Deleted)
        runCurrent()
        assertEquals(DeleteAccountStep.Deleted(documentsKept = true), viewModel.step)
        assertEquals("", viewModel.state.value.password)
        assertEquals(listOf(PASSWORD to true), deletion.asked)
    }

    @Test
    fun `without keeping the documents there is nothing to stop`() = runTest {
        val viewModel = filledIn(keepDocuments = false)
        delete(viewModel)

        assertEquals(DeleteAccountStep.Working(DeletionProgress.Deleting), viewModel.step)
        assertFalse((viewModel.step as DeleteAccountStep.Working).canStop)

        deletion.answer(DeletionResult.Deleted)
        runCurrent()
        assertEquals(DeleteAccountStep.Deleted(documentsKept = false), viewModel.step)
    }

    @Test
    fun `stopped just before the server is asked, it is not asked`() = runTest {
        val viewModel = filledIn()
        delete(viewModel)
        deletion.report(DeletionProgress.Checking(1))

        viewModel.onStop()
        assertEquals(DeleteAccountStep.Working(DeletionProgress.Checking(1), stopping = true), viewModel.step)
        deletion.documentsHere()
        runCurrent()

        assertEquals(0, deletion.serverAsked)
        assertEquals(DeleteAccountStep.Form(), viewModel.step)
        assertEquals(PASSWORD, viewModel.state.value.password)
    }

    @Test
    fun `a stop that comes too late changes nothing`() = runTest {
        val viewModel = filledIn()
        delete(viewModel)
        deletion.documentsHere()
        runCurrent()

        viewModel.onStop()
        runCurrent()
        assertEquals(DeleteAccountStep.Working(DeletionProgress.Deleting), viewModel.step)

        deletion.answer(DeletionResult.Deleted)
        runCurrent()
        assertEquals(DeleteAccountStep.Deleted(documentsKept = true), viewModel.step)
    }

    @Test
    fun `after stopping it can be started again`() = runTest {
        val viewModel = filledIn()
        delete(viewModel)
        viewModel.onStop()
        // Still winding down: a second tap must not start another one beside it.
        delete(viewModel)
        assertEquals(1, deletion.asked.size)
        deletion.documentsHere()
        runCurrent()

        delete(viewModel)

        assertEquals(2, deletion.asked.size)
        assertEquals(DeleteAccountStep.Working(DeletionProgress.Fetching(0)), viewModel.step)
    }

    @Test
    fun `a wrong password is said at the password`() = runTest {
        val viewModel = filledIn(keepDocuments = false)
        delete(viewModel)
        deletion.answer(DeletionResult.Failed(AppError.Api(ApiErrorCode.INVALID_CREDENTIALS, httpStatus = 401)))
        runCurrent()

        assertEquals(DeleteAccountStep.Form(), viewModel.step)
        assertTrue(viewModel.state.value.passwordWrong)
        assertEquals("", viewModel.state.value.password)
        viewModel.onPasswordChange("another one")
        assertFalse(viewModel.state.value.passwordWrong)
    }

    @Test
    fun `a document that cannot be brought here is named`() = runTest {
        val viewModel = filledIn()
        delete(viewModel)
        deletion.documentsHere(DeletionResult.Failed(AppError.LocalStorage, document = "Passport"))
        runCurrent()

        assertEquals(
            DeleteAccountStep.Form(DeletionProblem.DocumentMissing("Passport", AppError.LocalStorage)),
            viewModel.step,
        )
        assertEquals(0, deletion.serverAsked)
    }

    @Test
    fun `only a missing answer leaves open what happened`() = runTest {
        suspend fun problemAfter(error: AppError): DeletionProblem? {
            val viewModel = filledIn(keepDocuments = false)
            delete(viewModel)
            deletion.answer(DeletionResult.Failed(error))
            runCurrent()
            return (viewModel.step as DeleteAccountStep.Form).problem
        }

        assertEquals(DeletionProblem.NoAnswer, problemAfter(AppError.NoConnection))
        assertEquals(DeletionProblem.NoAnswer, problemAfter(AppError.Api(ApiErrorCode.INTERNAL_ERROR, httpStatus = 500)))
        val tooMany = AppError.Api(ApiErrorCode.RATE_LIMITED, httpStatus = 429)
        assertEquals(DeletionProblem.Refused(tooMany), problemAfter(tooMany))

        val viewModel = filledIn(keepDocuments = true)
        delete(viewModel)
        deletion.documentsHere(DeletionResult.Failed(AppError.NoConnection))
        runCurrent()
        assertEquals(DeleteAccountStep.Form(DeletionProblem.NotAsked(AppError.NoConnection)), viewModel.step)
    }

    @Test
    fun `a session that ends after a lost answer means that it had worked`() = runTest {
        auth.auth.value = AuthState.SignedIn(user())
        val viewModel = filledIn(keepDocuments = true)
        delete(viewModel)
        deletion.documentsHere()
        runCurrent()
        deletion.answer(DeletionResult.Failed(AppError.NoConnection))
        runCurrent()
        assertEquals(DeleteAccountStep.Form(DeletionProblem.NoAnswer), viewModel.step)

        auth.auth.value = AuthState.SignedOut
        runCurrent()

        assertEquals(DeleteAccountStep.Deleted(documentsKept = true), viewModel.step)
    }

    @Test
    fun `a session that ends for another reason does not`() = runTest {
        auth.auth.value = AuthState.SignedIn(user())
        val viewModel = filledIn()

        auth.auth.value = AuthState.SignedOut
        runCurrent()

        assertEquals(DeleteAccountStep.Form(), viewModel.step)
    }

    private companion object {
        const val PASSWORD = "correct horse battery"

        fun user() = User(
            id = "u1",
            email = "ayesha@example.com",
            name = "Ayesha",
            mustChangePassword = false,
            storageUsedBytes = 0,
            storageQuotaBytes = null,
        )
    }
}
