package app.scanova.feature.documents.beside

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import app.scanova.core.designsystem.component.EmptyState
import app.scanova.core.designsystem.theme.Motion
import app.scanova.core.designsystem.theme.fitsTwoPanes
import app.scanova.core.designsystem.theme.windowSize
import app.scanova.feature.documents.R
import app.scanova.feature.documents.navigation.ViewerDestination

/** What a list needs to know about the document beside it. */
internal class BesideList(
    /** The document that is open next to the list, to be marked in it; null when none is. */
    val openDocumentId: String?,
    /** Opens a document: next to the list where there is room, otherwise on a screen of its own. */
    val onOpen: (documentId: String, find: String) -> Unit,
    /** Closes the document next to the list. */
    val onClose: () -> Unit,
)

/** What a document needs to know when it is shown beside a list. */
internal class BesideDocument(
    val onClose: () -> Unit,
    val onPageShown: (page: Int) -> Unit,
    /** Another screen is about to open on top, to do something with the document. */
    val onWorkingOnIt: () -> Unit,
    /** Reading without anything around the page: the list makes room as well. */
    val onFullScreenChange: (Boolean) -> Unit,
)

/**
 * A list of documents and, in a wide window, the one opened from it next to it.
 *
 * When the window becomes too narrow for both (a tablet is turned, a foldable
 * closed), the open document moves to a screen of its own at the page that was
 * being read; the other way round is up to the navigation.
 *
 * @param onOpenAlone opens a document on a screen of its own.
 * @param alwaysTwoPanes keeps the document's side free, with a hint, while nothing is open.
 *   Otherwise the list has the whole width until then.
 */
@Composable
internal fun ListAndDocument(
    beside: OpenBeside,
    onOpenAlone: (ViewerDestination) -> Unit,
    onFullScreenChange: (Boolean) -> Unit,
    alwaysTwoPanes: Boolean,
    document: @Composable (ViewerDestination, BesideDocument) -> Unit,
    list: @Composable (BesideList) -> Unit,
) {
    val opened by beside.opened.collectAsStateWithLifecycle()
    val twoPanes = windowSize().fitsTwoPanes
    var fullScreen by remember { mutableStateOf(false) }

    LaunchedEffect(twoPanes, opened) {
        val moving = opened
        if (!twoPanes && moving != null) {
            if (beside.inSight) onOpenAlone(beside.destination(moving))
            beside.close()
        }
    }
    val activity = LocalActivity.current
    DisposableEffect(beside, twoPanes) {
        if (twoPanes) beside.onShown()
        // Android takes the screen down to turn it as well; the reader has not gone anywhere then.
        onDispose { if (activity?.isChangingConfigurations != true) beside.onHidden() }
    }
    val documentAlone = twoPanes && fullScreen
    val currentOnFullScreenChange by rememberUpdatedState(onFullScreenChange)
    DisposableEffect(documentAlone) {
        currentOnFullScreenChange(documentAlone)
        onDispose { currentOnFullScreenChange(false) }
    }

    TwoPanes(
        secondAlone = documentAlone,
        first = {
            list(
                BesideList(
                    openDocumentId = opened?.first().takeIf { twoPanes },
                    onOpen = { documentId, find ->
                        val destination = ViewerDestination(documentId, find)
                        if (twoPanes) beside.open(destination) else onOpenAlone(destination)
                    },
                    onClose = beside::close,
                ),
            )
        },
        second = if (twoPanes && (alwaysTwoPanes || opened != null)) {
            {
                DocumentPane(opened) { shown ->
                    document(
                        beside.destination(shown),
                        BesideDocument(
                            onClose = beside::close,
                            onPageShown = beside::onPageShown,
                            onWorkingOnIt = beside::onWorkingOnIt,
                            onFullScreenChange = { fullScreen = it },
                        ),
                    )
                }
            }
        } else {
            null
        },
    )
}

/**
 * The open document, or a hint while there is none. Each document gets its own
 * state holder, which lives through a turn of the screen and ends with the document.
 */
@Composable
private fun DocumentPane(opened: List<String>?, document: @Composable (List<String>) -> Unit) {
    AnimatedContent(
        targetState = opened,
        transitionSpec = { fadeIn(Motion.enter()) togetherWith fadeOut(Motion.exit()) },
        label = "besideDocument",
    ) { shown ->
        if (shown == null) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                EmptyState(
                    icon = Icons.Rounded.Description,
                    title = stringResource(R.string.feature_documents_beside_empty_title),
                    body = stringResource(R.string.feature_documents_beside_empty_body),
                )
            }
        } else {
            CompositionLocalProvider(LocalViewModelStoreOwner provides rememberViewModelStoreOwner()) {
                document(shown)
            }
        }
    }
}

/**
 * [first] at the start with the width of a phone, [second] beside it. Without a
 * [second], or with [secondAlone], one of them has the whole width; the first is
 * then only out of sight, so it is where it was when it comes back.
 */
@Composable
private fun TwoPanes(secondAlone: Boolean, first: @Composable () -> Unit, second: (@Composable () -> Unit)?) {
    // The side that touches the other pane has no edge of the screen to keep clear of.
    val none = WindowInsets(0)
    val firstInner = if (second == null) none else WindowInsets.safeDrawing.only(WindowInsetsSides.End)
    val secondInner = if (secondAlone) none else WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
    Layout(
        content = {
            Box(Modifier.consumeWindowInsets(firstInner)) { first() }
            if (second != null) {
                Box(Modifier.consumeWindowInsets(secondInner)) { second() }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val firstWidth = if (second == null) width else listPaneWidth(width.toDp()).roundToPx()
        val secondStart = if (secondAlone) 0 else firstWidth
        val list = measurables[0].measure(Constraints.fixed(firstWidth, height))
        val document = measurables.getOrNull(1)?.measure(Constraints.fixed(width - secondStart, height))
        val divider = measurables.getOrNull(2)?.measure(Constraints.fixedHeight(height))
        layout(width, height) {
            if (document == null || !secondAlone) list.placeRelative(0, 0)
            document?.placeRelative(secondStart, 0)
            if (!secondAlone) divider?.placeRelative(secondStart, 0)
        }
    }
}

/** About a third of the window, never narrower than a small phone or wider than a list needs. */
internal fun listPaneWidth(available: Dp): Dp = (available * LIST_SHARE).coerceIn(ListPaneMinWidth, ListPaneMaxWidth)

private const val LIST_SHARE = 0.36f
private val ListPaneMinWidth = 320.dp
private val ListPaneMaxWidth = 420.dp
