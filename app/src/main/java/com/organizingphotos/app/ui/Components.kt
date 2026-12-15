package com.organizingphotos.app.ui

import android.app.Activity
import android.content.IntentSender
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.organizingphotos.app.data.Photo
import com.organizingphotos.app.data.PhotoAnalysis
import com.organizingphotos.app.data.WorkTag

@Composable
fun Thumb(uri: Uri?, modifier: Modifier) {
    if (uri == null) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    } else {
        AsyncImage(
            model = uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

class IntentSenderLauncher(
    private val launcher: ManagedActivityResultLauncher<IntentSenderRequest, ActivityResult>,
) {
    fun launch(sender: IntentSender) = launcher.launch(IntentSenderRequest.Builder(sender).build())
}

/** 시스템 확인 창(사진 이동·휴지통)을 띄우고 결과(허용 여부)를 받는다. */
@Composable
fun rememberIntentSenderLauncher(onResult: (Boolean) -> Unit): IntentSenderLauncher {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        onResult(it.resultCode == Activity.RESULT_OK)
    }
    return remember(launcher) { IntentSenderLauncher(launcher) }
}

enum class WorkFilter(val label: String) { ALL("전체"), PRIVATE("사생활"), WORK("업무") }

fun List<Long>.filterWork(filter: WorkFilter, analyses: Map<Long, PhotoAnalysis>): List<Long> = when (filter) {
    WorkFilter.ALL -> this
    WorkFilter.PRIVATE -> filter { analyses[it]?.workTag == WorkTag.PRIVATE }
    WorkFilter.WORK -> filter { analyses[it]?.workTag == WorkTag.WORK }
}

@Composable
fun WorkFilterRow(selected: WorkFilter, onSelect: (WorkFilter) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WorkFilter.entries.forEach { f ->
            FilterChip(selected = selected == f, onClick = { onSelect(f) }, label = { Text(f.label) })
        }
    }
}

/**
 * 사진 격자.
 * @param excluded 빠진(옮기지 않을) 사진 표시
 * @param marked 오른쪽 위에 표시할 사진(예: 다른 사진첩에 있는 사진)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoGrid(
    ids: List<Long>,
    byId: Map<Long, Photo>,
    modifier: Modifier = Modifier,
    excluded: Set<Long> = emptySet(),
    marked: Set<Long> = emptySet(),
    onClick: (Long) -> Unit = {},
    onLongClick: ((Long) -> Unit)? = null,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp),
        modifier = modifier,
        contentPadding = PaddingValues(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(ids, key = { it }) { id ->
            val out = id in excluded
            Box(
                Modifier
                    .aspectRatio(1f)
                    .combinedClickable(onClick = { onClick(id) }, onLongClick = onLongClick?.let { { it(id) } })
            ) {
                Thumb(byId[id]?.uri, Modifier.fillMaxSize().alpha(if (out) 0.3f else 1f))
                if (out) {
                    Icon(
                        Icons.Default.RemoveCircle, contentDescription = "빠짐",
                        tint = Color.White, modifier = Modifier.align(Alignment.Center),
                    )
                } else if (id in marked) {
                    Icon(
                        Icons.Default.CheckCircle, contentDescription = "다른 사진첩에 있음",
                        tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                    )
                }
            }
        }
    }
}
