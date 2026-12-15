package com.organizingphotos.app.analysis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 얼굴 → 숫자 벡터.
 *
 * 프로토타입용 간이 방식: 두 눈 위치로 얼굴을 바로 세운 뒤 64x64 흑백으로 줄이고
 * LBP(Local Binary Pattern) 히스토그램을 특징으로 쓴다. 추가 모델 파일 없이 동작하지만
 * 정확도는 딥러닝 얼굴 인식 모델(MobileFaceNet 등)보다 낮다. 정식 버전에서는 이 클래스만
 * TFLite 모델로 바꾸면 된다.
 */
object FaceEmbedder {
    private const val SIZE = 64
    private const val GRID = 4
    private const val BINS = 59
    const val DIM = GRID * GRID * BINS

    private val uniformIndex: IntArray = IntArray(256).also { table ->
        var next = 0
        for (code in 0 until 256) {
            var transitions = 0
            for (b in 0 until 8) {
                val cur = (code shr b) and 1
                val nxt = (code shr ((b + 1) % 8)) and 1
                if (cur != nxt) transitions++
            }
            table[code] = if (transitions <= 2) next++ else -1
        }
        for (code in 0 until 256) if (table[code] == -1) table[code] = BINS - 1
    }

    /** 얼굴을 정렬해 64x64 흑백 비트맵으로 자른다. 너무 작거나 옆모습이면 null. */
    fun alignedCrop(src: Bitmap, face: Face): Bitmap? {
        val box = face.boundingBox
        if (box.width() < 48 || box.height() < 48) return null
        if (kotlin.math.abs(face.headEulerAngleY) > 35f) return null

        val l = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val r = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val matrix = Matrix()
        if (l != null && r != null) {
            // 화면상 왼쪽 눈/오른쪽 눈 순서로 정렬
            val (a, b) = if (l.x <= r.x) l to r else r to l
            val angle = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
            val eyeDist = hypot(b.x - a.x, b.y - a.y)
            if (eyeDist < 8f) return null
            val cx = (a.x + b.x) / 2f
            val cy = (a.y + b.y) / 2f
            val scale = SIZE * 0.42f / eyeDist
            matrix.postTranslate(-cx, -cy)
            matrix.postRotate(-angle)
            matrix.postScale(scale, scale)
            // 두 눈의 중간점이 위에서 36% 지점에 오도록
            matrix.postTranslate(SIZE / 2f, SIZE * 0.36f)
        } else {
            val side = max(box.width(), box.height()) * 0.9f
            val scale = SIZE / side
            matrix.postTranslate(-box.exactCenterX(), -box.exactCenterY())
            matrix.postScale(scale, scale)
            matrix.postTranslate(SIZE / 2f, SIZE / 2f)
        }
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.GRAY)
            drawBitmap(src, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return out
    }

    fun embed(crop: Bitmap): FloatArray {
        val pixels = IntArray(SIZE * SIZE)
        crop.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        val gray = IntArray(SIZE * SIZE) { i ->
            val c = pixels[i]
            (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
        }
        equalize(gray)

        val hist = FloatArray(DIM)
        val inner = SIZE - 2
        for (y in 1 until SIZE - 1) {
            for (x in 1 until SIZE - 1) {
                val c = gray[y * SIZE + x]
                var code = 0
                if (gray[(y - 1) * SIZE + (x - 1)] >= c) code = code or 1
                if (gray[(y - 1) * SIZE + x] >= c) code = code or 2
                if (gray[(y - 1) * SIZE + (x + 1)] >= c) code = code or 4
                if (gray[y * SIZE + (x + 1)] >= c) code = code or 8
                if (gray[(y + 1) * SIZE + (x + 1)] >= c) code = code or 16
                if (gray[(y + 1) * SIZE + x] >= c) code = code or 32
                if (gray[(y + 1) * SIZE + (x - 1)] >= c) code = code or 64
                if (gray[y * SIZE + (x - 1)] >= c) code = code or 128
                val gx = minOf(GRID - 1, (x - 1) * GRID / inner)
                val gy = minOf(GRID - 1, (y - 1) * GRID / inner)
                hist[(gy * GRID + gx) * BINS + uniformIndex[code]] += 1f
            }
        }
        // 칸마다 합이 1이 되게 → 제곱근(Hellinger) → 전체 L2 정규화
        for (cell in 0 until GRID * GRID) {
            var sum = 0f
            for (b in 0 until BINS) sum += hist[cell * BINS + b]
            if (sum > 0f) for (b in 0 until BINS) hist[cell * BINS + b] = sqrt(hist[cell * BINS + b] / sum)
        }
        var norm = 0f
        for (v in hist) norm += v * v
        norm = sqrt(norm)
        if (norm > 0f) for (i in hist.indices) hist[i] /= norm
        return hist
    }

    private fun equalize(gray: IntArray) {
        val h = IntArray(256)
        for (g in gray) h[g.coerceIn(0, 255)]++
        val cdf = IntArray(256)
        var acc = 0
        for (i in 0 until 256) { acc += h[i]; cdf[i] = acc }
        val min = cdf.first { it > 0 }
        val range = (gray.size - min).coerceAtLeast(1)
        for (i in gray.indices) gray[i] = (cdf[gray[i].coerceIn(0, 255)] - min) * 255 / range
    }

    fun similarity(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }
}
