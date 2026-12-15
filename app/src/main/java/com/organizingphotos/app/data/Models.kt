package com.organizingphotos.app.data

import android.net.Uri

/** 기기 사진 한 장 (MediaStore 기준). */
data class Photo(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    /** 예: "DCIM/Camera/" */
    val relativePath: String,
    val dateTaken: Long,
    val dateModified: Long,
)

/** 업무/사생활 자동 표시. 필터 용도로만 쓴다(숨기기·잠금 없음). */
enum class WorkTag { WORK, PRIVATE, UNKNOWN }

/** 사진 한 장의 분석 결과. 기기 안에서만 만들고 앱 내부 저장소에만 저장한다. */
data class PhotoAnalysis(
    val photoId: Long,
    val dateModified: Long,
    val lat: Double?,
    val lng: Double?,
    /** 얼굴마다 하나의 특징 벡터 */
    val faces: List<FloatArray>,
    val labels: List<String>,
    val workTag: WorkTag,
)

/** 얼굴 하나를 가리키는 키: "사진ID#얼굴순번" */
typealias FaceKey = String

fun faceKey(photoId: Long, index: Int): FaceKey = "$photoId#$index"
fun FaceKey.photoId(): Long = substringBefore('#').toLong()

/** 인물 묶음 */
data class PersonGroup(
    /** 화면 이동용 키. 이름이 있으면 이름, 없으면 대표 얼굴 키 */
    val key: String,
    val name: String?,
    val faceKeys: List<FaceKey>,
    val photoIds: List<Long>,
) {
    val title: String get() = name ?: "이름 없음"
}

/** 장소 묶음 */
data class PlaceGroup(
    val key: String,
    val lat: Double,
    val lng: Double,
    val autoName: String?,
    val userName: String?,
    val photoIds: List<Long>,
) {
    val title: String get() = userName ?: autoName ?: "%.3f, %.3f".format(lat, lng)
}

/** 앱이 만든 사진첩(갤러리 폴더) 기록. 삭제 시 원래 폴더로 되돌리기 위해 원래 경로를 남긴다. */
data class AlbumRecord(
    val name: String,
    /** 예: "Pictures/민지/" */
    val relativePath: String,
    val createdAt: Long,
    /** 사진 ID → 원래 경로 */
    val entries: Map<Long, String>,
)
