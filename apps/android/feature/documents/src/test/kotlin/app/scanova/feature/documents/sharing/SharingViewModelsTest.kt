package app.scanova.feature.documents.sharing

import app.scanova.core.common.result.AppError
import app.scanova.core.data.sharing.FolderAccess
import app.scanova.core.data.sharing.SharingState
import app.scanova.feature.documents.navigation.JoinDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
class SharingViewModelsTest {

    private val sharing = FakeSharing()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `signing out takes what was shared off the screen`() = runTest {
        val viewModel = SharedViewModel(sharing)
        runCurrent()
        assertEquals(1, viewModel.state.value.content.valueOrNull?.folders?.size)

        sharing.state.value = SharingState.SIGNED_OUT
        runCurrent()
        assertEquals(SharingState.SIGNED_OUT, viewModel.state.value.access)
        assertNull(viewModel.state.value.content.valueOrNull)
    }

    @Test
    fun `a refresh that fails keeps the list and says so`() = runTest {
        val viewModel = SharedViewModel(sharing)
        runCurrent()
        sharing.failure = AppError.NoConnection
        viewModel.onRefresh()
        runCurrent()

        val state = viewModel.state.value
        assertEquals(1, state.content.valueOrNull?.links?.size)
        assertEquals(SharedMessage.Failed(AppError.NoConnection), state.message)
        assertFalse(state.isRefreshing)
    }

    @Test
    fun `an ended link leaves the list, a link that could not be ended stays`() = runTest {
        val viewModel = SharedViewModel(sharing)
        runCurrent()
        sharing.failure = AppError.NoConnection
        viewModel.onEndLink("l1")
        runCurrent()
        assertEquals(1, viewModel.state.value.content.valueOrNull?.links?.size)

        sharing.failure = null
        viewModel.onEndLink("l1")
        runCurrent()
        assertEquals(0, viewModel.state.value.content.valueOrNull?.links?.size)
        assertEquals(SharedMessage.LinkEnded, viewModel.state.value.message)
    }

    @Test
    fun `a second tap on create makes one folder only`() = runTest {
        val viewModel = SharedViewModel(sharing)
        runCurrent()
        viewModel.onCreateFolder("Family")
        viewModel.onCreateFolder("Family")
        runCurrent()
        assertEquals(1, sharing.asked.count { it == "create Family" })
        assertEquals("new", viewModel.state.value.created?.id)
    }

    @Test
    fun `someone who is no longer let in sees that, and nothing of the folder`() = runTest {
        val viewModel = folderViewModel()
        runCurrent()
        assertFalse(viewModel.state.value.isGone)

        sharing.failure = NOT_FOUND
        viewModel.onShown()
        runCurrent()
        assertTrue(viewModel.state.value.isGone)
        assertNull(viewModel.state.value.content.valueOrNull)
    }

    @Test
    fun `its owner deletes a folder, everyone else leaves it`() = runTest {
        val owner = folderViewModel()
        runCurrent()
        owner.onEnd()
        runCurrent()
        assertTrue("delete f1" in sharing.asked)
        assertTrue(owner.state.value.closed)

        sharing.contents = sharing.contents.copy(folder = folder(access = FolderAccess.VIEWER))
        val member = folderViewModel()
        runCurrent()
        member.onEnd()
        runCurrent()
        assertTrue("leave f1" in sharing.asked)
    }

    @Test
    fun `what a dialog asked for fails inside the dialog`() = runTest {
        val viewModel = folderViewModel()
        runCurrent()
        viewModel.onShowDialog(SharedFolderDialog.Rename)
        sharing.failure = AppError.NoConnection
        viewModel.onRename("Family")
        runCurrent()

        val state = viewModel.state.value
        assertEquals(SharedFolderDialog.Rename, state.dialog)
        assertEquals(AppError.NoConnection, state.dialogError)
        assertNull(state.message)
        assertFalse(state.isWorking)
    }

    @Test
    fun `a saved copy can be opened from the message`() = runTest {
        val viewModel = folderViewModel()
        runCurrent()
        viewModel.onSaveCopy(folderDocument())
        assertEquals("d1", viewModel.state.value.copying)
        runCurrent()
        assertEquals(FolderMessage.CopySaved("copy"), viewModel.state.value.message)
        assertNull(viewModel.state.value.copying)
    }

