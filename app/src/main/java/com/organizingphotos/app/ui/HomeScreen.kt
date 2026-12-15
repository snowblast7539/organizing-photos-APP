package com.organizingphotos.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.organizingphotos.app.data.AlbumRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel, nav: Navigator) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val progress by vm.progress.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(listOf("인물", "장소", "내 사진첩")[tab]) },
                    actions = {
                        IconButton(onClick = { nav.push(Screen.Settings) }) {
                            Icon(Icons.Default.Settings, contentDescription = "설정")
                        }
                    },
                )
                progress?.let { p ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        LinearProgressIndicator(
                            progress = { if (p.total == 0) 0f else p.done.toFloat() / p.total },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "사진 분석 중 ${p.done} / ${p.total} · 휴대폰 안에서만 처리해요",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Face, null) }, label = { Text("인물") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Place, null) }, label = { Text("장소") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.PhotoLibrary, null) }, label = { Text("사진첩") })
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> PeopleTab(vm, nav)
                1 -> PlacesTab(vm, nav)
                else -> AlbumsTab(vm)
            }
        }
    }
}

@Composable
private fun PeopleTab(vm: AppViewModel, nav: Navigator) {
    val people by vm.people.collectAsStateWithLifecycle()
    val byId by vm.photoById.collectAsStateWithLifecycle()
    val strictness by vm.strictness.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()

    Column {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("느슨하게", style = MaterialTheme.typography.labelSmall)
            Slider(
                value = strictness, onValueChange = vm::setStrictness,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text("엄격하게", style = MaterialTheme.typography.labelSmall)
        }
        Text(
            "같은 사람이 여러 묶음으로 나뉘면 '느슨하게', 다른 사람이 섞이면 '엄격하게'로 옮겨 보세요. 이름을 붙인 인물은 유지돼요.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (people.isEmpty()) {
            EmptyMessage(if (progress != null) "사진을 분석하고 있어요. 얼굴이 모이면 여기에 인물이 나타나요." else "얼굴이 나온 사진을 아직 찾지 못했어요.")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(people, key = { it.key }) { g ->
                    Column(
                        Modifier.clickable { nav.push(Screen.Person(g.key)) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Thumb(
                            byId[g.photoIds.first()]?.uri,
                            Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(g.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${g.photoIds.size}장", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlacesTab(vm: AppViewModel, nav: Navigator) {
    val places by vm.places.collectAsStateWithLifecycle()
    val byId by vm.photoById.collectAsStateWithLifecycle()
    val analyses by vm.analyses.collectAsStateWithLifecycle()
    val noLocation = remember(analyses) { analyses.values.count { it.lat == null } }

    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        if (analyses.isNotEmpty() && places.isEmpty()) {
            item {
                EmptyMessage(
                    "위치 정보가 있는 사진이 없어요.\n갤럭시 카메라 → 설정 → '위치 태그'를 켜면 앞으로 찍는 사진부터 장소별로 정리돼요."
                )
            }
        }
        items(places, key = { it.key }) { g ->
            ListItem(
                modifier = Modifier.clickable { nav.push(Screen.Place(g.key)) },
                leadingContent = {
                    Thumb(byId[g.photoIds.first()]?.uri, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
                },
                headlineContent = { Text(g.title) },
                supportingContent = { Text("${g.photoIds.size}장") },
            )
        }
        if (noLocation > 0) {
            item {
                Text(
                    "위치 정보가 없는 사진 ${noLocation}장은 장소 목록에서 빠져 있어요.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun AlbumsTab(vm: AppViewModel) {
    val albums by vm.albums.collectAsStateWithLifecycle()
    val byId by vm.photoById.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<AlbumRecord?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val restoreLauncher = rememberIntentSenderLauncher { ok ->
        val album = deleting ?: return@rememberIntentSenderLauncher
        deleting = null
        if (ok) scope.launch {
            val n = vm.deleteAlbumRestore(album)
            message = "'${album.name}' 사진첩을 지우고 사진 ${n}장을 원래 폴더로 되돌렸어요."
        }
    }
    val trashLauncher = rememberIntentSenderLauncher { ok ->
        val album = deleting ?: return@rememberIntentSenderLauncher
        deleting = null
        if (ok) scope.launch {
            vm.forgetAlbum(album)
            message = "'${album.name}' 사진첩의 사진을 휴지통으로 보냈어요."
        }
    }
    var confirm by remember { mutableStateOf<AlbumRecord?>(null) }

    if (albums.isEmpty()) {
        EmptyMessage("아직 만든 사진첩이 없어요.\n인물이나 장소를 골라 [사진첩 만들기]를 눌러 보세요.")
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        items(albums, key = { it.name }) { a ->
            val ids = a.entries.keys.filter { it in byId }
            ListItem(
                leadingContent = {
                    Thumb(ids.firstOrNull()?.let { byId[it]?.uri }, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
                },
                headlineContent = { Text(a.name) },
                supportingContent = {
                    Text("${ids.size}장 · ${a.relativePath} · ${SimpleDateFormat("yyyy.M.d", Locale.KOREA).format(Date(a.createdAt))}")
                },
                trailingContent = {
                    IconButton(onClick = { confirm = a }) { Icon(Icons.Default.Delete, contentDescription = "삭제") }
                },
            )
        }
    }

    confirm?.let { a ->
        val ids = a.entries.keys.filter { it in byId }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("'${a.name}' 사진첩 삭제") },
            text = { Text("사진 ${ids.size}장을 어떻게 할까요?\n기본은 사진을 원래 폴더(카메라 등)로 되돌리는 거예요.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    deleting = a
                    if (ids.isEmpty()) scope.launch { vm.forgetAlbum(a); deleting = null }
                    else restoreLauncher.launch(vm.writeRequest(ids))
                }) { Text("원래 폴더로 되돌리기") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        confirm = null
                        deleting = a
                        if (ids.isEmpty()) scope.launch { vm.forgetAlbum(a); deleting = null }
                        else trashLauncher.launch(vm.trashRequest(ids))
                    }) { Text("사진도 휴지통으로") }
                    TextButton(onClick = { confirm = null }) { Text("취소") }
                }
            },
        )
    }
    message?.let { m ->
        AlertDialog(
            onDismissRequest = { message = null },
            text = { Text(m) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("확인") } },
        )
    }
}

@Composable
fun EmptyMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
