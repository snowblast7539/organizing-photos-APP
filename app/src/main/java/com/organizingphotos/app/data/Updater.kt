package com.organizingphotos.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.organizingphotos.app.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 앱 안에서 새 버전 확인·설치.
 *
 * 플레이스토어 없이 GitHub Releases 에 올라간 APK 를 확인한다. 릴리스 태그는
 * "build-<빌드번호>" 형식이고, 빌드번호가 지금 앱의 versionCode 보다 크면 새 버전이다.
 * 같은 서명 키로 빌드된 APK 만 기존 앱 위에 덮어 설치된다(데이터 유지).
 */
class Updater(private val context: Context) {

    data class Release(val versionCode: Int, val name: String, val notes: String, val apkUrl: String)

    /** 새 버전이 있으면 반환, 없으면 null. 네트워크 오류는 예외로 올린다. */
    fun checkLatest(): Release? {
        val url = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (conn.responseCode == 404) return null // 아직 릴리스 없음
            if (conn.responseCode !in 200..299) error("업데이트 서버 응답 오류 (${conn.responseCode})")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val code = json.optString("tag_name").substringAfter("build-", "").toIntOrNull() ?: return null
            val assets = json.optJSONArray("assets") ?: return null
            var apk: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) apk = a.optString("browser_download_url")
            }
            if (apk == null || code <= BuildConfig.VERSION_CODE) return null
            return Release(code, json.optString("name"), json.optString("body"), apk)
        } finally {
            conn.disconnect()
        }
    }

    /** APK 를 앱 캐시에 내려받는다. */
    fun download(release: Release, onProgress: (Float) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "update-${release.versionCode}.apk")
        var url = URL(release.apkUrl)
        var conn: HttpURLConnection
        // GitHub 다운로드는 다른 주소로 넘겨주므로 직접 따라간다
        var hops = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            val code = conn.responseCode
            if (code in 300..399 && hops < 5) {
                url = URL(conn.getHeaderField("Location"))
                conn.disconnect()
                hops++
                continue
            }
            if (code !in 200..299) error("다운로드 실패 ($code)")
            break
        }
        try {
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return out
    }

    /** 이 앱이 APK 설치를 요청할 수 있는지(“출처를 알 수 없는 앱 설치” 허용 여부). */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** 시스템 설치 화면을 연다. */
    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
