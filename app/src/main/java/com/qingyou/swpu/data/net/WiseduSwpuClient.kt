package com.qingyou.swpu.data.net

import com.qingyou.swpu.data.model.BuildingOption
import com.qingyou.swpu.data.model.CampusOption
import com.qingyou.swpu.data.model.Course
import com.qingyou.swpu.data.model.EmptyClassroom
import com.qingyou.swpu.data.model.EmptyClassroomQuery
import com.qingyou.swpu.data.model.ExamRecord
import com.qingyou.swpu.data.model.floorSortKey
import com.qingyou.swpu.data.model.inferFloorFromRoom
import com.qingyou.swpu.data.model.GradeRecord
import com.qingyou.swpu.data.model.OfficialGpa
import com.qingyou.swpu.data.model.ScheduleResult
import com.qingyou.swpu.data.model.Semester
import com.qingyou.swpu.data.model.WeekDates
import com.qingyou.swpu.data.model.parseWeeks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * 西南石油大学金智教育（Wisedu EMAP）教务客户端。
 *
 * 目标地址：`https://deanservices.swpu.edu.cn`
 *
 * 关键协议细节（实测验证）：
 * 1. 未登录或部分重定向会跳往 `http://deanservices.swpu.edu.cn`（80 端口断连超时），
 *    因此通过拦截器将所有 `http://deanservices.swpu.edu.cn` 请求与跳转 `Location` 强制升级为 HTTPS。
 * 2. 访问子应用接口（`wdkb` 课表、`cjcx` 成绩）前需先访问对应 `*default/index.do` 初始化 `_WEU` Cookie。
 * 3. 会话过期或返回登录 HTML 时抛出 `EduException(..., sessionExpired = true)` 交由 UI 引导重新登录。
 */
