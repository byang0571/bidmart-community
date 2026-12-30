package com.byang.bidmart

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest

sealed interface AppRoute {
    data object Listings : AppRoute
    data class Detail(val id: Int) : AppRoute
    data class Intake(val editId: Int? = null) : AppRoute
    data object Matches : AppRoute
    data object Files : AppRoute
    data object Deletions : AppRoute
    data object Models : AppRoute
    data object About : AppRoute
    data object More : AppRoute
    data class Share(val listingId: Int) : AppRoute
}

data class ShareOptions(
    val allowDownload: Boolean = false,
    val hideCommissionAmount: Boolean = true,
    val hideRebateAmount: Boolean = true,
    val showRebateSide: Boolean = true,
    val expiresDays: Int = 7,
)

data class ExportedPdf(
    val filename: String,
    val savedLocation: String,
    val cachePath: String,
    val internal: Boolean,
)

enum class PdfExportStage { GENERATING, DOWNLOADING, SAVING }

/** Measured progress for both the external and internal PDF export paths. */
data class PdfExportProgress(
    val filename: String,
    val internal: Boolean,
    val stage: PdfExportStage = PdfExportStage.GENERATING,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val bytesPerSecond: Long = 0L,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toDouble() / totalBytes).coerceIn(0.0, 1.0).toFloat() else 0f
    val percent: Int get() = (fraction * 100f).toInt().coerceIn(0, 100)
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val api = ApiClient(application)

    var booting by mutableStateOf(true); private set
    var bootError by mutableStateOf<String?>(null); private set
    var user by mutableStateOf<User?>(null); private set
    var route by mutableStateOf<AppRoute>(AppRoute.Listings); private set
    private val history = mutableStateListOf<AppRoute>()
    val canGoBack: Boolean get() = history.isNotEmpty()
    var message by mutableStateOf<String?>(null); private set

    var loginBusy by mutableStateOf(false); private set
    var loginError by mutableStateOf<String?>(null); private set
    var logoutBusy by mutableStateOf(false); private set
    private val guidePrefs = application.getSharedPreferences("bidmart_guide", android.content.Context.MODE_PRIVATE)
    private val guideSeenKey = "intake_guide_v1_seen"
    var showOnboarding by mutableStateOf(false); private set

    // app update: a signed APK for native changes, or an allow-listed copy config for hot updates
    private val updatePrefs = application.getSharedPreferences("bidmart_app_update", android.content.Context.MODE_PRIVATE)
    var hotContent by mutableStateOf(loadHotContent()); private set
    var hotVersion by mutableIntStateOf(updatePrefs.getInt("hot_version", BUNDLED_HOT_VERSION)); private set
    var hotNotes by mutableStateOf(loadHotNotes()); private set
    var dismissedNoticeId by mutableStateOf(updatePrefs.getString("dismissed_notice_id", "") ?: ""); private set
    var updatePrompt by mutableStateOf<UpdatePrompt?>(null); private set
    var updateChecking by mutableStateOf(false); private set
    var updateDownloading by mutableStateOf(false); private set
    var updateDownloadProgress by mutableStateOf<UpdateDownloadProgress?>(null); private set
    private var skippedNativeCode = updatePrefs.getInt("skipped_native_code", 0)
    private var skippedHotVersion = updatePrefs.getInt("skipped_hot_version", 0)
    private var lastUpdateCheckAt = 0L

    // models
    var models by mutableStateOf<List<ModelItem>>(emptyList()); private set
    var directory by mutableStateOf<List<AccountOption>>(emptyList()); private set
    private var directoryLoading = false
    var modelsLoading by mutableStateOf(false); private set
    var modelsError by mutableStateOf<String?>(null); private set
    private var modelsLoaded = false
    var modelsVersion by mutableIntStateOf(0); private set

    // listings / dashboard
    var dashboard by mutableStateOf(Dashboard()); private set
    var listings by mutableStateOf<List<Listing>>(emptyList()); private set
    var facets by mutableStateOf(Facets()); private set
    var listingsLoading by mutableStateOf(false); private set
    var listingsLoaded by mutableStateOf(false); private set
    var listingsError by mutableStateOf<String?>(null); private set
    var filters by mutableStateOf(ListingFilters()); private set
    private var listingsSeq = 0

    // detail
    var detail by mutableStateOf<Listing?>(null); private set
    var detailLoading by mutableStateOf(false); private set
    var detailRefreshing by mutableStateOf(false); private set
    var detailError by mutableStateOf<String?>(null); private set
    var quotePanel by mutableStateOf(QuoteListState(pageSize = 1)); private set
    var quoteManager by mutableStateOf(QuoteListState(status = "all", pageSize = 5)); private set
    var quoteNotice by mutableStateOf<QuoteNotice?>(null); private set
    var quoteManagerOpenSignal by mutableIntStateOf(0); private set
    private var quotePanelSeq = 0
    private var quoteManagerSeq = 0

    // other lists
    var matches by mutableStateOf<List<MatchItem>>(emptyList()); private set
    var matchesLoading by mutableStateOf(false); private set
    var matchesLoaded by mutableStateOf(false); private set
    var matchesError by mutableStateOf<String?>(null); private set
    var files by mutableStateOf<List<FileItem>>(emptyList()); private set
    var filesLoading by mutableStateOf(false); private set
    var filesLoaded by mutableStateOf(false); private set
    var filesError by mutableStateOf<String?>(null); private set
    var deletions by mutableStateOf<List<DeletionItem>>(emptyList()); private set
    var deletionsLoading by mutableStateOf(false); private set
    var deletionsError by mutableStateOf<String?>(null); private set

    // intake
    var intakeText by mutableStateOf(""); private set
    var draft by mutableStateOf<Listing?>(null); private set
    var draftEpoch by mutableIntStateOf(0); private set
    var editingIntakeId by mutableStateOf<Int?>(null); private set
    var parsingIntake by mutableStateOf(false); private set
    var savingIntake by mutableStateOf(false); private set
    var intakeFiles by mutableStateOf<List<PickedFile>>(emptyList()); private set
    var configImageUri by mutableStateOf<Uri?>(null); private set
    var recognizingConfig by mutableStateOf(false); private set
    var draftLoading by mutableStateOf(false); private set

    // attachment / preview / share
    var uploading by mutableStateOf(false); private set
    var preview by mutableStateOf<PreviewState?>(null); private set
    var downloadingLabel by mutableStateOf<String?>(null); private set
    var exportedPdf by mutableStateOf<ExportedPdf?>(null); private set
    var pdfExportProgress by mutableStateOf<PdfExportProgress?>(null); private set
    var busyAction by mutableStateOf<String?>(null); private set

    init {
        viewModelScope.launch { boot() }
        viewModelScope.launch { checkAppUpdate(false) }
    }

    fun notify(text: String) { message = text }
    fun consumeMessage() { message = null }
    fun dismissBootError() { bootError = null }

    private fun loadHotContent(): HotContent = try {
        val raw = updatePrefs.getString("hot_content", null)
        if (raw.isNullOrBlank()) HotContent() else HotContent.fromJson(JSONObject(raw))
    } catch (_: Exception) { HotContent() }

    private fun loadHotNotes(): List<String> = try {
        val raw = updatePrefs.getString("hot_notes", null)
        if (raw.isNullOrBlank()) emptyList() else jsonStringList(JSONArray(raw))
    } catch (_: Exception) { emptyList() }

    val shouldShowHotNotice: Boolean
        get() = hotContent.noticeBody.isNotBlank() && hotContent.noticeId != dismissedNoticeId

    fun dismissHotNotice() {
        val id = hotContent.noticeId
        if (id.isNotBlank()) {
            dismissedNoticeId = id
            updatePrefs.edit().putString("dismissed_notice_id", id).apply()
        }
    }

    private fun <T> items(o: JSONObject, map: (JSONObject) -> T): List<T> {
        val a = o.arrOrNull("items") ?: return emptyList()
        val out = ArrayList<T>()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(map(it)) }
        return out
    }
    private fun friendly(e: Throwable): String = when (e) {
        is ApiException -> e.message ?: "请求失败"
        is UnauthorizedException -> e.message ?: "登录已失效，请重新登录"
        is IOException -> "网络异常，请检查网络连接后重试"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "操作失败，请稍后重试"
    }
    private fun handleFailure(e: Throwable, show: Boolean = true) {
        if (e is CancellationException) throw e
        if (e is UnauthorizedException) { expireSession(); return }
        if (show) message = friendly(e)
    }

    private fun expireSession() {
        api.clearSession()
        user = null
        loginBusy = false
        loginError = "登录已失效，请重新登录"
        showOnboarding = false
        resetWorkspace()
    }

    private fun resetWorkspace() {
        history.clear()
        route = AppRoute.Listings
        models = emptyList(); modelsLoaded = false; modelsError = null; modelsLoading = false
        directory = emptyList(); directoryLoading = false
        dashboard = Dashboard(); listings = emptyList(); facets = Facets()
        listingsLoaded = false; listingsLoading = false; listingsError = null; filters = ListingFilters()
        listingsSeq++
        detail = null; detailLoading = false; detailRefreshing = false; detailError = null
        quotePanelSeq++; quoteManagerSeq++
        quotePanel = QuoteListState(pageSize = 1); quoteManager = QuoteListState(status = "all", pageSize = 5)
        quoteNotice = null; quoteManagerOpenSignal = 0
        matches = emptyList(); matchesLoaded = false; matchesLoading = false; matchesError = null
        files = emptyList(); filesLoaded = false; filesLoading = false; filesError = null
        deletions = emptyList(); deletionsLoading = false; deletionsError = null
        clearIntake()
        intakeText = ""
        preview = null; uploading = false; downloadingLabel = null; busyAction = null
        exportedPdf = null; pdfExportProgress = null
    }

    private suspend fun boot() {
        try {
            val r = api.getJson("/api/auth/me")
            val u = r.objOrNull("user")
            if (u != null) {
                user = User.fromJson(u)
                afterLogin()
            } else {
                api.clearSession()
            }
            booting = false
        } catch (e: Throwable) {
            booting = false
            bootError = friendly(e)
        }
    }

    private suspend fun afterLogin() {
        booting = false
        route = AppRoute.Listings
        history.clear()
        loginError = null
        showOnboarding = !guidePrefs.getBoolean(guideSeenKey, false)
        loadModels()
        loadDashboard()
        loadListings()
    }

    fun completeOnboarding() {
        guidePrefs.edit().putBoolean(guideSeenKey, true).apply()
        showOnboarding = false
    }

    fun openOnboarding() {
        if (user != null) showOnboarding = true
    }

    // ------------------------------------------------------------------
    // app update: native package (with installer hand-off) + data-only hot copy
    // ------------------------------------------------------------------
    fun checkAppUpdate(manual: Boolean = false) {
        if (updateChecking) return
        val now = System.currentTimeMillis()
        if (!manual && (updatePrompt != null || now - lastUpdateCheckAt < 10 * 60 * 1000L)) return
        lastUpdateCheckAt = now
        viewModelScope.launch {
            updateChecking = true
            try {
                val r = api.getJson("/api/app/update")
                val native = parseNativeUpdate(r.objOrNull("native"))
                val hot = parseHotUpdate(r.objOrNull("hot"))
                if (native != null && native.notes.isNotEmpty()) {
                    updatePrefs.edit().putString("latest_native_notes", jsonStringArray(native.notes).toString()).apply()
                }
                val newNative = native?.takeIf {
                    it.versionCode > BuildConfig.VERSION_CODE && (manual || it.versionCode > skippedNativeCode)
                }
                val newHot = hot?.takeIf {
                    it.version > hotVersion && (manual || it.version > skippedHotVersion)
                }
                when {
                    newNative != null -> updatePrompt = nativePrompt(newNative, BuildConfig.VERSION_NAME)
                    newHot != null -> updatePrompt = hotPrompt(newHot)
                    manual -> {
                        val latestNotes = native?.notes?.takeIf { it.isNotEmpty() } ?: listOf("当前版本已是最新，没有待处理的更新。")
                        updatePrompt = UpdatePrompt(
                            kind = UPDATE_KIND_LATEST,
                            title = "已是最新版本",
                            subtitle = "BidMart v${BuildConfig.VERSION_NAME} · 内容版本 $hotVersion",
                            notes = latestNotes,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (manual) message = friendly(e)
            } finally {
                updateChecking = false
            }
        }
    }

    fun dismissUpdatePrompt() {
        if (updateDownloading) return
        val p = updatePrompt ?: return
        when (p.kind) {
            UPDATE_KIND_NATIVE -> p.native?.let {
                skippedNativeCode = it.versionCode
                updatePrefs.edit().putInt("skipped_native_code", it.versionCode).apply()
            }
            UPDATE_KIND_HOT -> p.hot?.let {
                skippedHotVersion = it.version
                updatePrefs.edit().putInt("skipped_hot_version", it.version).apply()
            }
        }
        updatePrompt = null
    }

    fun confirmUpdate() {
        val p = updatePrompt ?: return
        if (updateDownloading) return
        when (p.kind) {
            UPDATE_KIND_HOT -> p.hot?.let { applyHotUpdate(it) }
            UPDATE_KIND_NATIVE -> p.native?.let { downloadAndInstall(it) }
            else -> updatePrompt = null
        }
    }

    private fun applyHotUpdate(h: HotUpdate) {
        updatePrefs.edit()
            .putInt("hot_version", h.version)
            .putString("hot_content", h.content.toJson().toString())
            .putString("hot_notes", jsonStringArray(h.notes).toString())
            .putInt("skipped_hot_version", 0)
            .apply()
        hotVersion = h.version
        hotContent = h.content
        hotNotes = h.notes
        skippedHotVersion = 0
        updatePrompt = null
        message = "内容已更新，无需安装新版本"
    }

    private fun downloadAndInstall(info: NativeUpdate) {
        if (!info.url.startsWith("https://") || info.sha256.length != 64) {
            message = "更新包信息不完整，请稍后再试"
            return
        }
        viewModelScope.launch {
            updateDownloading = true
            updateDownloadProgress = UpdateDownloadProgress(totalBytes = info.size)
            val ctx = getApplication<Application>()
            val apk = FileStore.sharedCacheFile(ctx, "BidMart-update.apk")
            try {
                val downloaded = api.downloadFileWithProgress(info.url, apk, info.size) { done, total, speed ->
                    updateDownloadProgress = UpdateDownloadProgress(done, total, speed)
                }
                if (info.size > 0 && downloaded != info.size) throw ApiException("更新包大小校验失败")
                // Keep the bar at 100% while the local SHA-256 check runs; no spinner swap.
                updateDownloadProgress = UpdateDownloadProgress(
                    downloadedBytes = downloaded, totalBytes = info.size,
                    bytesPerSecond = updateDownloadProgress?.bytesPerSecond ?: 0L,
                    verifying = true,
                )
                val actual = MessageDigest.getInstance("SHA-256").digest(apk.readBytes())
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (actual != info.sha256) throw ApiException("更新包校验失败，请稍后再试")
                if (!ctx.packageManager.canRequestPackageInstalls()) {
                    message = "请允许 BidMart 安装应用，然后返回再点一次「下载并更新」"
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    return@launch
                }
                val install = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(FileStore.uriForShared(ctx, apk), "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(install)
                updatePrompt = null
                message = "更新包已下载，请在系统安装界面确认"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                updateDownloadProgress = null
                try { apk.delete() } catch (_: Exception) {}
                message = friendly(e)
            } finally {
                updateDownloading = false
                if (updatePrompt == null) updateDownloadProgress = null
            }
        }
    }

    fun login(username: String, password: String) {
        if (loginBusy) return
        if (username.isBlank() || password.isBlank()) { loginError = "请输入手机号和密码"; return }
        if (username.trim().length != 11 || username.any { !it.isDigit() }) { loginError = "请输入正确的 11 位手机号"; return }
        viewModelScope.launch {
            loginBusy = true
            loginError = null
            try {
                val r = api.postJson("/api/auth/login", JSONObject().put("phone", username.trim()).put("password", password))
                val u = r.objOrNull("user") ?: throw ApiException("登录返回异常")
                user = User.fromJson(u)
                filters = ListingFilters()
                afterLogin()
            } catch (e: UnauthorizedException) {
                loginError = "手机号或密码错误"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                loginError = friendly(e)
            } finally { loginBusy = false }
        }
    }

    fun logout() {
        if (logoutBusy) return
        viewModelScope.launch {
            logoutBusy = true
            try { api.postJson("/api/auth/logout") } catch (_: Exception) {}
            api.clearSession()
            user = null
            loginError = null
            showOnboarding = false
            resetWorkspace()
            logoutBusy = false
        }
    }

    fun changePassword(current: String, newPassword: String, onSuccess: (() -> Unit)? = null) {
        if (busyAction == "change_password") return
        viewModelScope.launch {
            busyAction = "change_password"
            try {
                api.postJson("/api/auth/change-password", JSONObject().apply {
                    put("current_password", current); put("new_password", newPassword); put("confirm_password", newPassword)
                })
                notify("登录密码已修改，下次登录请使用新密码")
                onSuccess?.invoke()
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }

    // ------------------------------------------------------------------
    // navigation
    // ------------------------------------------------------------------
    private fun push(r: AppRoute) { history.add(route); route = r }
    private fun refreshRoot(r: AppRoute) {
        when (r) {
            AppRoute.Listings -> { loadDashboard(); loadListings() }
            AppRoute.Matches -> loadMatches()
            AppRoute.Files -> loadFiles()
            AppRoute.Deletions -> loadDeletions()
            AppRoute.Models -> loadModels(showError = true)
            AppRoute.More -> loadDashboard()
            is AppRoute.Intake -> if (r.editId == null) { /* keep any in-progress new draft */ }
            else -> {}
        }
    }
    fun goRoot(r: AppRoute) {
        if (r is AppRoute.Intake && r.editId != null) return
        history.clear()
        route = r
        refreshRoot(r)
    }
    fun back(): Boolean {
        if (history.isEmpty()) return false
        route = history.removeAt(history.lastIndex)
        when (val r = route) {
            is AppRoute.Detail -> loadDetail(r.id)
            is AppRoute.Share -> loadDetail(r.listingId)
            is AppRoute.Intake -> if (r.editId != null) loadEditIntake(r.editId)
            else -> refreshRoot(r)
        }
        return true
    }
    fun openDetail(id: Int) { push(AppRoute.Detail(id)); loadDetail(id) }
    fun openShare(id: Int) { push(AppRoute.Share(id)); loadDetail(id) }
    fun openEditIntake(id: Int) {
        push(AppRoute.Intake(id))
        editingIntakeId = id
        draft = null
        draftLoading = true
        loadEditIntake(id)
    }
    fun openNewIntake() {
        history.clear()
        route = AppRoute.Intake(null)
        clearIntake()
        intakeText = ""
    }

    // ------------------------------------------------------------------
    // models
    // ------------------------------------------------------------------
    fun loadModels(showError: Boolean = false) {
        viewModelScope.launch {
            modelsLoading = true
            try {
                val r = api.getJson("/api/models")
                models = items(r) { ModelItem.fromJson(it) }
                modelsLoaded = true; modelsError = null
                modelsVersion++
            } catch (e: Throwable) {
                modelsError = friendly(e)
                handleFailure(e, showError)
            } finally { modelsLoading = false }
        }
    }
    private fun ensureModels() {
        if (!modelsLoaded && !modelsLoading) loadModels()
    }
    fun ensureDirectory(force: Boolean = false) {
        if (directoryLoading || (directory.isNotEmpty() && !force)) return
        directoryLoading = true
        viewModelScope.launch {
            try {
                val r = api.getJson("/api/directory/users")
                directory = AccountOption.list(r.arrOrNull("items"))
            } catch (e: Throwable) {
                directoryLoading = false
                handleFailure(e, show = false)
            } finally { directoryLoading = false }
        }
    }
    fun addModel(name: String, category: String, aliases: List<String>, unit: String, sortOrder: Int, onSuccess: ((ModelItem) -> Unit)? = null) {
        if (user?.role != "superadmin") { notify("仅超级管理员可修改 GPU 型号库"); return }
        viewModelScope.launch {
            busyAction = "model_add"
            try {
                val body = JSONObject().apply {
                    put("name", name); put("category", category); put("unit", unit); put("sort_order", sortOrder)
                    put("aliases", JSONArray().also { a -> aliases.forEach { a.put(it) } })
                }
                val r = api.postJson("/api/models", body)
                val m = r.objOrNull("item")?.let { ModelItem.fromJson(it) }
                notify("已添加型号：$name，录入与筛选立即可选")
                if (m != null) onSuccess?.invoke(m)
                loadModels()
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun updateModel(id: Int, category: String, aliases: List<String>, unit: String, sortOrder: Int, onSuccess: (() -> Unit)? = null) {
        if (user?.role != "superadmin") { notify("仅超级管理员可修改 GPU 型号库"); return }
        viewModelScope.launch {
            busyAction = "model_edit"
            try {
                val body = JSONObject().apply {
                    put("category", category); put("unit", unit); put("sort_order", sortOrder)
                    put("aliases", JSONArray().also { a -> aliases.forEach { a.put(it) } })
                }
                api.patchJson("/api/models/$id", body)
                notify("型号已更新")
                onSuccess?.invoke()
                loadModels()
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun setModelActive(id: Int, active: Boolean) {
        if (user?.role != "superadmin") { notify("仅超级管理员可修改 GPU 型号库"); return }
        viewModelScope.launch {
            try {
                api.patchJson("/api/models/$id", JSONObject().put("active", if (active) 1 else 0))
                notify(if (active) "型号已启用" else "型号已停用")
                loadModels()
            } catch (e: Throwable) { handleFailure(e) }
        }
    }

    // ------------------------------------------------------------------
    // dashboard / listings
    // ------------------------------------------------------------------
    fun loadDashboard() {
        viewModelScope.launch {
            try { dashboard = Dashboard.fromJson(api.getJson("/api/dashboard")) }
            catch (e: Throwable) { handleFailure(e) }
        }
    }
    fun loadListings() {
        val seq = ++listingsSeq
        val f = filters
        listingsLoading = true
        viewModelScope.launch {
            try {
                val query = linkedMapOf<String, String?>(
                    "q" to f.q, "direction" to f.direction,
                    "model" to f.models.joinToString(","), "currency" to f.currencies.joinToString(","),
                    "combo" to if (f.comboOnly) "1" else null,
                    "location" to f.location, "rebate" to f.rebate, "status" to f.status, "sort" to f.sort,
                )
                val r = api.getJson("/api/listings", query)
                if (seq == listingsSeq) {
                    listings = items(r) { Listing.fromJson(it) }
                    val fa = r.objOrNull("facets")
                    facets = Facets(
                        fa?.intValue("all") ?: 0, fa?.intValue("sell") ?: 0,
                        fa?.intValue("buy") ?: 0,
                    )
                    listingsLoaded = true; listingsError = null
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                if (seq == listingsSeq) listingsError = friendly(e)
                handleFailure(e)
            } finally { if (seq == listingsSeq) listingsLoading = false }
        }
    }
    fun applyFilters(f: ListingFilters) { filters = f; loadListings() }
    fun resetFilters() { filters = ListingFilters(); loadListings() }
    fun refreshListings() { loadDashboard(); loadListings() }

    // ------------------------------------------------------------------
    // detail
    // ------------------------------------------------------------------
    fun loadDetail(id: Int) {
        viewModelScope.launch {
            val firstLoad = detail?.id != id
            if (firstLoad) { detail = null; detailLoading = true; detailError = null } else detailRefreshing = true
            try {
                val r = api.getJson("/api/listings/$id")
                val obj = r.objOrNull("item") ?: throw ApiException("供需单返回异常")
                detail = Listing.fromJson(obj)
                detailError = null
                ensureModels()
            } catch (e: Throwable) {
                if (e is UnauthorizedException) { handleFailure(e); return@launch }
                if (firstLoad) detailError = friendly(e)
                handleFailure(e, show = !firstLoad)
            } finally {
                detailLoading = false; detailRefreshing = false
            }
        }
    }
    fun refreshDetail() { detail?.id?.let { loadDetail(it) } }

    private fun refreshAfterListingChange(id: Int) {
        loadDetail(id)
        loadDashboard()
        if (listingsLoaded) loadListings()
    }
    fun setStatus(id: Int, status: String) {
        viewModelScope.launch {
            try {
                api.patchJson("/api/listings/$id", JSONObject().put("status", status))
                notify("状态已更新为「${statusLabel(status)}」")
                refreshAfterListingChange(id)
            } catch (e: Throwable) { handleFailure(e) }
        }
    }
    fun deleteListing(id: Int) {
        viewModelScope.launch {
            busyAction = "delete_listing"
            try {
                api.deleteJson("/api/listings/$id")
                history.clear(); route = AppRoute.Listings
                detail = null
                notify("供需单已从盘面移除，等待管理员在删除管理页二次确认后彻底清除")
                loadDashboard(); loadListings()
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun loadDeletions() {
        if (deletionsLoading) return
        viewModelScope.launch {
            deletionsLoading = true; deletionsError = null
            try {
                val r = api.getJson("/api/admin/deletions")
                val a = r.arrOrNull("items")
                deletions = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { DeletionItem.fromJson(it) } }
            } catch (e: Throwable) { deletionsError = friendly(e); handleFailure(e, show = false) }
            finally { deletionsLoading = false }
        }
    }
    fun restoreDeletedListing(id: Int) {
        viewModelScope.launch {
            busyAction = "deletion_restore_$id"
            try {
                api.postJson("/api/admin/deletions/$id/restore")
                notify("已恢复显示")
                loadDeletions(); loadDashboard(); if (listingsLoaded) loadListings()
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun purgeDeletedListing(id: Int, confirm: String) {
        viewModelScope.launch {
            busyAction = "deletion_purge_$id"
            try {
                api.postJson("/api/admin/deletions/$id/purge", JSONObject().put("confirm", confirm))
                notify("供需单及全部关联数据已彻底删除，无法恢复")
                loadDeletions(); loadDashboard(); if (listingsLoaded) loadListings()
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun refreshAfterAttachment() { detail?.id?.let { loadDetail(it) } }

    // ------------------------------------------------------------------
    // intake
    // ------------------------------------------------------------------
    fun updateIntakeText(v: String) { intakeText = v }
    fun editDraft(transform: (Listing) -> Listing) { draft?.let { draft = transform(it) } }
    fun clearIntake() {
        draft = null; editingIntakeId = null; draftEpoch++
        intakeFiles = emptyList(); parsingIntake = false; savingIntake = false; draftLoading = false
        configImageUri = null; recognizingConfig = false
    }
    fun resetIntakeForNew() {
        clearIntake()
        intakeText = ""
    }
    fun addIntakeFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        val more = uris.filter { u -> intakeFiles.none { it.uri == u } }.map {
            PickedFile(it, FileStore.displayName(ctx, it), FileStore.displaySize(ctx, it))
        }
        intakeFiles = intakeFiles + more
    }
    fun removeIntakeFile(uri: Uri) { intakeFiles = intakeFiles.filter { it.uri != uri } }
    fun recognizeIntakeConfig(uri: Uri) {
        if (recognizingConfig) return
        viewModelScope.launch {
            recognizingConfig = true
            try {
                val r = api.recognizeConfigSheet(uri)
                val sheet = ConfigSheet.fromJson(r.objOrNull("config_sheet"))
                val d = draft ?: return@launch
                draft = d.copy(configSheet = sheet)
                configImageUri = uri
                notify("配置单识别完成：已识别配置 ${sheet.items.size} 行（含服务/配件行），请逐项核对并修改后再保存")
            } catch (e: Throwable) { handleFailure(e) }
            finally { recognizingConfig = false }
        }
    }

    fun parseIntake() {
        if (parsingIntake) return
        val text = intakeText.trim()
        if (text.isBlank()) { notify("请先粘贴原始消息"); return }
        ensureDirectory()
        viewModelScope.launch {
            parsingIntake = true
            try {
                val body = JSONObject().put("text", text)
                val r = api.postJson("/api/intake/parse", body)
                val parsedObj = r.objOrNull("parsed") ?: throw ApiException("解析返回异常")
                val parsed = Listing.fromJson(parsedObj)
                val keepStatus = draft?.status ?: "pending"
                val source = draft?.creatorName() ?: parsed.creatorName()
                draft = parsed.copy(
                    status = if (editingIntakeId != null) keepStatus else "pending",
                    source = source,
                    rawText = parsed.rawText.ifBlank { text },
                )
                ensureModels()
                draftEpoch++
                notify("识别完成，请检查字段后确认")
            } catch (e: Throwable) { handleFailure(e) }
            finally { parsingIntake = false }
        }
    }

    private fun loadEditIntake(id: Int) {
        viewModelScope.launch {
            draftLoading = true
            editingIntakeId = id
            ensureDirectory()
            try {
            val r = api.getJson("/api/listings/$id")
            val item = r.objOrNull("item")?.let { Listing.fromJson(it) } ?: throw ApiException("供需单不存在")
            draft = item.copy(warnings = emptyList())
            draftEpoch++
            intakeText = item.rawText
            intakeFiles = emptyList()
            ensureModels()
            } catch (e: Throwable) {
                handleFailure(e)
                if (route is AppRoute.Intake) back()
            } finally { draftLoading = false }
        }
    }

    fun saveIntake() {
        if (savingIntake) return
        val d = draft ?: run { notify("请先完成智能识别并确认字段"); return }
        if (d.direction == "buy" && d.canSplit && (d.splitMin == null || d.splitMin <= 0.0)) {
            notify("同意握手单时必须填写大于 0 的握手单数量")
            return
        }
        if (d.direction == "sell" && d.isFuturesSupply() && d.supplyCycle.isBlank()) {
            notify("期货供货单必须填写供货周期")
            return
        }
        if (d.isFuturesSupply() && d.supplyCycle.trim().length > 80) {
            notify("供货周期不能超过 80 个字符")
            return
        }
        viewModelScope.launch {
            savingIntake = true
            val editId = editingIntakeId
            val filesToUpload = intakeFiles.map { it.uri } + listOfNotNull(configImageUri)
            try {
                val payload = d.toPayload()
                if (editId == null) payload.put("_from_parse", true)
                val r = if (editId == null) api.postJson("/api/listings", payload)
                        else api.patchJson("/api/listings/$editId", payload)
                val obj = r.objOrNull("item") ?: throw ApiException("保存返回异常")
                val saved = Listing.fromJson(obj)
                val savedId = if (editId == null) saved.id else editId
                var warning: String? = null
                if (filesToUpload.isNotEmpty()) {
                    try { api.uploadAttachments(savedId, filesToUpload) }
                    catch (e: Throwable) {
                        if (e is CancellationException) throw e
                        if (e is UnauthorizedException) { handleFailure(e); return@launch }
                        warning = "供需单已保存，但附件上传失败：${friendly(e)}"
                    }
                }
                notify(warning ?: if (editId == null) "已生成 ${saved.code}" else "已保存修改")
                clearIntake(); intakeText = ""
                history.clear(); history.add(AppRoute.Listings)
                route = AppRoute.Detail(savedId)
                detail = null
                loadDetail(savedId); loadDashboard(); loadListings()
            } catch (e: Throwable) { handleFailure(e) }
            finally { savingIntake = false }
        }
    }

    // ------------------------------------------------------------------
    // matches / files
    // ------------------------------------------------------------------
    fun loadMatches() {
        viewModelScope.launch {
            matchesLoading = true
            try {
                val r = api.getJson("/api/matches")
                matches = items(r) { MatchItem.fromJson(it) }
                matchesLoaded = true; matchesError = null
            } catch (e: Throwable) { matchesError = friendly(e); handleFailure(e) }
            finally { matchesLoading = false }
        }
    }
    fun loadFiles() {
        viewModelScope.launch {
            filesLoading = true
            try {
                val r = api.getJson("/api/files")
                files = items(r) { FileItem.fromJson(it) }
                filesLoaded = true; filesError = null
            } catch (e: Throwable) { filesError = friendly(e); handleFailure(e) }
            finally { filesLoading = false }
        }
    }

    // ------------------------------------------------------------------
    // attachments / downloads / preview
    // ------------------------------------------------------------------
    private fun isAllowedFile(name: String, size: Long): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp" -> size <= 10L * 1024 * 1024 || size == 0L
            "mp4", "mov", "webm", "mkv" -> size <= 200L * 1024 * 1024 || size == 0L
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "zip", "txt", "csv" -> size <= 30L * 1024 * 1024 || size == 0L
            else -> false
        }
    }
    fun uploadAttachments(lid: Int, uris: List<Uri>) {
        if (uris.isEmpty() || uploading) return
        val ctx = getApplication<Application>()
        val picked = uris.map { PickedFile(it, FileStore.displayName(ctx, it), FileStore.displaySize(ctx, it)) }
        val bad = picked.firstOrNull { !isAllowedFile(it.name, it.size) }
        if (bad != null) { notify("不支持的文件类型或文件超过大小上限：${bad.name}"); return }
        viewModelScope.launch {
            uploading = true
            try {
                api.uploadAttachments(lid, uris)
                notify("已上传 ${uris.size} 个附件")
                loadDetail(lid)
            } catch (e: Throwable) { handleFailure(e) }
            finally { uploading = false }
        }
    }
    fun deleteAttachment(aid: Int, lid: Int) {
        viewModelScope.launch {
            try {
                api.deleteJson("/api/attachments/$aid")
                notify("附件已移除")
                loadDetail(lid)
            } catch (e: Throwable) { handleFailure(e) }
        }
    }
    fun updateAttachmentDescription(aid: Int, lid: Int, description: String) {
        viewModelScope.launch {
            try {
                api.patchJson("/api/attachments/$aid", JSONObject().put("description", description))
                notify(if (description.isBlank()) "附件说明已清空" else "附件说明已保存")
                loadDetail(lid)
            } catch (e: Throwable) { handleFailure(e) }
        }
    }
    private suspend fun runDownload(label: String, block: suspend () -> String) {
        if (downloadingLabel != null) return
        downloadingLabel = label
        try { notify("已保存到 " + block()) } catch (e: Throwable) { handleFailure(e) }
        finally { downloadingLabel = null }
    }
    fun downloadAttachment(a: Attachment) {
        val path = a.downloadUrl ?: if (a.canDownload) "/api/attachments/${a.id}/download" else null
        if (path == null) { notify("该附件不允许下载"); return }
        viewModelScope.launch { runDownload(a.filename) {
            FileStore.downloadToDevice(api, getApplication(), path, a.filename, a.mime)
        } }
    }
    fun downloadPdf(lid: Int, internal: Boolean) {
        if (downloadingLabel != null || pdfExportProgress != null) return
        val l = detail?.takeIf { it.id == lid }
        val code = l?.code ?: "BidMart"
        val suffix = if (internal) "内部完整版" else "对外脱敏版"
        val filename = "$code-$suffix.pdf"
        var progress = PdfExportProgress(filename, internal, PdfExportStage.GENERATING)
        pdfExportProgress = progress
        viewModelScope.launch {
            downloadingLabel = "PDF"
            try {
                val bytes = api.getBytesWithProgress("/api/listings/$lid/pdf?variant=${if (internal) "internal" else "external"}") { downloaded, total, speed ->
                    progress = progress.copy(
                        stage = PdfExportStage.DOWNLOADING, downloadedBytes = downloaded,
                        totalBytes = total, bytesPerSecond = speed,
                    )
                    pdfExportProgress = progress
                }
                progress = progress.copy(
                    stage = PdfExportStage.SAVING, downloadedBytes = bytes.size.toLong(),
                    totalBytes = if (progress.totalBytes > 0L) progress.totalBytes else bytes.size.toLong(),
                )
                pdfExportProgress = progress
                val saved = FileStore.saveBytesToDevice(getApplication(), bytes, filename, "application/pdf")
                val shared = FileStore.saveToSharedCache(getApplication(), filename, bytes)
                pdfExportProgress = null
                exportedPdf = ExportedPdf(filename, saved, shared.absolutePath, internal)
            } catch (e: Throwable) {
                handleFailure(e)
            } finally {
                downloadingLabel = null
                pdfExportProgress = null
            }
        }
    }

    fun dismissExportedPdf() { exportedPdf = null }

    fun openExportedPdf() {
        val p = exportedPdf ?: return
        try {
            FileStore.openExternally(getApplication(), File(p.cachePath), "application/pdf")
            exportedPdf = null
        } catch (e: Throwable) {
            notify(e.message?.takeIf { it.isNotBlank() } ?: "无法打开 PDF，请确认已安装 PDF 查看器")
        }
    }

    fun shareExportedPdfToWeChat() {
        val p = exportedPdf ?: return
        try {
            FileStore.sharePdfToWeChat(getApplication(), File(p.cachePath), p.filename)
            exportedPdf = null
        } catch (e: Throwable) {
            handleFailure(e)
        }
    }
    fun downloadZip(lid: Int) {
        val code = detail?.takeIf { it.id == lid }?.code ?: "BidMart"
        viewModelScope.launch { runDownload("ZIP") {
            val bytes = api.postBytes("/api/attachments/download-zip", JSONObject().put("listing_id", lid))
            FileStore.saveBytesToDevice(getApplication(), bytes, "BidMart-$code-附件.zip", "application/zip")
        } }
    }
    fun exportCsv() {
        viewModelScope.launch { runDownload("CSV") {
            val bytes = api.getBytes("/api/listings/export.csv")
            FileStore.saveBytesToDevice(getApplication(), bytes, "BidMart-供需列表.csv", "text/csv")
        } }
    }
    fun previewAttachment(a: Attachment) {
        val path = a.url ?: a.downloadUrl
        if (path == null) { notify("该附件不允许预览"); return }
        preview = PreviewState(a.filename, loading = true)
        viewModelScope.launch {
            try {
                if (a.isImage || a.isPdf || a.isVideo) {
                    val content: PreviewContent = if (a.isVideo) {
                        val file = FileStore.streamToSharedCache(api, getApplication(), a.filename.ifBlank { "video.mp4" }, path)
                        PreviewContent.Video(file.absolutePath)
                    } else {
                        val bytes = api.getBytes(path)
                        when {
                        a.isPdf -> {
                            val pages = FileStore.renderPdfPages(getApplication(), bytes)
                            if (pages.isEmpty()) throw ApiException("PDF 预览失败")
                            PreviewContent.Pdf(pages)
                        }
                        else -> {
                            val bmp = FileStore.decodeBitmap(bytes) ?: throw ApiException("图片预览失败")
                            PreviewContent.Image(bmp)
                        }
                        }
                    }
                    preview = PreviewState(a.filename, content = content)
                } else {
                    preview = null
                    FileStore.openAttachmentExternally(api, getApplication(), a)
                }
            } catch (e: Throwable) {
                if (e is UnauthorizedException) { preview = null; handleFailure(e) }
                else preview = PreviewState(a.filename, error = friendly(e))
            }
        }
    }
    fun closePreview() { preview = null }

    // ------------------------------------------------------------------
    // sharing
    // ------------------------------------------------------------------
    private suspend fun requestQuotePage(lid: Int, st: QuoteListState): QuoteListState {
        val q = URLEncoder.encode(st.query, "UTF-8")
        val r = api.getJson("/api/listings/$lid/quotes?q=$q&status=${st.status}&sort=${st.sort}&page=${st.page}&page_size=${st.pageSize}")
        val counts = QuoteCounts.fromJson(r.objOrNull("counts"))
        val filtered = QuoteCounts.fromJson(r.objOrNull("filtered_counts"))
        return st.copy(
            items = ShareInfo.list(r.arrOrNull("items")),
            total = r.intValue("total"), page = r.intValue("page", 1), pages = r.intValue("pages", 1),
            pageSize = r.intValue("page_size", st.pageSize), counts = counts, filteredCounts = filtered,
            loading = false, error = null,
        )
    }
    fun startQuotePanel(lid: Int) {
        quotePanelSeq++
        val seq = quotePanelSeq
        val base = QuoteListState(status = "all", page = 1, pageSize = 1, loading = true)
        quotePanel = base
        viewModelScope.launch {
            try {
                val res = requestQuotePage(lid, base)
                if (seq == quotePanelSeq) quotePanel = res
            } catch (e: Throwable) {
                if (seq == quotePanelSeq) quotePanel = quotePanel.copy(loading = false, error = friendly(e))
                handleFailure(e, show = false)
            }
        }
    }
    fun setQuotePanel(lid: Int, status: String? = null, query: String? = null, page: Int? = null) {
        val nextQuery = (query ?: quotePanel.query).take(80)
        val nextStatus = status ?: quotePanel.status
        val nextPage = when { status != null || query != null -> 1; page != null -> page; else -> quotePanel.page }
        val base = quotePanel.copy(status = nextStatus, query = nextQuery, page = nextPage, loading = true, error = null)
        quotePanelSeq++
        val seq = quotePanelSeq
        quotePanel = base
        viewModelScope.launch {
            try {
                val res = requestQuotePage(lid, base)
                if (seq == quotePanelSeq) quotePanel = res
            } catch (e: Throwable) {
                if (seq == quotePanelSeq) quotePanel = quotePanel.copy(loading = false, error = friendly(e))
                handleFailure(e, show = false)
            }
        }
    }
    fun startQuoteManager(lid: Int) {
        quoteManagerSeq++
        val seq = quoteManagerSeq
        val base = QuoteListState(status = "all", page = 1, pageSize = 5, sort = "newest", loading = true)
        quoteManager = base
        viewModelScope.launch {
            try {
                val res = requestQuotePage(lid, base)
                if (seq == quoteManagerSeq) quoteManager = res
            } catch (e: Throwable) {
                if (seq == quoteManagerSeq) quoteManager = quoteManager.copy(loading = false, error = friendly(e))
                handleFailure(e, show = false)
            }
        }
    }
    fun setQuoteManager(lid: Int, status: String? = null, query: String? = null, sort: String? = null,
                        page: Int? = null, pageSize: Int? = null) {
        val nextQuery = (query ?: quoteManager.query).take(80)
        val nextStatus = status ?: quoteManager.status
        val nextSort = sort ?: quoteManager.sort
        val nextSize = (pageSize ?: quoteManager.pageSize).coerceIn(1, 5)
        val nextPage = when {
            status != null || query != null || sort != null || pageSize != null -> 1
            page != null -> page
            else -> quoteManager.page
        }
        val base = quoteManager.copy(status = nextStatus, query = nextQuery, sort = nextSort, pageSize = nextSize, page = nextPage, loading = true, error = null)
        quoteManagerSeq++
        val seq = quoteManagerSeq
        quoteManager = base
        viewModelScope.launch {
            try {
                val res = requestQuotePage(lid, base)
                if (seq == quoteManagerSeq) quoteManager = res
            } catch (e: Throwable) {
                if (seq == quoteManagerSeq) quoteManager = quoteManager.copy(loading = false, error = friendly(e))
                handleFailure(e, show = false)
            }
        }
    }
    fun consumeQuoteManagerOpenSignal() { quoteManagerOpenSignal = 0 }
    fun clearQuoteNotice() { quoteNotice = null }
    fun createQuote(lid: Int, buyerLabel: String, extraCommissions: List<Money>, capOverMode: String, allowDownload: Boolean, expiresDays: Int) {
        viewModelScope.launch {
            busyAction = "quote_create"
            try {
                val body = JSONObject().apply {
                    put("buyer_label", buyerLabel.trim())
                    put("allow_download", allowDownload)
                    put("expires_days", expiresDays)
                    put("extra_commission_money", JSONArray().also { arr ->
                        extraCommissions.filter { it.amount > 0.0 }.forEach { m -> arr.put(m.toJson()) }
                    })
                    put("cap_over_mode", capOverMode)
                }
                val r = api.postJson("/api/listings/$lid/quotes", body)
                val created = r.objOrNull("share")?.let { ShareInfo.fromJson(it) }
                quoteNotice = QuoteNotice(
                    id = created?.id ?: 0,
                    buyer = created?.buyerLabel?.ifBlank { buyerLabel.trim() } ?: buyerLabel.trim(),
                    creator = created?.sharerName?.ifBlank { user?.displayName.orEmpty() } ?: user?.displayName.orEmpty(),
                )
                notify("客户报价已生成；已自动打开完整报价管理")
                loadDetail(lid)
                startQuotePanel(lid)
                startQuoteManager(lid)
                quoteManagerOpenSignal++
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun updateQuote(lid: Int, qid: Int, allowDownload: Boolean? = null, revoked: Boolean? = null, expiresDays: Int? = null, buyerLabel: String? = null) {
        viewModelScope.launch {
            busyAction = "quote_update"
            try {
                val body = JSONObject()
                if (allowDownload != null) body.put("allow_download", allowDownload)
                if (revoked != null) body.put("revoked", revoked)
                if (expiresDays != null) body.put("expires_days", expiresDays)
                if (buyerLabel != null) body.put("buyer_label", buyerLabel.trim())
                api.patchJson("/api/quotes/$qid", body)
                notify(if (revoked == true) "报价已撤销，H5 立即失效" else if (allowDownload != null) "附件预览/下载设置已更新" else "报价设置已保存")
                loadDetail(lid)
                startQuotePanel(lid)
                startQuoteManager(lid)
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun downloadQuotePdf(lid: Int, q: ShareInfo) {
        if (downloadingLabel != null || pdfExportProgress != null) return
        val l = detail?.takeIf { it.id == lid }
        val filename = "${l?.code ?: "BidMart"}-客户报价-${q.traceCode.ifBlank { q.id.toString() }}.pdf"
        var progress = PdfExportProgress(filename, false, PdfExportStage.GENERATING)
        pdfExportProgress = progress
        viewModelScope.launch {
            downloadingLabel = "PDF"
            try {
                val bytes = api.getBytesWithProgress("/api/quotes/${q.id}/pdf") { downloaded, total, speed ->
                    progress = progress.copy(
                        stage = PdfExportStage.DOWNLOADING, downloadedBytes = downloaded,
                        totalBytes = total, bytesPerSecond = speed,
                    )
                    pdfExportProgress = progress
                }
                progress = progress.copy(
                    stage = PdfExportStage.SAVING, downloadedBytes = bytes.size.toLong(),
                    totalBytes = if (progress.totalBytes > 0L) progress.totalBytes else bytes.size.toLong(),
                )
                pdfExportProgress = progress
                val saved = FileStore.saveBytesToDevice(getApplication(), bytes, filename, "application/pdf")
                val shared = FileStore.saveToSharedCache(getApplication(), filename, bytes)
                pdfExportProgress = null
                exportedPdf = ExportedPdf(filename, saved, shared.absolutePath, false)
            } catch (e: Throwable) {
                handleFailure(e)
            } finally {
                downloadingLabel = null
                pdfExportProgress = null
            }
        }
    }
    fun shareQuoteText(q: ShareInfo) {
        if (!q.active) { notify("该报价链接已失效"); return }
        FileStore.shareText(getApplication(), shareUrl(q), "分享 BidMart 客户报价")
    }
    fun openQuoteH5(q: ShareInfo) {
        if (!q.active) { notify("该报价链接已失效"); return }
        try {
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(shareUrl(q)))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(i)
        } catch (_: Exception) { notify("未找到浏览器，无法打开 H5") }
    }
    fun shareQuoteQr(q: ShareInfo) {
        if (!q.active) { notify("该报价链接已失效"); return }
        viewModelScope.launch {
            try {
                val bytes = api.getBytes("/api/share/${q.token}/qr.png")
                val file = FileStore.prepareSharedImage(getApplication(), "BidMart-${q.token}-QR.png", bytes)
                FileStore.shareImage(getApplication(), file, shareUrl(q))
            } catch (e: Throwable) { handleFailure(e) }
        }
    }
    fun saveShare(lid: Int, options: ShareOptions) {
        viewModelScope.launch {
            busyAction = "share_save"
            try {
                val b = JSONObject().apply {
                    put("allow_download", options.allowDownload)
                    put("hide_commission_amount", options.hideCommissionAmount)
                    put("hide_rebate_amount", options.hideRebateAmount)
                    put("show_rebate_side", options.showRebateSide)
                    put("expires_days", options.expiresDays); put("revoked", false)
                }
                val r = api.postJson("/api/listings/$lid/share", b)
                val sh = r.objOrNull("share")?.let { ShareInfo.fromJson(it) }
                if (sh != null && detail?.id == lid) detail = detail?.copy(share = sh)
                notify("分享设置已保存，链接已就绪")
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun setShareRevoked(lid: Int, revoked: Boolean) {
        viewModelScope.launch {
            busyAction = "share_revoke"
            try {
                val r = api.postJson("/api/listings/$lid/share", JSONObject().put("revoked", revoked))
                val sh = r.objOrNull("share")?.let { ShareInfo.fromJson(it) }
                if (sh != null && detail?.id == lid) detail = detail?.copy(share = sh)
                notify(if (revoked) "分享链接已撤销" else "分享链接已重新启用")
            } catch (e: Throwable) { handleFailure(e) }
            finally { busyAction = null }
        }
    }
    fun shareQrFile(lid: Int) {
        val sh = detail?.takeIf { it.id == lid }?.share ?: return
        if (sh.revoked) { notify("请先启用分享链接"); return }
        viewModelScope.launch {
            try {
                val bytes = api.getBytes("/api/listings/$lid/share/qr.png")
                val file = FileStore.prepareSharedImage(getApplication(), "BidMart-${sh.token}-QR.png", bytes)
                FileStore.shareImage(getApplication(), file, shareUrl(sh))
            } catch (e: Throwable) { handleFailure(e) }
        }
    }
    fun shareLinkText(lid: Int) {
        val sh = detail?.takeIf { it.id == lid }?.share ?: return
        if (sh.revoked) { notify("该分享链接已撤销"); return }
        FileStore.shareText(getApplication(), shareUrl(sh), "分享 BidMart 供需单")
    }
    fun openH5(lid: Int) {
        val sh = detail?.takeIf { it.id == lid }?.share ?: return
        if (sh.revoked) { notify("该分享链接已撤销"); return }
        try {
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(shareUrl(sh)))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(i)
        } catch (_: Exception) { notify("未找到浏览器，无法打开 H5") }
    }
    fun shareUrl(share: ShareInfo): String = if (share.url.startsWith("http")) share.url else ApiClient.BASE_URL + share.url

    fun appCacheDir(): File = getApplication<Application>().cacheDir
}
