package com.organizingphotos.app.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface

/** MediaStore 로 사진을 읽고, 폴더를 옮긴다. */
class PhotoRepository(private val resolver: ContentResolver) {

    private val collection: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    fun loadPhotos(): List<Photo> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED,
        )
        val result = ArrayList<Photo>()
        resolver.query(
            collection, projection, null, null,
            "${MediaStore.Images.Media.DATE_TAKEN} DESC",
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val pathCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
            val takenCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val modCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val modified = c.getLong(modCol) * 1000L
                val taken = if (c.isNull(takenCol)) modified else c.getLong(takenCol)
                result += Photo(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    displayName = c.getString(nameCol) ?: "",
                    relativePath = c.getString(pathCol) ?: "",
                    dateTaken = if (taken > 0) taken else modified,
                    dateModified = modified,
                )
            }
        }
        return result
    }

    /** 사진 EXIF 의 GPS 좌표. ACCESS_MEDIA_LOCATION 권한이 없으면 null 이 나올 수 있다. */
    fun readLatLng(uri: Uri): Pair<Double, Double>? {
        val original = try {
            MediaStore.setRequireOriginal(uri)
        } catch (e: Exception) {
            uri
        }
        val latLng = try {
            resolver.openInputStream(original)?.use { ExifInterface(it).latLong }
        } catch (e: Exception) {
            // 권한이 없으면 원본 요청이 거부된다 → 위치 없음으로 처리
            null
        } ?: return null
        val (lat, lng) = latLng[0] to latLng[1]
        if (lat == 0.0 && lng == 0.0) return null
        return lat to lng
    }

    /**
     * 사진을 다른 폴더로 옮긴다. RELATIVE_PATH 만 바꾸면 MediaStore 가 실제 파일을 옮기고
     * 촬영 날짜·EXIF 는 그대로 유지된다. 다른 앱이 찍은 사진은 createWriteRequest 로
     * 사용자 확인을 먼저 받아야 한다.
     * @return 성공한 사진 ID 목록
     */
    fun moveTo(photos: List<Photo>, targetRelativePath: String): List<Long> {
        val moved = ArrayList<Long>()
        for (p in photos) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.RELATIVE_PATH, targetRelativePath)
            }
            val ok = try {
                resolver.update(p.uri, values, null, null) > 0
            } catch (e: Exception) {
                false
            }
            if (ok) moved += p.id
        }
        return moved
    }

    fun moveBack(entries: Map<Long, String>): Int {
        var count = 0
        for ((id, original) in entries) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.RELATIVE_PATH, original)
            }
            val ok = try {
                resolver.update(ContentUris.withAppendedId(collection, id), values, null, null) > 0
            } catch (e: Exception) {
                false
            }
            if (ok) count++
        }
        return count
    }

    fun uriOf(id: Long): Uri = ContentUris.withAppendedId(collection, id)
}
