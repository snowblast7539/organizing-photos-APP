package com.organizingphotos.app.ui

import android.app.Application
import android.content.IntentSender
import android.location.Geocoder
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.organizingphotos.app.analysis.Clustering
import com.organizingphotos.app.analysis.FaceEmbedder
import com.organizingphotos.app.analysis.PhotoAnalyzer
import com.organizingphotos.app.data.AlbumRecord
import com.organizingphotos.app.data.LocalStore
import com.organizingphotos.app.data.PersonGroup
import com.organizingphotos.app.data.Photo
import com.organizingphotos.app.data.PhotoAnalysis
import com.organizingphotos.app.data.PhotoRepository
import com.organizingphotos.app.data.PlaceGroup
import com.organizingphotos.app.data.Updater
import com.organizingphotos.app.data.photoId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.random.Random

/** 사진첩 만들기 미리보기에 넘기는 내용 */
data class AlbumDraft(val suggestedName: String, val photoIds: List<Long>)

data class Progress(val done: Int, val total: Int)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Updater.Release) : UpdateState
    data class Downloading(val release: Updater.Release, val progress: Float) : UpdateState
    data class ReadyToInstall(val release: Updater.Release, val apk: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val resolver = app.contentResolver
    val repo = PhotoRepository(resolver)
    private val store = LocalStore(app)
    private val analyzer = PhotoAnalyzer(resolver, repo)
    private val updater = Updater(app)

    private val _photos = MutableStateFlow<List<Photo>>(emptyList())
    val photos: StateFlow<List<Photo>> = _photos.asStateFlow()

    private val _analyses = MutableStateFlow<Map<Long, PhotoAnalysis>>(emptyMap())
    val analyses: StateFlow<Map<Long, PhotoAnalysis>> = _analyses.asStateFlow()

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private val _names = MutableStateFlow(store.loadNames())

    private val _albums = MutableStateFlow(store.loadAlbums())
    val albums: StateFlow<List<AlbumRecord>> = _albums.asStateFlow()

    /** 인물 묶기 기준: 0(느슨) ~ 1(엄격) */
    private val _strictness = MutableStateFlow(0.5f)
    val strictness: StateFlow<Float> = _strictness.asStateFlow()

    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update.asStateFlow()

    val photoById: StateFlow<Map<Long, Photo>> = _photos
        .mapLatest { list -> list.associateBy { it.id } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val people: StateFlow<List<PersonGroup>> =
        combine(_analyses.debounce(300), _names, _strictness) { a, n, s -> Triple(a, n, s) }
            .mapLatest { (a, n, s) ->
                Clustering.clusterPeople(a.values, n.faceNames, thresholdFor(a.values, s))
            }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val places: StateFlow<List<PlaceGroup>> =
        combine(_photos, _analyses.debounce(300), _names) { p, a, n ->
            Clustering.clusterPlaces(p, a, n.placeNames, n.geocodeCache)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var analysisJob: Job? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        viewModelScope.launch {
            _analyses.value = withContext(Dispatchers.IO) { store.loadAnalyses() }
            refreshPhotos()
            runAnalysis()
        }
        viewModelScope.launch {
            places.collect { geocodeMissing(it) }
        }
        checkForUpdate(silent = true)
    }

    suspend fun refreshPhotos() {
        _photos.value = withContext(Dispatchers.IO) { repo.loadPhotos() }
    }

    /** 새 사진·바뀐 사진만 분석한다(최신 사진부터). 결과는 기기 안에만 저장. */
    private fun runAnalysis() {
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch(Dispatchers.Default) {
            val current = _analyses.value
            val todo = _photos.value.filter { p ->
                current[p.id]?.dateModified != p.dateModified
            }
            if (todo.isEmpty()) return@launch
            _progress.value = Progress(0, todo.size)
            val buffer = HashMap(current)
            todo.forEachIndexed { i, p ->
                val result = try { analyzer.analyze(p) } catch (e: Exception) { null }
                if (result != null) buffer[p.id] = result
                if ((i + 1) % 20 == 0 || i == todo.lastIndex) {
                    _analyses.value = HashMap(buffer)
                    _progress.value = Progress(i + 1, todo.size)
                }
                if ((i + 1) % 100 == 0) withContext(Dispatchers.IO) { store.saveAnalyses(buffer.values) }
            }
            // 기기에서 사라진 사진의 분석 결과는 지운다
            val alive = _photos.value.mapTo(HashSet()) { it.id }
            buffer.keys.retainAll(alive)
            _analyses.value = HashMap(buffer)
            withContext(Dispatchers.IO) { store.saveAnalyses(buffer.values) }
            _progress.value = null
        }
    }

    /**
     * 얼굴 특징 간 유사도 분포에서 기준값을 정한다. 간이 얼굴 특징은 값의 범위가 사진마다 달라서
     * 고정값 대신 "무작위 얼굴 두 개가 이 정도로 비슷할 확률" 기준으로 자른다.
     */
    private fun thresholdFor(analyses: Collection<PhotoAnalysis>, strictness: Float): Float {
        val vecs = analyses.flatMap { it.faces }
        if (vecs.size < 2) return 1f
        val rnd = Random(42)
        val sims = FloatArray(minOf(4000, vecs.size * (vecs.size - 1) / 2)) {
            var a: Int
            var b: Int
            do { a = rnd.nextInt(vecs.size); b = rnd.nextInt(vecs.size) } while (a == b)
            FaceEmbedder.similarity(vecs[a], vecs[b])
        }
        sims.sort()
        val q = 0.90f + 0.095f * strictness // 90% ~ 99.5% 지점
        return sims[((sims.size - 1) * q).toInt()]
    }

    fun setStrictness(v: Float) { _strictness.value = v }

    // ---------- 인물 ----------

    fun renamePerson(group: PersonGroup, name: String) = mergePeople(listOf(group), name)

    /** 여러 인물 묶음에 같은 이름을 붙인다 = 하나로 합친다. */
    fun mergePeople(groups: List<PersonGroup>, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _names.update { n ->
            val faces = n.faceNames.toMutableMap()
            for (g in groups) for (k in g.faceKeys) faces[k] = clean
            n.copy(faceNames = faces)
        }
        saveNames()
    }

    /** 잘못 묶인 사진을 이 인물에서 뺀다. */
    fun removeFromPerson(group: PersonGroup, photoId: Long) {
        _names.update { n ->
            val faces = n.faceNames.toMutableMap()
            for (k in group.faceKeys) if (k.photoId() == photoId) faces[k] = Clustering.EXCLUDED
            n.copy(faceNames = faces)
        }
        saveNames()
    }

    // ---------- 장소 ----------

    fun renamePlace(group: PlaceGroup, name: String) {
        val clean = name.trim()
        _names.update { n ->
            val places = n.placeNames.toMutableMap()
            // 이미 합쳐진 장소면 원래 장소 키들을 찾아 모두 바꾼다
            val keys = if (group.key.startsWith("name:")) {
                places.filterValues { it == group.userName }.keys
            } else setOf(group.key)
            for (k in keys) if (clean.isEmpty()) places.remove(k) else places[k] = clean
            n.copy(placeNames = places)
        }
        saveNames()
    }

    fun mergePlaces(groups: List<PlaceGroup>, name: String) {
        for (g in groups) renamePlace(g, name)
    }

    private suspend fun geocodeMissing(groups: List<PlaceGroup>) {
        if (!Geocoder.isPresent()) return
        val missing = groups.filter { it.autoName == null && !it.key.startsWith("name:") }.take(30)
        if (missing.isEmpty()) return
        val found = withContext(Dispatchers.IO) {
            val geocoder = Geocoder(getApplication(), Locale.KOREA)
            missing.mapNotNull { g ->
                try {
                    @Suppress("DEPRECATION")
                    val addr = geocoder.getFromLocation(g.lat, g.lng, 1)?.firstOrNull() ?: return@mapNotNull null
                    val big = addr.locality ?: addr.subAdminArea ?: addr.adminArea
                    val small = addr.subLocality ?: addr.thoroughfare
                    val name = listOfNotNull(big, small).distinct().joinToString(" ")
                        .ifBlank { addr.countryName ?: return@mapNotNull null }
                    g.key to name
                } catch (e: Exception) {
                    null
                }
            }.toMap()
        }
        if (found.isEmpty()) return
        _names.update { it.copy(geocodeCache = it.geocodeCache + found) }
        saveNames()
    }

    private fun saveNames() {
        val snapshot = _names.value
        viewModelScope.launch(Dispatchers.IO) { store.saveNames(snapshot) }
    }

    // ---------- 사진첩 ----------

    /** 이미 앱이 만든 다른 사진첩에 들어 있는 사진 → 사진첩 이름 */
    fun albumOf(photoId: Long): AlbumRecord? = _albums.value.firstOrNull { photoId in it.entries }

    fun sanitizeAlbumName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().take(40)

    fun albumNameTaken(name: String): Boolean = _albums.value.any { it.name == name }

    /** 다른 앱이 찍은 사진을 옮기기 위한 시스템 확인 창(한 번에 여러 장). */
    fun writeRequest(photoIds: Collection<Long>): IntentSender =
        MediaStore.createWriteRequest(resolver, photoIds.map { repo.uriOf(it) }).intentSender

    fun trashRequest(photoIds: Collection<Long>): IntentSender =
        MediaStore.createTrashRequest(resolver, photoIds.map { repo.uriOf(it) }, true).intentSender

    /** 사용자 확인 후 실제로 옮긴다. @return 옮긴 장수 */
    suspend fun createAlbum(name: String, photoIds: List<Long>): Int {
        val path = "Pictures/$name/"
        val byId = photoById.value
        val photos = photoIds.mapNotNull { byId[it] }.filter { it.relativePath != path }
        // 원래 경로: 다른 사진첩에서 옮겨오는 사진이면 그 사진첩이 기억하던 처음 경로를 이어받는다
        val originals = photos.associate { p -> p.id to (albumOf(p.id)?.entries?.get(p.id) ?: p.relativePath) }
        val moved = withContext(Dispatchers.IO) { repo.moveTo(photos, path) }
        val movedSet = moved.toSet()
        _albums.update { list ->
            val updated = list.map { a -> a.copy(entries = a.entries - movedSet) }
            val existing = updated.firstOrNull { it.name == name }
            val entries = moved.associateWith { originals.getValue(it) }
            if (existing != null) {
                updated.map { if (it.name == name) it.copy(entries = it.entries + entries) else it }
            } else {
                updated + AlbumRecord(name, path, System.currentTimeMillis(), entries)
            }
        }
        withContext(Dispatchers.IO) { store.saveAlbums(_albums.value) }
        refreshPhotos()
        return moved.size
    }

    /** 사진첩 삭제: 사진은 원래 폴더로 되돌린다. */
    suspend fun deleteAlbumRestore(album: AlbumRecord): Int {
        val count = withContext(Dispatchers.IO) { repo.moveBack(album.entries) }
        removeAlbumRecord(album)
        refreshPhotos()
        return count
    }

    /** 사진까지 휴지통으로 보낸 뒤 기록만 지운다(휴지통 처리는 시스템 확인 창이 한다). */
    suspend fun forgetAlbum(album: AlbumRecord) {
        removeAlbumRecord(album)
        refreshPhotos()
    }

    private suspend fun removeAlbumRecord(album: AlbumRecord) {
        _albums.update { list -> list.filterNot { it.name == album.name } }
        withContext(Dispatchers.IO) { store.saveAlbums(_albums.value) }
    }

    // ---------- 업데이트 ----------

    fun checkForUpdate(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _update.value = UpdateState.Checking
            _update.value = try {
                val r = withContext(Dispatchers.IO) { updater.checkLatest() }
                if (r != null) UpdateState.Available(r) else if (silent) UpdateState.Idle else UpdateState.UpToDate
            } catch (e: Exception) {
                if (silent) UpdateState.Idle else UpdateState.Failed(e.message ?: "인터넷 연결을 확인해 주세요")
            }
        }
    }

    fun downloadUpdate(release: Updater.Release) {
        viewModelScope.launch {
            _update.value = UpdateState.Downloading(release, 0f)
            _update.value = try {
                val apk = withContext(Dispatchers.IO) {
                    updater.download(release) { p -> _update.value = UpdateState.Downloading(release, p) }
                }
                UpdateState.ReadyToInstall(release, apk)
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: "다운로드 실패")
            }
        }
    }

    /** @return 설치 화면을 열었으면 true, 설치 허용 설정이 먼저 필요하면 false */
    fun installUpdate(apk: File): Boolean {
        if (!updater.canInstall()) {
            updater.openInstallPermissionSettings()
            return false
        }
        updater.install(apk)
        return true
    }

    fun dismissUpdate() { _update.value = UpdateState.Idle }

    fun resetAnalysis() {
        viewModelScope.launch {
            analysisJob?.cancel()
            withContext(Dispatchers.IO) { store.clearAnalysis() }
            _names.value = store.loadNames()
            _analyses.value = emptyMap()
            refreshPhotos()
            runAnalysis()
        }
    }

    fun rescan() {
        viewModelScope.launch {
            refreshPhotos()
            runAnalysis()
        }
    }

    override fun onCleared() {
        analyzer.close()
    }
}
