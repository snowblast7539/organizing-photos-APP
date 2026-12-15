package com.organizingphotos.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.organizingphotos.app.BuildConfig
import kotlinx.coroutines.launch

/** 사진첩 만들기 미리보기: 옮길 사진 확인, 겹치는 사진 처리, 이름 입력 → 만들기 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateAlbumScreen(vm: AppViewModel, nav: Navigator, draft: AlbumDraft) {
    val byId by vm.photoById.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(draft.suggestedName) }
    var excluded by remember { mutableStateOf(setOf<Long>()) }
    // 이미 다른 사진첩에 있는 사진: 기본은 건너뛰기
    var moveOverlapping by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val cleanName = vm.sanitizeAlbumName(name)
    val target = "Pictures/$cleanName/"
    val ids = draft.photoIds.filter { it in byId }
    val overlapping = remember(ids, albums, cleanName) {
        ids.filter { id -> albums.any { it.name != cleanName && id in it.entries } }.toSet()
    }
    val alreadyHere = remember(ids, byId, cleanName) {
        ids.filter { byId[it]?.relativePath == target }.toSet()
    }
    val toMove = ids.filter {
        it !in excluded && it !in alreadyHere && (moveOverlapping || it !in overlapping)
    }

    var pending by remember { mutableStateOf<List<Long>>(emptyList()) }
    val launcher = rememberIntentSenderLauncher { ok ->
        if (!ok) { working = false; return@rememberIntentSenderLauncher }
        scope.launch {
            val moved = vm.createAlbum(cleanName, pending)
            working = false
            nav.replaceTop(Screen.Done(cleanName, moved))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("사진첩 만들기") },
                navigationIcon = { IconButton(onClick = nav::pop) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = {
                        if (cleanName.isBlank()) { error = "사진첩 이름을 입력해 주세요."; return@Button }
                        working = true
                        pending = toMove
                        try {
                            launcher.launch(vm.writeRequest(toMove))
                        } catch (e: Exception) {
                            working = false
                            error = "사진 이동 요청을 만들지 못했어요: ${e.message}"
                        }
                    },
                    enabled = toMove.isNotEmpty() && !working,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text(if (working) "옮기는 중…" else "만들기 (${toMove.size}장 옮기기)") }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("사진첩 이름") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "갤러리 폴더: $target" + if (vm.albumNameTaken(cleanName)) " (기존 사진첩에 추가)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "사진은 복사하지 않고 이 폴더로 '이동'해요. 카메라 폴더에서는 빠지고, 삼성 갤러리 앨범에 바로 보여요. " +
                        "사진첩을 지우면 원래 폴더로 되돌릴 수 있어요.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (overlapping.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("이미 다른 사진첩에 있는 사진 ${overlapping.size}장")
                                Text(
                                    if (moveOverlapping) "여기로 옮겨요 (원래 사진첩에서는 빠져요)" else "건너뛰어요 (기본)",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(checked = moveOverlapping, onCheckedChange = { moveOverlapping = it })
                        }
                    }
                }
                Text(
                    "사진을 누르면 빼거나 다시 넣을 수 있어요. ✓ 표시는 다른 사진첩에 있는 사진이에요.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            HorizontalDivider()
            PhotoGrid(
                ids = ids, byId = byId,
                modifier = Modifier.fillMaxSize(),
                excluded = excluded + alreadyHere + if (moveOverlapping) emptySet() else overlapping,
                marked = overlapping,
                onClick = { id ->
                    if (id in overlapping && !moveOverlapping) return@PhotoGrid
                    excluded = if (id in excluded) excluded - id else excluded + id
                },
            )
        }
    }

    error?.let { e ->
        AlertDialog(
            onDismissRequest = { error = null },
            text = { Text(e) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("확인") } },
        )
    }
}

@Composable
fun DoneScreen(nav: Navigator, name: String, moved: Int) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("'$name' 사진첩을 만들었어요", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("사진 ${moved}장을 Pictures/$name 폴더로 옮겼어요.", textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "삼성 클라우드·OneDrive·구글 포토가 '카메라' 폴더만 백업하도록 설정돼 있다면, 옮긴 사진이 백업에서 빠질 수 있어요. 백업 설정을 한 번 확인해 주세요.",
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = { openGallery(context) }, modifier = Modifier.fillMaxWidth()) { Text("갤러리에서 열기") }
        OutlinedButton(onClick = nav::home, modifier = Modifier.fillMaxWidth()) { Text("처음으로") }
    }
}

private fun openGallery(context: Context) {
    try {
        context.startActivity(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) { }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, nav: Navigator) {
    val update by vm.update.collectAsStateWithLifecycle()
    var confirmReset by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("설정") },
                navigationIcon = { IconButton(onClick = nav::pop) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("앱 버전 ${BuildConfig.VERSION_NAME} (빌드 ${BuildConfig.VERSION_CODE})")
            Button(
                onClick = { vm.checkForUpdate() },
                enabled = update !is UpdateState.Checking && update !is UpdateState.Downloading,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (update is UpdateState.Checking) "확인 중…" else "업데이트 확인") }
            Text(
                "앱을 열 때마다 새 버전을 자동으로 확인해요. 새 버전이 있으면 알려 드리고, 받으면 바로 설치할 수 있어요.",
                style = MaterialTheme.typography.bodySmall,
            )
            HorizontalDivider()
            OutlinedButton(onClick = { vm.rescan() }, modifier = Modifier.fillMaxWidth()) { Text("새 사진 다시 읽기") }
            OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth()) { Text("분석 결과 지우고 처음부터") }
            Text(
                "얼굴·위치 분석은 모두 이 휴대폰 안에서만 처리하고, 결과도 앱 안에만 저장해요. " +
                    "지금 버전의 인물 묶기는 간이 방식이라 정확도가 낮을 수 있어요.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("분석 결과 지우기") },
            text = { Text("인물·장소 이름과 분석 결과를 지우고 다시 분석해요. 만든 사진첩과 사진은 그대로예요.") },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetAnalysis() }) { Text("지우기") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("취소") } },
        )
    }
}
