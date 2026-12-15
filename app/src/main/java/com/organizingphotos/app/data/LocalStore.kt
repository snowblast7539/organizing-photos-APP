package com.organizingphotos.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 앱 내부 저장소(JSON 파일)에 분석 결과·이름·사진첩 기록을 저장한다.
 * 프로토타입이라 DB(Room) 대신 단순 파일을 쓴다. 서버로 보내는 데이터는 없다.
 */
class LocalStore(context: Context) {
    private val dir = context.filesDir
    private val analysisFile = File(dir, "analysis.json")
    private val namesFile = File(dir, "names.json")
    private val albumsFile = File(dir, "albums.json")

    // ---------- 분석 결과 ----------

    fun loadAnalyses(): Map<Long, PhotoAnalysis> {
        if (!analysisFile.exists()) return emptyMap()
        return try {
            val arr = JSONArray(analysisFile.readText())
            val map = HashMap<Long, PhotoAnalysis>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val facesArr = o.getJSONArray("faces")
                val faces = (0 until facesArr.length()).map { fi ->
                    val f = facesArr.getJSONArray(fi)
                    FloatArray(f.length()) { f.getDouble(it).toFloat() }
                }
                val labelsArr = o.getJSONArray("labels")
                val a = PhotoAnalysis(
                    photoId = o.getLong("id"),
                    dateModified = o.getLong("mod"),
                    lat = if (o.has("lat")) o.getDouble("lat") else null,
                    lng = if (o.has("lng")) o.getDouble("lng") else null,
                    faces = faces,
                    labels = (0 until labelsArr.length()).map { labelsArr.getString(it) },
                    workTag = WorkTag.valueOf(o.optString("work", WorkTag.UNKNOWN.name)),
                )
                map[a.photoId] = a
            }
            map
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun saveAnalyses(analyses: Collection<PhotoAnalysis>) {
        val arr = JSONArray()
        for (a in analyses) {
            val o = JSONObject()
            o.put("id", a.photoId)
            o.put("mod", a.dateModified)
            a.lat?.let { o.put("lat", it) }
            a.lng?.let { o.put("lng", it) }
            val faces = JSONArray()
            for (f in a.faces) {
                val fa = JSONArray()
                // 소수점 4자리로 줄여 파일 크기를 줄인다
                for (v in f) fa.put(Math.round(v * 10000f) / 10000.0)
                faces.put(fa)
            }
            o.put("faces", faces)
            o.put("labels", JSONArray(a.labels))
            o.put("work", a.workTag.name)
            arr.put(o)
        }
        writeAtomic(analysisFile, arr.toString())
    }

    // ---------- 인물 이름 / 장소 이름 ----------

    data class Names(
        /** 얼굴 키 → 인물 이름 */
        val faceNames: Map<FaceKey, String>,
        /** 장소 키(반올림 좌표) → 사용자 장소 이름 */
        val placeNames: Map<String, String>,
        /** 장소 키 → 자동 이름(역지오코딩 캐시) */
        val geocodeCache: Map<String, String>,
    )

    fun loadNames(): Names {
        if (!namesFile.exists()) return Names(emptyMap(), emptyMap(), emptyMap())
        return try {
            val o = JSONObject(namesFile.readText())
            Names(
                faceNames = o.optJSONObject("faces").toStringMap(),
                placeNames = o.optJSONObject("places").toStringMap(),
                geocodeCache = o.optJSONObject("geocode").toStringMap(),
            )
        } catch (e: Exception) {
            Names(emptyMap(), emptyMap(), emptyMap())
        }
    }

    fun saveNames(names: Names) {
        val o = JSONObject()
        o.put("faces", JSONObject(names.faceNames))
        o.put("places", JSONObject(names.placeNames))
        o.put("geocode", JSONObject(names.geocodeCache))
        writeAtomic(namesFile, o.toString())
    }

    // ---------- 사진첩 기록 ----------

    fun loadAlbums(): List<AlbumRecord> {
        if (!albumsFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(albumsFile.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val e = o.getJSONObject("entries")
                AlbumRecord(
                    name = o.getString("name"),
                    relativePath = o.getString("path"),
                    createdAt = o.getLong("created"),
                    entries = e.keys().asSequence().associate { it.toLong() to e.getString(it) },
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveAlbums(albums: List<AlbumRecord>) {
        val arr = JSONArray()
        for (a in albums) {
            val o = JSONObject()
            o.put("name", a.name)
            o.put("path", a.relativePath)
            o.put("created", a.createdAt)
            val e = JSONObject()
            for ((id, path) in a.entries) e.put(id.toString(), path)
            o.put("entries", e)
            arr.put(o)
        }
        writeAtomic(albumsFile, arr.toString())
    }

    fun clearAnalysis() {
        analysisFile.delete()
        namesFile.delete()
    }

    private fun JSONObject?.toStringMap(): Map<String, String> {
        if (this == null) return emptyMap()
        return keys().asSequence().associateWith { getString(it) }
    }

    private fun writeAtomic(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file)
    }
}
