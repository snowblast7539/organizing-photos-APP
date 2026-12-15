package com.organizingphotos.app.analysis

import android.content.ContentResolver
import android.graphics.Bitmap
import android.util.Size
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.organizingphotos.app.data.Photo
import com.organizingphotos.app.data.PhotoAnalysis
import com.organizingphotos.app.data.PhotoRepository
import com.organizingphotos.app.data.WorkTag
import kotlinx.coroutines.tasks.await
import java.util.Calendar

/** 사진 한 장을 기기 안에서 분석한다: 위치(EXIF), 얼굴, 장면 라벨 → 업무/사생활 표시. */
class PhotoAnalyzer(
    private val resolver: ContentResolver,
    private val repo: PhotoRepository,
) {
    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.08f)
            .build()
    )
    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build()
    )

    suspend fun analyze(photo: Photo): PhotoAnalysis {
        val isScreenshot = photo.relativePath.contains("Screenshot", ignoreCase = true)
        val latLng = if (isScreenshot) null else repo.readLatLng(photo.uri)

        val bitmap: Bitmap? = try {
            resolver.loadThumbnail(photo.uri, Size(1024, 1024), null)
        } catch (e: Exception) {
            null
        }

        val faces = ArrayList<FloatArray>()
        val labels = ArrayList<String>()
        if (bitmap != null) {
            val image = InputImage.fromBitmap(bitmap, 0)
            if (!isScreenshot) {
                try {
                    for (face in faceDetector.process(image).await()) {
                        val crop = FaceEmbedder.alignedCrop(bitmap, face) ?: continue
                        faces += FaceEmbedder.embed(crop)
                        crop.recycle()
                    }
                } catch (e: Exception) { /* 분석 실패 → 얼굴 없음으로 */ }
            }
            try {
                labeler.process(image).await().forEach { labels += it.text }
            } catch (e: Exception) { }
            bitmap.recycle()
        }

        return PhotoAnalysis(
            photoId = photo.id,
            dateModified = photo.dateModified,
            lat = latLng?.first,
            lng = latLng?.second,
            faces = faces,
            labels = labels,
            workTag = WorkClassifier.classify(labels, faces.size, photo.dateTaken, isScreenshot),
        )
    }

    fun close() {
        faceDetector.close()
        labeler.close()
    }
}

/**
 * 업무/사생활 간이 점수. 업무 사진 = 제품·현장·문서.
 * 정식 버전에서는 OCR·장소 이름("OO현장")·인물 관계 신호를 더한다.
 */
object WorkClassifier {
    private val workLabels = setOf(
        "Paper", "Poster", "Desk", "Computer", "Laptop", "Monitor", "Machine", "Tool",
        "Building", "Skyscraper", "Construction", "Crane", "Pipe", "Wood", "Metal", "Brick",
        "Shelf", "Box", "Product", "Electronic device", "Circuit", "Whiteboard", "Handwriting",
        "Receipt", "Menu", "Screenshot", "Cabinetry", "Factory", "Warehouse", "Concrete",
    )
    private val privateLabels = setOf(
        "Food", "Dog", "Cat", "Pet", "Selfie", "Smile", "Beach", "Sky", "Mountain", "Flower",
        "Cake", "Baby", "Child", "Toy", "Party", "Sunset", "Lake", "Sea", "Plant", "Dessert",
        "Bird", "Fun", "Vacation", "Christmas", "Wedding", "Pizza", "Bread", "Cuisine",
    )

    fun classify(labels: List<String>, faceCount: Int, takenAt: Long, isScreenshot: Boolean): WorkTag {
        var score = 0
        for (l in labels) {
            if (l in workLabels) score += 2
            if (l in privateLabels) score -= 2
        }
        if (faceCount >= 1) score -= 1
        val cal = Calendar.getInstance().apply { timeInMillis = takenAt }
        val weekend = cal.get(Calendar.DAY_OF_WEEK) in setOf(Calendar.SATURDAY, Calendar.SUNDAY)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        if (!weekend && hour in 9..18) score += 1 else score -= 1
        if (isScreenshot) return WorkTag.UNKNOWN
        return when {
            score >= 2 -> WorkTag.WORK
            score <= -2 -> WorkTag.PRIVATE
            else -> WorkTag.UNKNOWN
        }
    }
}
