package com.organizingphotos.app.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.organizingphotos.app.data.Photo

/** 사진 묶음(인물/장소) 공통 화면 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoSetScreen(
    vm: AppViewModel,
    nav: Navigator,
    title: String,
    subtitle: String?,
    photoIds: List<Long>,
    suggestedAlbumName: String,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onLongPress: ((Long) -> Unit)? = null,
) {
    val byId by vm.photoById.collectAsStateWithLifecycle()
    val analyses by vm.analyses.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(WorkFilter.ALL) }
    val context = LocalContext.current
    val shown = remember(photoIds, filter, analyses, byId) {
        photoIds.filter { it in byId }
            .sortedByDescending { byId[it]?.dateTaken ?: 0L }
            .filterWork(filter, analyses)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title)
                        subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = nav::pop) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") }
                },
                actions = {
                    IconButton(onClick = onRename) { Icon(Icons.Default.Edit, "이름 바꾸기") }
                    IconButton(onClick = onMerge) { Icon(Icons.Default.MergeType, "합치기") }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = { nav.push(Screen.CreateAlbum(AlbumDraft(suggestedAlbumName, shown))) },
                    enabled = shown.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text("이 사진들로 사진첩 만들기 (${shown.size}장)") }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            WorkFilterRow(filter) { filter = it }
            if (onLongPress != null) {
                Text(
                    "잘못 들어간 사진은 길게 눌러 뺄 수 있어요.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            PhotoGrid(
                ids = shown, byId = byId, modifier = Modifier.fillMaxSize(),
                onClick = { id ->
                    byId[id]?.let { openPhoto(context, it) }
                },
                onLongClick = onLongPress,
            )
        }
    }
}

private fun openPhoto(context: android.content.Context, photo: Photo) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(photo.uri, "image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    } catch (e: Exception) { }
}

@Composable
fun PersonDetailScreen(vm: AppViewModel, nav: Navigator, key: String) {
    val people by vm.people.collectAsStateWithLifecycle()
    val byId by vm.photoById.collectAsStateWithLifecycle()
    val group = people.firstOrNull { it.key == key }
    if (group == null) {
        NotFound(nav, "이 인물 묶음이 바뀌었어요. 목록에서 다시 골라 주세요.")
        return
    }
    var renaming by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Long?>(null) }

    PhotoSetScreen(
        vm, nav,
        title = group.title,
        subtitle = if (group.name == null) "이름을 붙이면 다음 분석에도 유지돼요" else null,
        photoIds = group.photoIds,
        suggestedAlbumName = group.name ?: "",
        onRename = { renaming = true },
        onMerge = { merging = true },
        onLongPress = { removing = it },
    )

    if (renaming) {
        NameDialog("인물 이름", group.name ?: "", onDismiss = { renaming = false }) { name ->
            renaming = false
            vm.renamePerson(group, name)
            nav.replaceTop(Screen.Person("name:${name.trim()}"))
        }
    }
    if (merging) {
        val others = people.filter { it.key != group.key }
        MergeDialog(
            title = "같은 사람과 합치기",
            options = others.map { Triple(it.key, it.title, byId[it.photoIds.first()]) },
            defaultName = { k -> others.first { it.key == k }.name ?: group.name ?: "" },
            onDismiss = { merging = false },
        ) { targetKey, name ->
            merging = false
            vm.mergePeople(listOf(group, others.first { it.key == targetKey }), name)
            nav.replaceTop(Screen.Person("name:${name.trim()}"))
        }
    }
    removing?.let { id ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("이 인물에서 빼기") },
            text = { Text("이 사진을 '${group.title}' 묶음에서 뺄까요? 사진 자체는 지워지지 않아요.") },
            confirmButton = {
                TextButton(onClick = { removing = null; vm.removeFromPerson(group, id) }) { Text("빼기") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("취소") } },
        )
    }
}

@Composable
fun PlaceDetailScreen(vm: AppViewModel, nav: Navigator, key: String) {
    val places by vm.places.collectAsStateWithLifecycle()
    val byId by vm.photoById.collectAsStateWithLifecycle()
    val group = places.firstOrNull { it.key == key }
    if (group == null) {
        NotFound(nav, "이 장소 묶음이 바뀌었어요. 목록에서 다시 골라 주세요.")
        return
    }
    var renaming by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }

    PhotoSetScreen(
        vm, nav,
        title = group.title,
        subtitle = if (group.userName != null && group.autoName != null) group.autoName else null,
        photoIds = group.photoIds,
        suggestedAlbumName = group.title,
        onRename = { renaming = true },
        onMerge = { merging = true },
    )

    if (renaming) {
        NameDialog("장소 이름 (예: 우리집, OO현장)", group.userName ?: group.autoName ?: "", onDismiss = { renaming = false }) { name ->
            renaming = false
            vm.renamePlace(group, name)
            nav.replaceTop(Screen.Place(if (name.isBlank()) group.key else "name:${name.trim()}"))
        }
    }
    if (merging) {
        val others = places.filter { it.key != group.key }
        MergeDialog(
            title = "다른 장소와 합치기",
            options = others.map { Triple(it.key, "${it.title} (${it.photoIds.size}장)", byId[it.photoIds.first()]) },
            defaultName = { group.title },
            onDismiss = { merging = false },
        ) { targetKey, name ->
            merging = false
            vm.mergePlaces(listOf(group, others.first { it.key == targetKey }), name)
            nav.replaceTop(Screen.Place("name:${name.trim()}"))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotFound(nav: Navigator, text: String) {
    Scaffold(topBar = {
        TopAppBar(
            title = {},
            navigationIcon = { IconButton(onClick = nav::pop) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
        )
    }) { p -> Column(Modifier.padding(p)) { EmptyMessage(text) } }
}

@Composable
fun NameDialog(label: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("이름 붙이기") },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("저장") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
private fun MergeDialog(
    title: String,
    options: List<Triple<String, String, Photo?>>,
    defaultName: (String) -> String,
    onDismiss: () -> Unit,
    onConfirm: (targetKey: String, name: String) -> Unit,
) {
    var selected by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (options.isEmpty()) Text("합칠 대상이 없어요.")
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(options, key = { it.first }) { (key, label, photo) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                selected = key
                                name = defaultName(key)
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == key, onClick = null)
                            Thumb(photo?.uri, Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)))
                            Text(label, Modifier.padding(start = 8.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("합친 뒤 이름") }, singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { selected?.let { onConfirm(it, name) } },
                enabled = selected != null && name.isNotBlank(),
            ) { Text("합치기") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