    @Test
    fun `an invitation is looked at first and used up only by joining`() = runTest {
        val viewModel = joinViewModel()
        runCurrent()
        assertEquals(JoinStep.Invited(sharing.preview), viewModel.state.value.step)
        assertEquals(listOf("look 1"), sharing.asked)

        viewModel.onJoin()
        viewModel.onJoin()
        runCurrent()
        assertEquals(listOf("look 1", "accept 1"), sharing.asked)
        assertEquals("f1", viewModel.state.value.joined?.id)
    }

    @Test
    fun `an invitation opened signed out waits for the account`() = runTest {
        sharing.state.value = SharingState.SIGNED_OUT
        val viewModel = joinViewModel()
        runCurrent()
        assertEquals(JoinStep.SignedOut, viewModel.state.value.step)
        assertTrue(sharing.asked.isEmpty())

        sharing.state.value = SharingState.READY
        runCurrent()
        assertEquals(JoinStep.Invited(sharing.preview), viewModel.state.value.step)
    }

    @Test
    fun `a used invitation and an incomplete one say different things`() = runTest {
        sharing.failure = NOT_FOUND
        val used = joinViewModel()
        val incomplete = joinViewModel(JoinDestination())
        runCurrent()
        assertEquals(JoinStep.Dead, used.state.value.step)
        assertEquals(JoinStep.Incomplete, incomplete.state.value.step)
    }

    @Test
    fun `an invitation used by someone else while it was read is dead, a lost connection is not`() = runTest {
        val viewModel = joinViewModel()
        runCurrent()
        sharing.failure = AppError.NoConnection
        viewModel.onJoin()
        runCurrent()
        assertEquals(AppError.NoConnection, viewModel.state.value.joinError)
        assertEquals(JoinStep.Invited(sharing.preview), viewModel.state.value.step)

        sharing.failure = NOT_FOUND
        viewModel.onJoin()
        runCurrent()
        assertEquals(JoinStep.Dead, viewModel.state.value.step)
    }

    @Test
    fun `a server that has learned to share meanwhile is asked before giving up`() = runTest {
        sharing.state.value = SharingState.UNSUPPORTED
        val pairing = FakePairing(sharing = true) { sharing.state.value = SharingState.READY }
        val viewModel = joinViewModel(pairing = pairing)
        runCurrent()
        assertEquals(1, pairing.asked)
        assertEquals(JoinStep.Invited(sharing.preview), viewModel.state.value.step)
    }

    @Test
    fun `a server without sharing says so`() = runTest {
        sharing.state.value = SharingState.UNSUPPORTED
        val viewModel = joinViewModel()
        runCurrent()
        assertEquals(JoinStep.Unsupported, viewModel.state.value.step)
    }

    @Test
    fun `sharing waits for the backup, then shows the folders and the links there are`() = runTest {
        val library = MutableStateFlow(listOf(document("d1", changed = true), document("d2")))
        val backup = FakeBackup()
        val viewModel = SharePeopleViewModel(listOf("d1"), sharing, libraryOf(library), backup)
        runCurrent()
        assertEquals(1, backup.asked)
        assertEquals(ShareReadiness.Waiting(done = 0, total = 1), viewModel.state.value.readiness)
        assertTrue(sharing.asked.isEmpty())

        library.value = listOf(document("d1"), document("d2"))
        runCurrent()
        val state = viewModel.state.value
        assertEquals(ShareReadiness.Ready, state.readiness)
        assertEquals(listOf("Document d1"), state.titles)
        assertEquals(1, state.folders.valueOrNull?.size)
        assertEquals(listOf("l1"), state.existing.map { it.id })
    }

    @Test
    fun `only folders one may add to are offered`() = runTest {
        sharing.folders = listOf(folder(id = "f1"), folder(id = "f2", access = FolderAccess.VIEWER))
        val viewModel = SharePeopleViewModel(listOf("d1", "d2"), sharing, libraryOf(flowOf(listOf(document("d1"), document("d2")))), FakeBackup())
        runCurrent()
        assertEquals(listOf("f1"), viewModel.state.value.folders.valueOrNull?.map { it.id })
        // Two documents: a link that shows one of them is not the link being made here.
        assertTrue(viewModel.state.value.existing.isEmpty())
    }

    private fun folderViewModel() = SharedFolderViewModel("f1", sharing, SharedPreviews(sharing, TestDispatchers))

    private fun joinViewModel(
        destination: JoinDestination = JoinDestination("1", "secret"),
        pairing: FakePairing = FakePairing(sharing = false),
    ) = JoinViewModel(destination, sharing, pairing)
}
