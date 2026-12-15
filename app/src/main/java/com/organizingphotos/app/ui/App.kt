package com.organizingphotos.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** 화면 이동 (간단한 스택) */
sealed interface Screen {
    data object Home : Screen
    data class Person(val key: String) : Screen
    data class Place(val key: String) : Screen
    data class CreateAlbum(val draft: AlbumDraft) : Screen
    data class Done(val name: String, val moved: Int) : Screen
    data object Settings : Screen
}

class Navigator {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()
    fun push(s: Screen) { stack.add(s) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replaceTop(s: Screen) { stack[stack.lastIndex] = s }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

private fun requiredPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    else -> arrayOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
}

@Composable
fun App(vm: AppViewModel) {
    val context = LocalContext.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun canReadPhotos() = if (Build.VERSION.SDK_INT >= 33) {
        granted(Manifest.permission.READ_MEDIA_IMAGES) ||
            (Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
    } else granted(Manifest.permission.READ_EXTERNAL_STORAGE)

    var hasPermission by remember { mutableStateOf(canReadPhotos()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = canReadPhotos()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (!hasPermission) {
            PermissionScreen { launcher.launch(requiredPermissions()) }
        } else {
            LaunchedEffect(Unit) { vm.start() }
            val nav = remember { Navigator() }
            BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
            when (val s = nav.current) {
                Screen.Home -> HomeScreen(vm, nav)
                is Screen.Person -> PersonDetailScreen(vm, nav, s.key)
                is Screen.Place -> PlaceDetailScreen(vm, nav, s.key)
                is Screen.CreateAlbum -> CreateAlbumScreen(vm, nav, s.draft)
                is Screen.Done -> DoneScreen(nav, s.name, s.moved)
                Screen.Settings -> SettingsScreen(vm, nav)
            }
            UpdateDialog(vm)
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("사진첩 정리", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))
        Text(
            "사진을 인물별·장소별로 묶어 보여주고, 고른 사진으로 갤러리 사진첩(폴더)을 만들어요.\n\n" +
                "사진과 사진 속 위치 정보 접근을 허용해 주세요. 얼굴·위치 분석은 모두 이 휴대폰 안에서만 처리하고 밖으로 보내지 않아요.\n\n" +
                "장소별 정리를 쓰려면 갤럭시 카메라 설정에서 '위치 태그'를 켜 두세요.",
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest, modifier = Modifier.fillMaxWidth()) { Text("사진 접근 허용") }
    }
}

@Composable
private fun UpdateDialog(vm: AppViewModel) {
    val state by vm.update.collectAsStateWithLifecycle()
    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = vm::dismissUpdate,
            title = { Text("새 버전이 있어요") },
            text = {
                Text("${s.release.name.ifBlank { "빌드 ${s.release.versionCode}" }}\n\n${s.release.notes.take(500)}")
            },
            confirmButton = { TextButton(onClick = { vm.downloadUpdate(s.release) }) { Text("업데이트") } },
            dismissButton = { TextButton(onClick = vm::dismissUpdate) { Text("나중에") } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("내려받는 중") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(s.progress * 100).toInt()}%")
                }
            },
            confirmButton = {},
        )
        is UpdateState.ReadyToInstall -> AlertDialog(
            onDismissRequest = vm::dismissUpdate,
            title = { Text("설치 준비 완료") },
            text = {
                Text(
                    "[설치]를 누르면 시스템 설치 화면이 열려요.\n" +
                        "처음 한 번은 '이 출처 허용' 설정 화면이 먼저 나올 수 있어요. 허용한 뒤 뒤로 와서 다시 [설치]를 눌러 주세요.\n" +
                        "정리한 이름·사진첩 기록은 그대로 유지돼요."
                )
            },
            confirmButton = { TextButton(onClick = { vm.installUpdate(s.apk) }) { Text("설치") } },
            dismissButton = { TextButton(onClick = vm::dismissUpdate) { Text("닫기") } },
        )
        is UpdateState.UpToDate -> AlertDialog(
            onDismissRequest = vm::dismissUpdate,
            title = { Text("최신 버전이에요") },
            confirmButton = { TextButton(onClick = vm::dismissUpdate) { Text("확인") } },
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = vm::dismissUpdate,
            title = { Text("업데이트 확인 실패") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = vm::dismissUpdate) { Text("확인") } },
        )
        UpdateState.Checking, UpdateState.Idle -> Unit
    }
}