class WiseduSwpuClient(
    private val cookieStore: SessionCookieStore,
    private val semesterCache: SemesterCache? = null,
) : EduClient {

    override val baseUrl: String = DEFAULT_BASE_URL

    private val sessionLock = Any()
    private val initializedSubApps: MutableSet<String> =
        java.util.Collections.synchronizedSet(mutableSetOf())

    /** 确保请求始终走 HTTPS，并在网络层把服务端返回的 http:// 跳转改写为 https://（避免被系统明文限制或 80 端口超时拦截）。 */
    private val httpsRequestInterceptor = Interceptor { chain ->
        var req = chain.request()
        if (req.url.host == DEFAULT_HOST && req.url.scheme == "http") {
            req = req.newBuilder()
                .url(req.url.newBuilder().scheme("https").build())
                .build()
        }
        val withHeaders = req.newBuilder()
            .header("User-Agent", BROWSER_UA)
            .header("Referer", "$DEFAULT_BASE_URL/jwapp/sys/homeapp/home/index.html")
            .build()
        chain.proceed(withHeaders)
    }

    private val httpsLocationNetworkInterceptor = Interceptor { chain ->
        val resp = chain.proceed(chain.request())
        val location = resp.header("Location")
        if (location != null && location.startsWith("http://$DEFAULT_HOST")) {
            resp.newBuilder()
                .header("Location", "https://" + location.removePrefix("http://"))
                .build()
        } else {
            resp
        }
    }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieStore)
        .addInterceptor(httpsRequestInterceptor)
        .addNetworkInterceptor(httpsLocationNetworkInterceptor)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    override suspend fun checkSession(): Boolean = verifySession() == null

    override suspend fun verifySession(): String? = withContext(Dispatchers.IO) {
        if (!cookieStore.hasSession(DEFAULT_HOST)) {
            return@withContext "未读取到教务平台会话 Cookie，请先完成登录"
        }
        synchronized(sessionLock) {
            initializedSubApps.clear()
            when (probePortal()) {
                PortalStatus.Active -> null
                PortalStatus.Expired -> "教务会话已过期，请重新登录"
                PortalStatus.Unknown -> "暂时无法校验教务会话，请检查网络或稍后重试"
            }
        }
    }

    private fun probePortal(): PortalStatus =
        portalStatus(probe(CURRENT_USER) { it.optJSONObject("datas") != null }) {
            probe(TERMS) { it.optJSONArray("datas") != null }
        }

    private fun probe(path: String, valid: (JSONObject) -> Boolean): PortalStatus = try {
        val json = parseJsonOrThrowExpired(requestRaw(baseUrl + path))
        if (isApiSuccess(json) && valid(json)) PortalStatus.Active else PortalStatus.Unknown
    } catch (_: LoginRequired) {
        PortalStatus.Expired
    } catch (_: Exception) {
        PortalStatus.Unknown
    }

    // 后台只读一次，不跟随登录跳转，不让维护页面回写匿名 Cookie。
    private val heartbeat by lazy {
        http.newBuilder().cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .followRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(15, TimeUnit.SECONDS).build()
    }

    internal fun checkInBackground(): PortalStatus {
        val url = Request.Builder().url(baseUrl + CURRENT_USER).build().url
        val cookies = cookieStore.loadForRequest(url)
        if (cookies.isEmpty()) return PortalStatus.Expired
        val request = Request.Builder().url(url)
            .header("Cookie", cookies.joinToString("; ") { "${it.name}=${it.value}" }).build()
        return try {
            heartbeat.newCall(request).execute().use { response ->
                val location = response.header("Location").orEmpty()
                when {
                    response.code == 401 || location.contains("jwauthapp/login") -> PortalStatus.Expired
                    !response.isSuccessful -> PortalStatus.Unknown
                    else -> {
                        val json = parseJsonOrThrowExpired(response.body.string())
                        if (isApiSuccess(json) && json.optJSONObject("datas") != null)
                            PortalStatus.Active else PortalStatus.Unknown
                    }
                }
            }
        } catch (_: LoginRequired) {
            PortalStatus.Expired
        } catch (_: Exception) {
            PortalStatus.Unknown
        }
    }

    override suspend fun fetchSemesters(): List<Semester> = withContext(Dispatchers.IO) {
        val json = getJson("/jwapp/sys/homeapp/api/home/kb/xnxq.do")
        ensureApiSuccess(json, "未获取到学期列表")
        val arr = json.optJSONArray("datas") ?: JSONArray()
        val parsed = mutableListOf<Semester>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val code = item.optString("itemCode", "")
            val sem = Semester.fromWiseduCode(code) ?: continue
            if (sem.isStandard) parsed.add(sem)
        }
        val sorted = sortSemesters(parsed)
        if (sorted.isNotEmpty()) {
            runCatching { semesterCache?.saveValidSemesters(sorted) }
            return@withContext sorted
        }
        semesterCache?.loadValidSemesters()?.takeIf { it.isNotEmpty() } ?: emptyList()
    }

    override suspend fun fetchCurrentSemester(): Semester? = withContext(Dispatchers.IO) {
        val json = getJson("/jwapp/sys/homeapp/api/home/currentUser.do")
        if (isApiSuccess(json)) {
            val code = json.optJSONObject("datas")
                ?.optJSONObject("welcomeInfo")
                ?.optString("xnxqdm", "")
                .orEmpty()
            Semester.fromWiseduCode(code)?.let { return@withContext it }
        }
        val xnxq = getJson("/jwapp/sys/homeapp/api/home/kb/xnxq.do")
        val arr = xnxq.optJSONArray("datas") ?: return@withContext null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("selected", false)) {
                Semester.fromWiseduCode(o.optString("itemCode", ""))?.let { return@withContext it }
            }
        }
        null
    }

    override suspend fun fetchWeekDates(semester: Semester): WeekDates? = withContext(Dispatchers.IO) {
        val json = getJson("/jwapp/sys/homeapp/api/home/getTermWeeks.do?termCode=${semester.wiseduCode}")
        if (!isApiSuccess(json)) return@withContext null
        val arr = json.optJSONArray("datas") ?: return@withContext null
        if (arr.length() == 0) return@withContext null

        var week1Obj: JSONObject? = null
        var maxWeek = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sn = o.optInt("serialNumber", i + 1)
            if (sn == 1) week1Obj = o
            if (sn > maxWeek) maxWeek = sn
        }
        val first = week1Obj ?: arr.optJSONObject(0) ?: return@withContext null
        val startRaw = first.optString("startDate", "").trim()
        val datePart = Regex("""\d{4}-\d{2}-\d{2}""").find(startRaw)?.value ?: return@withContext null
        val week1Monday = runCatching { LocalDate.parse(datePart) }.getOrNull() ?: return@withContext null
        WeekDates(
            week1Monday = week1Monday,
            weekCount = maxWeek.coerceAtLeast(arr.length()).coerceAtLeast(1),
            xnm = semester.xnm,
            xqm = semester.xqm,
        )
    }

    override suspend fun fetchSchedule(semester: Semester): ScheduleResult = withContext(Dispatchers.IO) {
        ensureSubAppSession("wdkb")
        val body = postFormJson(
            "/jwapp/sys/wdkb/modules/xskcb/cxxszhxqkb.do",
            mapOf("XNXQDM" to semester.wiseduCode),
        )
        val rows = body.optJSONObject("datas")
            ?.optJSONObject("cxxszhxqkb")
            ?.optJSONArray("rows")
            ?: throw EduException("课表数据格式异常")

        val courses = mutableListOf<Course>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            parseWiseduCourse(row)?.let { courses.add(it) }
        }
        ScheduleResult(
            courses = courses,
            studentName = "",
            semesterLabel = semester.label,
        )
    }

    override suspend fun fetchExams(semester: Semester): List<ExamRecord> = withContext(Dispatchers.IO) {
        val json = getJson("/jwapp/sys/homeapp/api/home/student/exams.do?termCode=${semester.wiseduCode}")
        ensureApiSuccess(json, "获取考试安排失败")
        val arr = json.optJSONArray("datas") ?: return@withContext emptyList()
        val result = mutableListOf<ExamRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val place = cleanText(o.optString("examPlace", ""))
            val campus = if (place.contains("/")) place.substringBefore("/").trim() else ""
            val room = if (place.contains("/")) place.substringAfter("/").trim() else place
            val rawDate = cleanText(o.optString("examDate", ""))
            val dateOnly = Regex("""\d{4}-\d{2}-\d{2}""").find(rawDate)?.value ?: ""
            val zhDate = runCatching {
                val d = LocalDate.parse(dateOnly)
                String.format(java.util.Locale.US, "%04d年%02d月%02d日", d.year, d.monthValue, d.dayOfMonth)
            }.getOrNull() ?: dateOnly
            val start = cleanText(o.optString("startTime", ""))
            val end = cleanText(o.optString("endTime", ""))
            val desc = cleanText(o.optString("examTimeDescription", ""))
            val rawFormatted = when {
                zhDate.isNotEmpty() && start.isNotEmpty() && end.isNotEmpty() ->
                    "$zhDate $start-$end"
                zhDate.isNotEmpty() && start.isNotEmpty() ->
                    "$zhDate $start"
                desc.isNotEmpty() -> desc
                else -> zhDate
            }
            val formattedTime = com.qingyou.swpu.data.model.formatExamDisplayTime(rawFormatted)
            result.add(
                ExamRecord(
                    kcmc = cleanText(o.optString("courseName", "")).ifEmpty { "未知课程" },
                    ksmc = cleanText(o.optString("examType", "")),
                    kssj = formattedTime,
                    kkxy = "",
                    xqmc = campus,
                    jxlmc = "",
                    cdlbmc = "",
                    cdmc = room,
                    zwh = cleanText(o.optString("examSeatNo", "")),
                ),
            )
        }
        result
    }

    override suspend fun fetchGrades(semester: Semester?): List<GradeRecord> = withContext(Dispatchers.IO) {
        try {
            ensureSubAppSession("cjcx")
            val rules = JSONArray().apply {
                if (semester != null) {
                    put(
                        JSONObject().apply {
                            put("name", "XNXQDM")
                            put("value", semester.wiseduCode)
                            put("linkOpt", "and")
                            put("builder", "m_value_equal")
                        },
                    )
                }
                put(
                    JSONObject().apply {
                        put("name", "SFYX")
                        put("value", "1")
                        put("linkOpt", "AND")
                        put("builder", "m_value_equal")
                    },
                )
                put(
                    JSONObject().apply {
                        put("name", "SHOWMAXCJ")
                        put("value", "0")
                        put("linkOpt", "AND")
                        put("builder", "m_value_equal")
                    },
                )
            }
            val json = postFormJson(
                "/jwapp/sys/cjcx/modules/cjcx/xscjcx.do",
                mapOf(
                    "querySetting" to rules.toString(),
                    "*order" to "-XNXQDM,-KCH,-KXH",
                    "pageSize" to "500",
                    "pageNumber" to "1",
                ),
            )
            val rows = json.optJSONObject("datas")
                ?.optJSONObject("xscjcx")
                ?.optJSONArray("rows")
            if (rows != null) {
                val list = mutableListOf<GradeRecord>()
                for (i in 0 until rows.length()) {
                    val o = rows.optJSONObject(i) ?: continue
                    list.add(parseWiseduGrade(o))
                }
                return@withContext list
            }
        } catch (e: EduException) {
            if (e.sessionExpired || e.authFailed) throw e
        } catch (_: Exception) {
            // 降级到 homeapp 成绩卡接口
        }

        // 兜底：homeapp 成绩卡接口（仅支持指定学期）
        if (semester != null) {
            val fallback = getJson("/jwapp/sys/homeapp/api/home/student/scores.do?termCode=${semester.wiseduCode}")
            ensureApiSuccess(fallback, "获取成绩失败")
            val arr = fallback.optJSONArray("datas") ?: return@withContext emptyList()
            val list = mutableListOf<GradeRecord>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    GradeRecord(
                        kch = cleanText(o.optString("courseNo", "")),
                        kcmc = cleanText(o.optString("courseName", "")).ifEmpty { "未知课程" },
                        cj = cleanText(o.optString("score", "")),
                        xf = o.optDouble("credit", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                        jd = "",
                        ksxz = "",
                        kcxzmc = cleanText(o.optString("courseType", "")),
                        cjbz = "",
                        jsxm = "",
                    ),
                )
            }
            return@withContext list
        }
        emptyList()
    }

    override suspend fun fetchOfficialGpa(semesterCode: String): OfficialGpa? = withContext(Dispatchers.IO) {
        try {
            ensureSubAppSession("cjcx")
            val json = postFormJson(
                "/jwapp/sys/cjcx/modules/cjcx/gpacx.do",
                mapOf("XNXQDM" to semesterCode),
            )
            val row = json.optJSONObject("datas")
                ?.optJSONObject("gpacx")
                ?.optJSONArray("rows")
                ?.optJSONObject(0)
                ?: return@withContext null
            val gpa = row.optDouble("GPA", Double.NaN)
            if (gpa.isNaN()) return@withContext null
            val rank = row.optInt("PM", -1).takeIf { it > 0 }
            val requiredGpa = row.optDouble("BXXXGPA", Double.NaN).takeIf { !it.isNaN() }
            OfficialGpa(gpa = gpa, rank = rank, requiredGpa = requiredGpa)
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun fetchCampuses(): List<CampusOption> = withContext(Dispatchers.IO) {
        ensureSubAppSession("kxjas")
        val parsed = runCatching {
            val json = postFormJson("/jwapp/code/83a986fc-e677-400e-99a4-c7bb39c2ca35.do", emptyMap())
            val rows = json.optJSONObject("datas")
                ?.optJSONObject("code")
                ?.optJSONArray("rows")
                ?: JSONArray()
            buildList {
                for (i in 0 until rows.length()) {
                    val o = rows.optJSONObject(i) ?: continue
                    val id = cleanText(o.optString("id", ""))
                    val name = cleanText(o.optString("name", ""))
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        add(CampusOption(id = id, name = name))
                    }
                }
            }
        }.getOrDefault(emptyList())
        parsed.ifEmpty {
            listOf(
                CampusOption(id = "02", name = "成都校区"),
                CampusOption(id = "01", name = "南充校区"),
            )
        }
    }

    override suspend fun fetchBuildings(campusId: String): List<BuildingOption> = withContext(Dispatchers.IO) {
        ensureSubAppSession("kxjas")
        val primary = parseBuildingsJson(
            postFormJson(
                "/jwapp/sys/kxjas/modules/kxjscx/gjxqcxjxl.do",
                mapOf(
                    "XXXQDM" to campusId,
                    "pageSize" to "5000",
                    "pageNumber" to "1",
                ),
            ),
            campusId,
        )
        if (primary.isNotEmpty()) return@withContext primary

        val setting = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("name", "XXXQDM")
                    put("value", campusId)
                    put("linkOpt", "AND")
                    put("builder", "equal")
                },
            )
        }
        parseBuildingsJson(
            postFormJson(
                "/jwapp/sys/kxjas/modules/kxjscx/gjxqcxjxl.do",
                mapOf(
                    "querySetting" to setting.toString(),
                    "pageSize" to "5000",
                    "pageNumber" to "1",
                ),
            ),
            campusId,
        )
    }

    private fun parseBuildingsJson(json: JSONObject, targetCampusId: String): List<BuildingOption> {
        val rows = json.optJSONObject("datas")
            ?.optJSONObject("gjxqcxjxl")
            ?.optJSONArray("rows")
            ?: return emptyList()
        val list = mutableListOf<BuildingOption>()
        for (i in 0 until rows.length()) {
            val o = rows.optJSONObject(i) ?: continue
            val id = cleanText(o.optString("JXLDM", ""))
            val name = cleanText(o.optString("JXLMC", ""))
            val campus = cleanText(o.optString("XXXQDM", ""))
            if (id.isEmpty() || name.isEmpty()) continue
            if (campus.isNotEmpty() && targetCampusId.isNotEmpty() && campus != targetCampusId) continue
            list.add(BuildingOption(id = id, name = name, campusId = campus.ifEmpty { targetCampusId }))
        }
        return list
    }

    override suspend fun fetchEmptyClassrooms(query: EmptyClassroomQuery): List<EmptyClassroom> =
        withContext(Dispatchers.IO) {
            ensureSubAppSession("kxjas")
            val dateStr = query.date.toString()
            val start = query.startSection.coerceIn(1, 12)
            val end = query.endSection.coerceIn(start, 12)

            val rules = JSONArray().apply {
                if (query.campusId.isNotBlank()) {
                    put(
                        JSONObject().apply {
                            put("name", "XXXQDM")
                            put("value", query.campusId)
                            put("linkOpt", "AND")
                            put("builder", "m_value_equal")
                        },
                    )
                }
                if (!query.buildingId.isNullOrBlank()) {
                    put(
                        JSONObject().apply {
                            put("name", "JXLDM")
                            put("value", query.buildingId)
                            put("linkOpt", "AND")
                            put("builder", "m_value_equal")
                        },
                    )
                }
                put(
                    JSONObject().apply {
                        put("name", "KXRQ")
                        put("value", dateStr)
                        put("linkOpt", "AND")
                        put("builder", "equal")
                    },
                )
                put(
                    JSONObject().apply {
                        put("name", "KXJC")
                        put("value", "$start,$end")
                        put("linkOpt", "AND")
                        put("builder", "include")
                    },
                )
            }

            val form = buildMap {
                put("querySetting", rules.toString())
                put("KXRQ", dateStr)
                put("KSJC", start.toString())
                put("JSJC", end.toString())
                put("XXXQDM", query.campusId)
                query.buildingId?.takeIf { it.isNotBlank() }?.let { put("JXLDM", it) }
                put("pageSize", "200")
                put("pageNumber", "1")
            }

            val json = postFormJson("/jwapp/sys/kxjas/modules/kxjscx/cxkxjs.do", form)
            ensureApiSuccess(json, "空闲教室查询失败")
            val box = json.optJSONObject("datas")?.optJSONObject("cxkxjs") ?: return@withContext emptyList()
            val rows = box.optJSONArray("rows") ?: JSONArray()
            if (rows.length() > 0) {
                return@withContext parseEmptyClassrooms(rows)
            }
            val extMsg = cleanText(box.optJSONObject("extParams")?.optString("msg", "").orEmpty())
            if (extMsg.contains("未设置")) {
                throw EduException("空闲教室查询参数未匹配（$extMsg）")
            }
            emptyList()
        }

    private fun parseEmptyClassrooms(rows: JSONArray): List<EmptyClassroom> {
        val list = mutableListOf<EmptyClassroom>()
        for (i in 0 until rows.length()) {
            val o = rows.optJSONObject(i) ?: continue
            val name = cleanText(o.optString("JASMC", ""))
                .ifEmpty { cleanText(o.optString("JASDM", "")) }
            if (name.isEmpty()) continue
            val building = cleanText(o.optString("JXLDM_DISPLAY", ""))
                .ifEmpty { cleanText(o.optString("JXLDM", "")) }
                .ifEmpty { "其他教学楼" }
            val campus = cleanText(o.optString("XXXQDM_DISPLAY", ""))
            val type = cleanText(o.optString("JASLXDM_DISPLAY", ""))
            val seats = o.optInt("SKZWS", o.optString("SKZWS", "0").toIntOrNull() ?: 0)
            val examSeats = o.optInt("KSZWS", o.optString("KSZWS", "0").toIntOrNull() ?: 0)
            val floor = inferFloorFromRoom(cleanText(o.optString("LC", "")), name)
            val freeSections = cleanText(o.optString("KXJC", ""))
            val freeTime = cleanText(o.optString("KXSJ", ""))
            list.add(
                EmptyClassroom(
                    name = name,
                    building = building,
                    campus = campus,
                    type = type,
                    seats = seats,
                    examSeats = examSeats,
                    floor = floor,
                    freeSections = freeSections,
                    freeTime = freeTime,
                ),
            )
        }
        return list.sortedWith(
            compareBy<EmptyClassroom>({ it.building }, { floorSortKey(it.floor) }, { it.name }),
        )
    }

    override suspend fun logout() = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/jwapp/sys/jwauthapp/logout.do")
                .build()
            http.newCall(req).execute().close()
        }
        synchronized(sessionLock) {
            initializedSubApps.clear()
        }
        cookieStore.clearAll()
    }

    // ---- 内部请求与解析 ----

    private class LoginRequired : Exception()

    private fun throwSessionExpired(): Nothing {
        initializedSubApps.clear()
        com.qingyou.swpu.ui.SessionGuard.notifyExpired()
        throw EduException("教务会话已过期，请重新登录", sessionExpired = true)
    }

    private fun openSubApp(appCode: String) {
        val html = requestRaw("$baseUrl/jwapp/sys/$appCode/*default/index.do")
        if (loginPage(html)) throw LoginRequired()
        initializedSubApps.add(appCode)
    }

    private fun ensureSubAppSession(appCode: String) {
        synchronized(sessionLock) {
            if (appCode !in initializedSubApps) recover(null) { openSubApp(appCode) }
        }
    }

    /** 仅用于只读查询。先经官方入口恢复，再重试一次，子应用失败不代表全局失效。 */
    private fun <T> recover(app: String?, query: () -> T): T {
        try {
            return query()
        } catch (_: LoginRequired) {
            synchronized(sessionLock) {
                initializedSubApps.clear()
                try {
                    requestRaw("$baseUrl/jwapp/sys/homeapp/index.do")
                } catch (_: LoginRequired) {
                    // 入口跳转仍需通过 API 复核。
                }
                when (probePortal()) {
                    PortalStatus.Expired -> throwSessionExpired()
                    PortalStatus.Unknown -> throw EduException("暂时无法验证教务会话，请稍后重试")
                    PortalStatus.Active -> try {
                        if (app != null) openSubApp(app)
                        return query()
                    } catch (_: LoginRequired) {
                        throw EduException("教务首页已登录，但该功能暂不可用，请稍后重试")
                    }
                }
            }
        }
    }

    private fun getJson(pathAndQuery: String): JSONObject =
        recover(null) { parseJsonOrThrowExpired(requestRaw(baseUrl + pathAndQuery)) }

    private fun postFormJson(path: String, form: Map<String, String>): JSONObject {
        val fb = FormBody.Builder()
        for ((k, v) in form) fb.add(k, v)
        val req = Request.Builder()
            .url(baseUrl + path)
            .post(fb.build())
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .build()
        val app = path.removePrefix("/jwapp/sys/").substringBefore('/')
            .takeIf { it in setOf("wdkb", "cjcx", "kxjas") }
        return recover(app) { parseJsonOrThrowExpired(executeRequest(req)) }
    }

    private fun requestRaw(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/html, */*")
            .build()
        return executeRequest(req)
    }

    private fun executeRequest(req: Request): String {
        http.newCall(req).execute().use { resp ->
            val finalUrl = resp.request.url
            if (finalUrl.encodedPath.contains("jwauthapp/login") ||
                finalUrl.host == "sso.swpu.edu.cn" || resp.code == 401
            ) throw LoginRequired()
            if (!resp.isSuccessful) {
                throw EduException("教务系统返回错误（HTTP ${resp.code}）")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun parseJsonOrThrowExpired(raw: String): JSONObject {
        val trimmed = raw.trimStart()
        if (trimmed.startsWith("<")) {
            if (loginPage(trimmed)) {
                throw LoginRequired()
            }
            throw EduException("教务系统返回了异常页面")
        }
        val json = try {
            JSONObject(trimmed)
        } catch (_: Exception) {
            throw EduException("教务数据格式异常")
        }
        if (!isApiSuccess(json) && loginRequired(json.optString("code"), json.optString("msg"))) {
            throw LoginRequired()
        }
        return json
    }

    private fun isApiSuccess(json: JSONObject): Boolean {
        val code = json.opt("code")?.toString() ?: return true
        return code == "0" || code == "200" || code == "success"
    }

    private fun ensureApiSuccess(json: JSONObject, fallbackMsg: String) {
        if (!isApiSuccess(json)) {
            val msg = cleanText(json.optString("msg", "")).ifEmpty { fallbackMsg }
            throw EduException(msg)
        }
    }

    private fun parseWiseduCourse(row: JSONObject): Course? {
        val start = row.optString("KSJC", "").toIntOrNull()
        val end = row.optString("JSJC", "").toIntOrNull() ?: start
        if (start == null || end == null || start <= 0 || end < start) return null
        val sections = (start..end).toList()
        val rawTime = if (start == end) "第${start}节" else "${start}-${end}节"

        val weeksText = cleanText(row.optString("ZCMC", ""))
        val weekInfo = parseWeeks(weeksText)

        val rawPlace = cleanText(row.optString("JASMC", ""))
            .ifEmpty { cleanText(row.optString("JASDM", "")) }
        val campus = when {
            rawPlace.contains("南充") -> "南充校区"
            rawPlace.contains("成都") -> "成都校区"
            else -> ""
        }
        val location = rawPlace
            .removePrefix("南充校区/")
            .removePrefix("成都校区/")
            .trim()

        val dayOfWeek = row.optString("SKXQ", "").toIntOrNull()
            ?: row.optInt("SKXQ", 1).coerceIn(1, 7)

        val type = cleanText(row.optString("KCXZDM_DISPLAY", ""))
            .ifEmpty { cleanText(row.optString("KCLBDM_DISPLAY", "")) }

        val credit = row.optDouble("XF", 0.0).takeIf { !it.isNaN() } ?: 0.0

        return Course(
            name = cleanText(row.optString("KCM", "")).ifEmpty { "未知课程" },
            teacher = cleanText(row.optString("SKJS", "")),
            location = location,
            campus = campus,
            className = cleanText(row.optString("SKBJ", "")),
            dayOfWeek = dayOfWeek,
            sections = sections,
            weeks = weekInfo.weeks,
            weeksText = weeksText,
            credit = credit,
            type = type,
            rawTime = rawTime,
        )
    }

    private fun parseWiseduGrade(row: JSONObject): GradeRecord {
        val scoreText = cleanText(row.optString("XSZCJMC", ""))
            .ifEmpty {
                val zcj = row.opt("ZCJ")
                if (zcj == null || zcj == JSONObject.NULL) "" else zcj.toString()
            }
        val jdVal = row.opt("XFJD")
        val jdText = if (jdVal == null || jdVal == JSONObject.NULL) "" else jdVal.toString()
        val xfVal = row.optDouble("XF", 0.0).takeIf { !it.isNaN() } ?: 0.0
        val pscj = cleanText(row.optString("PSCJ", ""))
        val qmcj = cleanText(row.optString("QMCJ", ""))
        val detail = listOfNotNull(
            pscj.takeIf { it.isNotEmpty() }?.let { "平时 $it" },
            qmcj.takeIf { it.isNotEmpty() }?.let { "期末 $it" },
        ).joinToString(" · ")

        return GradeRecord(
            kch = cleanText(row.optString("KCH", "")),
            kcmc = cleanText(row.optString("KCM", "")).ifEmpty { "未知课程" },
            cj = scoreText,
            xf = xfVal,
            jd = jdText,
            ksxz = cleanText(row.optString("KSLXDM_DISPLAY", "")),
            kcxzmc = cleanText(row.optString("KCXZDM_DISPLAY", ""))
                .ifEmpty { cleanText(row.optString("KCLBDM_DISPLAY", "")) },
            cjbz = detail,
            jsxm = cleanText(row.optString("SKJS", "")),
        )
    }

    private fun cleanText(s: String): String =
        if (s == "null" || s == "NULL") "" else s.trim()

    companion object {
        const val DEFAULT_HOST = "deanservices.swpu.edu.cn"
        const val DEFAULT_BASE_URL = "https://$DEFAULT_HOST"
        const val LOGIN_URL =
            "$DEFAULT_BASE_URL/jwapp/sys/jwauthapp/login-index.do?service=https%3A%2F%2Fdeanservices.swpu.edu.cn%2Fjwapp%2Fsys%2Fhomeapp%2Findex.do"
        private const val CURRENT_USER = "/jwapp/sys/homeapp/api/home/currentUser.do"
        private const val TERMS = "/jwapp/sys/homeapp/api/home/kb/xnxq.do"
        private const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
