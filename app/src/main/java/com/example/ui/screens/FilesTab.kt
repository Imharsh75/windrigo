package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.FileTransferItem
import com.example.data.FileTransferManager
import com.example.data.PcEntryType
import com.example.data.PcFileEntry
import com.example.data.TransferDirection
import com.example.data.TransferStatus
import com.example.ui.components.CardHeaderLabel
import com.example.ui.components.GunmetalCard
import com.example.ui.components.MetallicButton
import com.example.ui.components.MetallicButtonStyle
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ChampagneGoldTint
import com.example.ui.theme.DangerText
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.StatusLiveGreen
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.viewmodel.WindrigoUiState

private const val MAX_VISIBLE_ROWS = 80

@Composable
fun FilesTab(
    state: WindrigoUiState,
    onPickFilesClick: () -> Unit,
    onPickMediaClick: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRefreshPcFiles: () -> Unit,
    onOpenPcDirectory: (PcFileEntry) -> Unit,
    onNavigateUpPcDirectory: () -> Unit,
    onNavigateToPcRoots: () -> Unit,
    onDownloadPcFile: (PcFileEntry) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onClearFinishedTransfers: () -> Unit
) {
    val filteredEntries = remember(state.pcFiles, state.fileSearchQuery) {
        val q = state.fileSearchQuery.trim()
        if (q.isEmpty()) state.pcFiles
        else state.pcFiles.filter { it.name.contains(q, ignoreCase = true) }
    }
    val visibleEntries = remember(filteredEntries) {
        if (filteredEntries.size > MAX_VISIBLE_ROWS) filteredEntries.take(MAX_VISIBLE_ROWS)
        else filteredEntries
    }
    val activeUploadTargetLabel = if (state.currentPcPath.isBlank()) "Downloads" else state.currentPcPathLabel

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Contextual Send Files Phone -> PC Card
        GunmetalCard {
            CardHeaderLabel(
                title = stringResource(R.string.files_send_title, activeUploadTargetLabel)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.files_send_subtitle),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetallicButton(
                    text = stringResource(R.string.files_btn_pick_docs),
                    icon = Icons.Rounded.UploadFile,
                    onClick = onPickFilesClick,
                    style = MetallicButtonStyle.GOLD,
                    testTag = "pick_files_button",
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                )
                MetallicButton(
                    text = stringResource(R.string.files_btn_pick_media),
                    icon = Icons.Rounded.PhotoLibrary,
                    onClick = onPickMediaClick,
                    testTag = "pick_media_button",
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                )
            }
        }

        // 2. Active & Recent Transfers Queue
        if (state.transfers.isNotEmpty()) {
            GunmetalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CardHeaderLabel(title = stringResource(R.string.files_transfers_title))
                    if (state.transfers.any { it.status != TransferStatus.IN_PROGRESS }) {
                        MetallicButton(
                            text = stringResource(R.string.files_clear_done),
                            onClick = onClearFinishedTransfers,
                            compact = true,
                            testTag = "clear_transfers_button"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.transfers.forEach { item ->
                        TransferProgressRow(
                            item = item,
                            onCancel = { onCancelTransfer(item.id) }
                        )
                    }
                }
            }
        }

        // 3. Instant Cached PC Drives & Folders Browser Card
        GunmetalCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CardHeaderLabel(
                    title = if (state.currentPcPath.isBlank()) {
                        stringResource(R.string.files_pc_downloads_title)
                    } else {
                        "${state.currentPcPathLabel} (${filteredEntries.size})"
                    }
                )
                MetallicButton(
                    text = stringResource(R.string.files_refresh),
                    icon = Icons.Rounded.Refresh,
                    onClick = onRefreshPcFiles,
                    compact = true,
                    enabled = !state.isLoadingFiles,
                    testTag = "refresh_pc_files_button"
                )
            }

            // Breadcrumb & Up Navigation Bar when inside a folder/drive
            AnimatedVisibility(visible = state.currentPcPath.isNotBlank()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianDeep)
                            .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onNavigateUpPcDirectory,
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("pc_files_up_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_folder_up),
                                tint = ChampagneGold,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onNavigateToPcRoots,
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("pc_files_home_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Computer,
                                contentDescription = stringResource(R.string.cd_folder_home),
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = state.currentPcPath,
                            color = TextMuted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 6.dp)
                        )
                    }
                }
            }

            // Subtle non-blocking background refresh bar when showing cached entries
            AnimatedVisibility(visible = state.isRefreshingFiles && visibleEntries.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        color = ChampagneGold,
                        trackColor = ObsidianDeep,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = state.fileSearchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.files_search_hint),
                        color = TextMuted.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ObsidianDeep,
                    unfocusedContainerColor = ObsidianDeep,
                    focusedBorderColor = ChampagneGold.copy(alpha = 0.7f),
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = ChampagneGold
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pc_files_search_input")
            )

            Spacer(modifier = Modifier.height(10.dp))

            when {
                state.isLoadingFiles && visibleEntries.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = ChampagneGold,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = stringResource(R.string.files_loading),
                            color = TextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                state.filesError != null && visibleEntries.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianDeep)
                            .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = state.filesError,
                            color = DangerText,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                visibleEntries.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianDeep)
                            .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
                            .padding(18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.files_empty_pc),
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        visibleEntries.forEach { entry ->
                            if (entry.isDirectory) {
                                PcDirectoryRow(
                                    entry = entry,
                                    onOpen = { onOpenPcDirectory(entry) }
                                )
                            } else {
                                PcFileRow(
                                    file = entry,
                                    onDownload = { onDownloadPcFile(entry) }
                                )
                            }
                        }

                        if (filteredEntries.size > MAX_VISIBLE_ROWS) {
                            Text(
                                text = "Showing first $MAX_VISIBLE_ROWS of ${filteredEntries.size} items — use the filter box above to narrow quickly.",
                                color = TextMuted,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PcDirectoryRow(
    entry: PcFileEntry,
    onOpen: () -> Unit
) {
    val isHighlighted = entry.entryType == PcEntryType.STANDARD_FOLDER || entry.entryType == PcEntryType.DRIVE
    val icon = when (entry.entryType) {
        PcEntryType.DRIVE -> Icons.Rounded.Storage
        PcEntryType.STANDARD_FOLDER -> Icons.Rounded.FolderSpecial
        else -> Icons.Rounded.Folder
    }
    val subtitle = when (entry.entryType) {
        PcEntryType.DRIVE -> if (entry.sizeBytes > 0L) {
            "${FileTransferManager.formatBytes(entry.freeBytes)} free of ${FileTransferManager.formatBytes(entry.sizeBytes)}"
        } else {
            entry.path
        }
        PcEntryType.STANDARD_FOLDER -> "Quick Folder • Tap to browse"
        else -> "Folder • Tap to open"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianDeep)
            .border(
                BorderStroke(1.dp, if (isHighlighted) ChampagneGoldBorder.copy(alpha = 0.55f) else SubtleBorder),
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag("pc_dir_${entry.name}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isHighlighted) ChampagneGoldTint else SubtleBorder.copy(alpha = 0.3f))
                    .border(
                        1.dp,
                        if (isHighlighted) ChampagneGoldBorder.copy(alpha = 0.5f) else SubtleBorder,
                        RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ChampagneGold,
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = ChampagneGold,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun TransferProgressRow(
    item: FileTransferItem,
    onCancel: () -> Unit
) {
    val directionLabel = if (item.direction == TransferDirection.PHONE_TO_PC) "Phone → PC" else "PC → Phone"
    val speedLabel = if (item.status == TransferStatus.IN_PROGRESS && item.speedBytesPerSec > 0L) {
        " • ${FileTransferManager.formatBytes(item.speedBytesPerSec)}/s"
    } else {
        ""
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianDeep)
            .border(BorderStroke(1.dp, SubtleBorder), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("transfer_item_${item.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.fileName,
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$directionLabel • ${FileTransferManager.formatBytes(item.bytesTransferred)} / ${FileTransferManager.formatBytes(item.totalBytes)}$speedLabel",
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            when (item.status) {
                TransferStatus.IN_PROGRESS -> {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cancel,
                            contentDescription = stringResource(R.string.cd_cancel_transfer),
                            tint = DangerText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                TransferStatus.COMPLETED -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = StatusLiveGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
                TransferStatus.FAILED, TransferStatus.CANCELLED -> {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = DangerText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (item.status == TransferStatus.IN_PROGRESS) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { item.progress },
                color = ChampagneGold,
                trackColor = SubtleBorder,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
        } else if (item.message.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = item.message,
                color = if (item.status == TransferStatus.COMPLETED) StatusLiveGreen else DangerText,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun PcFileRow(
    file: PcFileEntry,
    onDownload: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianDeep)
            .border(BorderStroke(1.dp, SubtleBorder), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ChampagneGoldTint)
                    .border(1.dp, ChampagneGoldBorder.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = fileIconForExtension(file.extension),
                    contentDescription = null,
                    tint = ChampagneGold,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = FileTransferManager.formatBytes(file.sizeBytes),
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        MetallicButton(
            text = stringResource(R.string.files_download_btn),
            icon = Icons.Rounded.Download,
            onClick = onDownload,
            style = MetallicButtonStyle.GOLD,
            compact = true,
            testTag = "download_pc_file_${file.name}"
        )
    }
}

private fun fileIconForExtension(ext: String): ImageVector = when (ext) {
    "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic" -> Icons.Rounded.Image
    "mp4", "mkv", "mov", "avi", "webm" -> Icons.Rounded.VideoFile
    "mp3", "wav", "flac", "aac", "ogg", "m4a" -> Icons.Rounded.AudioFile
    "zip", "rar", "7z", "tar", "gz" -> Icons.Rounded.FolderZip
    "pdf", "doc", "docx", "txt", "md", "csv", "xlsx", "pptx" -> Icons.Rounded.Description
    else -> Icons.Rounded.InsertDriveFile
}
