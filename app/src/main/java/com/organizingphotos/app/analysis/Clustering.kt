package com.organizingphotos.app.analysis

import com.organizingphotos.app.data.FaceKey
import com.organizingphotos.app.data.PersonGroup
import com.organizingphotos.app.data.Photo
import com.organizingphotos.app.data.PhotoAnalysis
import com.organizingphotos.app.data.PlaceGroup
import com.organizingphotos.app.data.faceKey
import com.organizingphotos.app.data.photoId
import kotlin.math.cos
import kotlin.math.sqrt

object Clustering {
    /** "이 인물에서 빼기" 표시 */
    const val EXCLUDED = "\u0000excluded"

    /**
     * 얼굴을 비슷한 것끼리 묶는다(중심점 기반 단순 묶기, 2회 반복).
     * 사용자가 붙인 이름이 같은 묶음은 하나로 합친다 → "합치기" = 같은 이름 붙이기.
     * @param threshold 유사도 기준(높을수록 엄격하게 묶음)
     * @param minPhotos 이름 없는 묶음은 이 장수 이상일 때만 목록에 보인다
     */
    fun clusterPeople(
        analyses: Collection<PhotoAnalysis>,
        faceNames: Map<FaceKey, String>,
        threshold: Float,
        minPhotos: Int = 3,
    ): List<PersonGroup> {
        val keys = ArrayList<FaceKey>()
        val vecs = ArrayList<FloatArray>()
        for (a in analyses.sortedBy { it.photoId }) {
            a.faces.forEachIndexed { i, v -> keys += faceKey(a.photoId, i); vecs += v }
        }
        if (keys.isEmpty()) return emptyList()

        // 1차: 가장 비슷한 묶음에 넣고, 기준보다 낮으면 새 묶음을 만든다
        val centroids = ArrayList<FloatArray>()
        val sums = ArrayList<FloatArray>()
        val assign = IntArray(keys.size)
        for (i in vecs.indices) {
            val v = vecs[i]
            val best = bestMatch(v, centroids, threshold)
            if (best == -1) {
                centroids += v.copyOf()
                sums += v.copyOf()
                assign[i] = centroids.size - 1
            } else {
                val sum = sums[best]
                for (d in sum.indices) sum[d] += v[d]
                centroids[best] = normalized(sum)
                assign[i] = best
            }
        }
        // 2차: 완성된 묶음 중심으로 다시 배정(처리 순서 영향 줄이기)
        for (i in vecs.indices) {
            val best = bestMatch(vecs[i], centroids, threshold)
            if (best != -1) assign[i] = best
        }

        // 묶음별 얼굴
        val byCluster = HashMap<Int, MutableList<FaceKey>>()
        for (i in keys.indices) byCluster.getOrPut(assign[i]) { ArrayList() } += keys[i]

        // 이름 정하기: 사용자가 직접 이름 붙인 얼굴은 그 이름으로(제외 표시는 빠짐),
        // 나머지는 같은 묶음 안 이름 중 가장 많은 것을 따른다.
        val named = LinkedHashMap<String, MutableList<FaceKey>>()
        val unnamed = ArrayList<List<FaceKey>>()
        for (faces in byCluster.values) {
            val majority = faces.mapNotNull { faceNames[it] }
                .filter { it != EXCLUDED }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            val rest = ArrayList<FaceKey>()
            for (f in faces) {
                val own = faceNames[f]
                when {
                    own == EXCLUDED -> Unit
                    own != null -> named.getOrPut(own) { ArrayList() } += f
                    majority != null -> named.getOrPut(majority) { ArrayList() } += f
                    else -> rest += f
                }
            }
            if (rest.isNotEmpty()) unnamed += rest
        }

        val result = ArrayList<PersonGroup>()
        for ((name, faces) in named) {
            result += PersonGroup(
                key = "name:$name", name = name, faceKeys = faces,
                photoIds = faces.map { it.photoId() }.distinct(),
            )
        }
        for (faces in unnamed) {
            val photos = faces.map { it.photoId() }.distinct()
            if (photos.size < minPhotos) continue
            result += PersonGroup(key = "face:${faces.first()}", name = null, faceKeys = faces, photoIds = photos)
        }
        return result.sortedWith(compareBy<PersonGroup> { it.name == null }.thenByDescending { it.photoIds.size })
    }

    private fun bestMatch(v: FloatArray, centroids: List<FloatArray>, threshold: Float): Int {
        var best = -1
        var bestSim = threshold
        for (c in centroids.indices) {
            val sim = FaceEmbedder.similarity(v, centroids[c])
            if (sim >= bestSim) { bestSim = sim; best = c }
        }
        return best
    }

    private fun normalized(v: FloatArray): FloatArray {
        var n = 0f
        for (x in v) n += x * x
        n = sqrt(n)
        return if (n == 0f) v.copyOf() else FloatArray(v.size) { v[it] / n }
    }

    /**
     * 위치가 가까운 사진끼리 묶는다(기본 반경 300m). 오래된 사진부터 처리해서
     * 새 사진이 늘어도 장소 키(첫 사진 좌표)가 잘 바뀌지 않게 한다.
     * 이름이 같은 장소는 하나로 합친다.
     */
    fun clusterPlaces(
        photos: List<Photo>,
        analyses: Map<Long, PhotoAnalysis>,
        placeNames: Map<String, String>,
        autoNames: Map<String, String>,
        radiusMeters: Double = 300.0,
    ): List<PlaceGroup> {
        data class Acc(val key: String, var lat: Double, var lng: Double, val ids: MutableList<Long>)

        val accs = ArrayList<Acc>()
        for (p in photos.sortedBy { it.dateTaken }) {
            val a = analyses[p.id] ?: continue
            val lat = a.lat ?: continue
            val lng = a.lng ?: continue
            var best: Acc? = null
            var bestDist = radiusMeters
            for (acc in accs) {
                val d = distanceMeters(lat, lng, acc.lat, acc.lng)
                if (d <= bestDist) { bestDist = d; best = acc }
            }
            if (best == null) {
                accs += Acc(placeKey(lat, lng), lat, lng, mutableListOf(p.id))
            } else {
                val n = best.ids.size
                best.lat = (best.lat * n + lat) / (n + 1)
                best.lng = (best.lng * n + lng) / (n + 1)
                best.ids += p.id
            }
        }

        val groups = accs.map {
            PlaceGroup(
                key = it.key, lat = it.lat, lng = it.lng,
                autoName = autoNames[it.key], userName = placeNames[it.key], photoIds = it.ids,
            )
        }
        // 사용자 이름이 같은 장소는 합친다
        val (named, unnamed) = groups.partition { it.userName != null }
        val merged = named.groupBy { it.userName!! }.map { (name, list) ->
            val first = list.maxBy { it.photoIds.size }
            first.copy(key = "name:$name", photoIds = list.flatMap { it.photoIds })
        }
        return (merged + unnamed).sortedByDescending { it.photoIds.size }
    }

    fun placeKey(lat: Double, lng: Double): String = "%.3f,%.3f".format(java.util.Locale.US, lat, lng)

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val x = Math.toRadians(lng2 - lng1) * cos(Math.toRadians((lat1 + lat2) / 2))
        val y = Math.toRadians(lat2 - lat1)
        return sqrt(x * x + y * y) * r
    }
}
