package app.scanova.feature.tools.home

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CoPresent
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.ContactPage
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.scanova.core.data.model.AppTool
import app.scanova.core.designsystem.component.QuickActionTile
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SectionHeader
import app.scanova.core.designsystem.theme.Accent
import app.scanova.core.designsystem.theme.Motion
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.core.designsystem.theme.staggerDelay
import app.scanova.feature.tools.R

/** One tile of the Tools tab. */
private data class ToolTile(
    @StringRes val label: Int,
    val icon: ImageVector,
    val accent: Accent,
    val onClick: () -> Unit,
)

/** A titled group of tiles. */
private data class ToolGroup(@StringRes val title: Int, val tiles: List<ToolTile>)

/**
 * The Tools tab: every tool as a tile, grouped by what it works on and
 * coloured by kind (capture, import, documents, text). A tab screen, so no
 * back arrow; the bottom bar's height arrives as consumed padding from the
 * app shell.
 */
@Composable
internal fun ToolsRoute(
    onScan: () -> Unit,
    onTool: (AppTool) -> Unit,
    onShareAsImages: () -> Unit,
) {
    val groups = remember(onScan, onTool, onShareAsImages) {
        listOf(
            ToolGroup(
                R.string.feature_tools_group_scan,
                listOf(
                    ToolTile(R.string.feature_tools_scan_document, Icons.Rounded.DocumentScanner, Accent.EMERALD, onScan),
                    ToolTile(R.string.feature_tools_id_card, Icons.Rounded.Badge, Accent.EMERALD) { onTool(AppTool.ID_CARD) },
                    ToolTile(R.string.feature_tools_scan_book, Icons.AutoMirrored.Rounded.MenuBook, Accent.EMERALD) {
                        onTool(AppTool.SCAN_BOOK)
                    },
                    ToolTile(R.string.feature_tools_scan_whiteboard, Icons.Rounded.CoPresent, Accent.EMERALD) {
                        onTool(AppTool.SCAN_WHITEBOARD)
                    },
                ),
            ),
            ToolGroup(
                R.string.feature_tools_group_read,
                listOf(
                    ToolTile(R.string.feature_tools_import_images, Icons.Rounded.PhotoLibrary, Accent.TEAL) {
                        onTool(AppTool.IMPORT_IMAGES)
                    },
                    ToolTile(R.string.feature_tools_import_files, Icons.Rounded.UploadFile, Accent.TEAL) {
                        onTool(AppTool.IMPORT_FILES)
                    },
                    ToolTile(R.string.feature_tools_extract_text, Icons.AutoMirrored.Rounded.TextSnippet, Accent.AMBER) {
                        onTool(AppTool.EXTRACT_TEXT)
                    },
                    ToolTile(R.string.feature_tools_read_code, Icons.Rounded.QrCodeScanner, Accent.AMBER) {
                        onTool(AppTool.READ_CODE)
                    },
                ),
            ),
            ToolGroup(
                R.string.feature_tools_group_paperwork,
                listOf(
                    ToolTile(R.string.feature_tools_form, Icons.Rounded.EditNote, Accent.EMERALD) { onTool(AppTool.FILL_FORM) },
                    ToolTile(R.string.feature_tools_receipts, Icons.Rounded.TableChart, Accent.AMBER) { onTool(AppTool.RECEIPTS) },
                    ToolTile(R.string.feature_tools_card, Icons.Rounded.ContactPage, Accent.AMBER) { onTool(AppTool.SCAN_CARD) },
                    ToolTile(R.string.feature_tools_unlock, Icons.Rounded.LockOpen, Accent.SLATE) { onTool(AppTool.UNLOCK_PDF) },
                ),
            ),
            ToolGroup(
                R.string.feature_tools_group_pdf,
                listOf(
                    ToolTile(R.string.feature_tools_sign, Icons.Rounded.Draw, Accent.SLATE) { onTool(AppTool.SIGN_PDF) },
                    ToolTile(R.string.feature_tools_protect, Icons.Rounded.Lock, Accent.SLATE) { onTool(AppTool.PROTECT_PDF) },
                    ToolTile(R.string.feature_tools_merge, Icons.AutoMirrored.Rounded.CallMerge, Accent.SLATE) {
                        onTool(AppTool.MERGE_PDF)
                    },
                    ToolTile(R.string.feature_tools_split, Icons.Rounded.ContentCut, Accent.SLATE) {
                        onTool(AppTool.SPLIT_PDF)
                    },
                ),
            ),
            ToolGroup(
                R.string.feature_tools_group_share,
                listOf(
                    ToolTile(R.string.feature_tools_share_as_images, Icons.Rounded.Collections, Accent.SLATE, onShareAsImages),
                    ToolTile(R.string.feature_tools_print, Icons.Rounded.Print, Accent.SLATE) { onTool(AppTool.PRINT) },
                    ToolTile(R.string.feature_tools_duplicates, Icons.Rounded.FileCopy, Accent.SLATE) { onTool(AppTool.FIND_DUPLICATES) },
                ),
            ),
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_tools_title)) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // At most four tools a group: one row, or two rows of two on very narrow screens and with large text.
            val columns = if (maxWidth < 360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 2 else 4
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Spacing.lg,
                    end = Spacing.lg,
                    top = padding.calculateTopPadding() + Spacing.sm,
                    bottom = padding.calculateBottomPadding() + Spacing.xl,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "intro") {
                    Text(
                        text = stringResource(R.string.feature_tools_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.xs),
                    )
                }
                itemsIndexed(groups, key = { _, group -> group.title }) { index, group ->
                    ToolSection(
                        group = group,
                        columns = columns,
                        index = index,
                        modifier = Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolSection(
    group: ToolGroup,
    columns: Int,
    index: Int,
    modifier: Modifier = Modifier,
) {
    // Sections rise into place one after another when the tab opens.
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, Motion.enter(staggerDelay(index))) }
    val rise = with(LocalDensity.current) { Spacing.md.toPx() }
    Column(
        modifier = modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * rise
        },
    ) {
        SectionHeader(stringResource(group.title))
        ScanovaCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.md),
        ) {
            group.tiles.chunked(columns).forEachIndexed { rowIndex, row ->
                if (rowIndex > 0) Spacer(Modifier.padding(top = Spacing.sm))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    row.forEach { tile ->
                        QuickActionTile(
                            label = stringResource(tile.label),
                            icon = tile.icon,
                            accent = tile.accent,
                            onClick = tile.onClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Keep tiles the same width in a short last row.
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
