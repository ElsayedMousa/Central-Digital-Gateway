package gateway

/** Core business endpoints: bootstrap snapshot, jobs, applications, documents, suggestions, tickets, feedback. */
class DataRoutes(private val app: App) {
    private val st get() = app.store

    fun register(r: Router) {
        r.get("bootstrap") { bootstrap(it) }
        r.post("jobs") { createJob(it) }
        r.put("jobs/{id}") { updateJob(it) }
        r.delete("jobs/{id}") { deleteJob(it) }
        r.post("applications") { apply(it) }
        r.put("applications/{id}/status") { appStatus(it) }
        r.delete("applications/{id}") { cancelApp(it) }
        r.post("documents") { createDoc(it) }
        r.put("documents/{id}/status") { docStatus(it) }
        r.delete("documents/{id}") { cancelDoc(it) }
        r.post("suggestions") { createSuggestion(it) }
        r.put("suggestions/{id}/reply") { replySuggestion(it) }
        r.post("tickets") { createTicket(it) }
        r.put("tickets/{id}/reply") { replyTicket(it) }
        r.put("tickets/{id}/close") { closeTicket(it) }
        r.post("feedback") { createFeedback(it) }
    }

    private fun needRole(c: Ctx, vararg roles: String) { if (c.role !in roles) throw forbidden() }

    // =============================================================== bootstrap (role-filtered snapshot)
    private fun bootstrap(c: Ctx): Response = st.read {
        val me = c.me; val id = c.myId; val role = c.role; val staff = R.isStaff(role)
        val myJobIds = st.jobs.values.filter { it.long("companyId") == id }.map { it.long("id")!! }.toSet()

        val apps = st.applications.values.filter {
            when (role) { R.GRADUATE -> it.long("userId") == id; R.COMPANY -> it.long("jobId") in myJobIds; else -> true }
        }.map { a -> if (role == R.INSTITUTE) obj("id" to a["id"], "jobId" to a["jobId"], "userId" to a["userId"], "status" to a["status"], "date" to a["date"],
            "files" to (a.list("files") ?: emptyList()).map { f -> (f as Obj).let { obj("label" to it["label"], "name" to it["name"]) } }) else a }

        val users: List<Obj> = when (role) {
            R.ADMIN, R.INSTITUTE -> st.users.values.map { app.userFull(it) }
            R.COMPANY -> {
                val applicants = apps.mapNotNull { it.long("userId") }.toSet()
                st.users.values.filter { it.long("id") in applicants || it.long("id") == id || R.isStaff(it.str("role")!!) || it.str("role") == R.COMPANY }
                    .map { u -> if (u.long("id") == id) app.userFull(u) else if (u.str("role") == R.GRADUATE) app.userApplicant(u) else app.userPublic(u) }
            }
            else -> st.users.values.filter { it.long("id") == id || it.str("role") != R.GRADUATE }.map { if (it.long("id") == id) app.userFull(it) else app.userPublic(it) }
        }

        val docs = st.documents.values.filter { staff || it.long("userId") == id }
        val sugs = st.suggestions.values.filter { staff || it.long("userId") == id }
        val tickets = st.tickets.values.filter { role == R.ADMIN || it.long("userId") == id }
        val fb = st.feedback.values.filter { staff || it.long("userId") == id || it.long("byId") == id }
        val inits = st.initiatives.values.map { i ->
            val parts = (i.list("parts") ?: emptyList()).mapNotNull { it as? Long }
            val o = Obj(); o.putAll(i); o["partCount"] = parts.size.toLong()
            o["parts"] = if (staff) parts else parts.filter { it == id }
            o
        }
        val ann = st.announcements.values.filter { staff || it.str("audience") == "all" || it.str("audience") == role }.sortedByDescending { it.long("ts") }
        val notes = st.notifications.values.filter { it.long("userId") == id }.sortedByDescending { it.long("ts") }
        val msgs = st.messages.values.filter { it.long("from") == id || it.long("to") == id }
        val enr = st.enrollments.values.filter { it.long("userId") == id }.map { it.str("perkId") }
        val usage = st.usage.values.firstOrNull { it.long("userId") == id }?.map("counts") ?: Obj()

        ok(obj("me" to app.userFull(me), "users" to users, "jobs" to st.jobs.values.toList(), "applications" to apps, "notifications" to notes, "documents" to docs,
            "suggestions" to sugs, "messages" to msgs, "tickets" to tickets, "feedback" to fb, "initiatives" to inits, "partners" to st.partners.values.toList(),
            "announcements" to ann, "enrollments" to enr, "usage" to usage,
            "institute" to obj("nameAr" to "معهد مصر العالي للتجارة والحاسبات بالمنصورة", "nameEn" to "Egypt Higher Institute of Commerce & Computers, Mansoura", "city" to "المنصورة")))
    }

    // =============================================================== jobs
    private fun jobFields(b: Obj) = obj("title" to V.str(b, "title", 3, 120, "المسمى"), "desc" to V.str(b, "desc", 0, 2000, "الوصف"),
        "loc" to V.str(b, "loc", 0, 80, "الموقع"), "skills" to V.str(b, "skills", 0, 300, "المهارات"))

    private fun createJob(c: Ctx): Response {
        needRole(c, R.COMPANY, R.ADMIN)
        val b = c.json(); val f = jobFields(b)
        return st.write {
            val companyId = if (c.role == R.COMPANY) c.myId else (st.users[V.long(b, "companyId")]?.takeIf { it.str("role") == R.COMPANY }?.long("id") ?: throw badRequest("invalid_companyId", "الشركة غير موجودة"))
            if (c.role == R.COMPANY && c.me.bool("verified") != true) throw ApiError(403, "company_not_verified", "حسابك قيد اعتماد المعهد — لا يمكنك نشر وظائف قبل الاعتماد")
            val j = st.insert(st.jobs, obj("companyId" to companyId, "createdAt" to app.clock.now()).also { it.putAll(f) })
            for (g in st.users.values.filter { it.str("role") == R.GRADUATE && it.bool("suspended") != true }) {
                val sc = app.score(g, j)
                if (sc > 0) app.notify(g.long("id")!!, "وظيفة جديدة تناسبك", "«${f["title"]}» — توافق $sc%", "job:${j.long("id")}")
            }
            app.audit.log(c.myId, "job_create", "job:${j.long("id")}", c.req.ip)
            ok(j, 201)
        }
    }

    private fun ownJob(c: Ctx): Obj {
        val j = st.jobs[c.id()] ?: throw notFound()
        if (c.role != R.ADMIN && j.long("companyId") != c.myId) throw forbidden()
        return j
    }

    private fun updateJob(c: Ctx): Response {
        needRole(c, R.COMPANY, R.ADMIN); val f = jobFields(c.json())
        return st.write { val j = ownJob(c); j.putAll(f); ok(j) }
    }

    private fun deleteJob(c: Ctx): Response {
        needRole(c, R.COMPANY, R.ADMIN)
        st.write { val j = ownJob(c); val id = j.long("id"); st.applications.values.removeIf { it.long("jobId") == id }; st.jobs.remove(id) }
        return noContent()
    }

    // =============================================================== applications
    private fun checkFileRefs(files: List<Obj>, ownerId: Long) {
        for (f in files) { val fid = f.long("fileId") ?: continue; if (st.files[fid]?.long("ownerId") != ownerId) throw badRequest("invalid_fileId", "الملف المرفق غير موجود") }
    }

    private fun apply(c: Ctx): Response {
        needRole(c, R.GRADUATE)
        val b = c.json(); val jobId = V.long(b, "jobId"); val files = V.files(b)
        if (files.isEmpty()) throw badRequest("files_required", "ارفع السيرة الذاتية أولًا")
        return st.write {
            val j = st.jobs[jobId] ?: throw notFound("الوظيفة غير موجودة")
            if (st.applications.values.any { it.long("jobId") == jobId && it.long("userId") == c.myId }) throw conflict("already_applied", "قدّمت على هذه الوظيفة من قبل")
            checkFileRefs(files, c.myId)
            val a = st.insert(st.applications, obj("jobId" to jobId, "userId" to c.myId, "status" to S.PENDING, "files" to files, "date" to app.today()))
            val aid = a.long("id")
            app.notify(c.myId, "تم تقديم طلبك", "التقديم على «${j.str("title")}» قيد المراجعة", "rq:$aid")
            app.notify(j.long("companyId")!!, "طلب توظيف جديد", "${c.me.str("name")} قدّم على «${j.str("title")}»", "tab:2")
            ok(a, 201)
        }
    }

    private fun appStatus(c: Ctx): Response {
        needRole(c, R.COMPANY, R.ADMIN)
        val status = V.oneOf(c.json(), "status", setOf(S.ACCEPTED, S.REJECTED), "الحالة")
        return st.write {
            val a = st.applications[c.id()] ?: throw notFound()
            val j = st.jobs[a.long("jobId")] ?: throw notFound()
            if (c.role == R.COMPANY && j.long("companyId") != c.myId) throw forbidden()
            a["status"] = status
            app.notify(a.long("userId")!!, "تم تحديث حالة طلبك", "طلبك على «${j.str("title")}» أصبح: $status", "rq:${a.long("id")}")
            app.audit.log(c.myId, "application_status", "app:${a.long("id")}", c.req.ip, status)
            ok(a)
        }
    }

    private fun cancelApp(c: Ctx): Response {
        needRole(c, R.GRADUATE)
        st.write {
            val a = st.applications[c.id()] ?: throw notFound()
            if (a.long("userId") != c.myId) throw forbidden()
            if (a.str("status") != S.PENDING) throw conflict("not_pending", "لا يمكن إلغاء طلب تمت مراجعته")
            st.applications.remove(a.long("id"))
        }
        return noContent()
    }

    // =============================================================== documents (issued by the institute)
    private fun createDoc(c: Ctx): Response {
        needRole(c, R.GRADUATE)
        val b = c.json(); val type = V.oneOf(b, "type", DOC_TYPES.keys, "نوع الوثيقة"); val files = V.files(b)
        val missing = DOC_TYPES[type]!!.filter { need -> files.none { it.str("label") == need } }
        if (missing.isNotEmpty()) throw badRequest("files_required", "ارفع كل المستندات المطلوبة")
        return st.write {
            if (c.me.bool("verified") != true) throw ApiError(403, "not_verified", "لا يمكن طلب وثيقة قبل اعتماد المعهد لحسابك")
            checkFileRefs(files, c.myId)
            val d = st.insert(st.documents, obj("userId" to c.myId, "type" to type, "status" to S.PENDING, "files" to files, "date" to app.today(), "ts" to app.clock.now()))
            val did = d.long("id")
            app.notify(c.myId, "تم تقديم طلب وثيقة", "طلبك قيد المراجعة", "dd:$did")
            for (s in app.staffIds()) app.notify(s, "طلب وثيقة جديد", c.me.str("name")!!, "dd:$did")
            ok(d, 201)
        }
    }

    private fun docStatus(c: Ctx): Response {
        needRole(c, R.INSTITUTE, R.ADMIN)
        val status = V.oneOf(c.json(), "status", setOf(S.ACCEPTED, S.REJECTED), "الحالة")
        return st.write {
            val d = st.documents[c.id()] ?: throw notFound()
            d["status"] = status
            app.notify(d.long("userId")!!, "تحديث طلب الوثيقة", "طلب «${d.str("type")}» أصبح: $status", "dd:${d.long("id")}")
            app.audit.log(c.myId, "document_status", "doc:${d.long("id")}", c.req.ip, status)
            ok(d)
        }
    }

    private fun cancelDoc(c: Ctx): Response {
        st.write {
            val d = st.documents[c.id()] ?: throw notFound()
            if (d.long("userId") != c.myId) throw forbidden()
            if (d.str("status") != S.PENDING) throw conflict("not_pending", "لا يمكن إلغاء طلب تمت مراجعته")
            st.documents.remove(d.long("id"))
        }
        return noContent()
    }

    // =============================================================== suggestions
    private fun createSuggestion(c: Ctx): Response {
        val b = c.json(); val text = V.str(b, "text", 3, 2000, "المقترح"); val file = V.str(b, "file", 0, 150, "المرفق")
        return st.write {
            val s = st.insert(st.suggestions, obj("userId" to c.myId, "userName" to c.me.str("name"), "text" to text, "file" to file, "reply" to "", "ts" to app.clock.now()))
            app.notify(c.myId, "شكرًا لمقترحك", "تم إرسال مقترحك لإدارة المعهد")
            for (x in app.staffIds()) if (x != c.myId) app.notify(x, "مقترح جديد من ${c.me.str("name")}", text.take(120))
            ok(s, 201)
        }
    }

    private fun replySuggestion(c: Ctx): Response {
        needRole(c, R.INSTITUTE, R.ADMIN); val reply = V.str(c.json(), "reply", 1, 2000, "الرد")
        return st.write {
            val s = st.suggestions[c.id()] ?: throw notFound(); s["reply"] = reply
            app.notify(s.long("userId")!!, "تم الرد على مقترحك", reply.take(160))
            ok(s)
        }
    }

    // =============================================================== tickets (support & reports)
    private fun createTicket(c: Ctx): Response {
        val b = c.json(); val type = V.oneOf(b, "type", TICKET_TYPES, "نوع البلاغ"); val text = V.str(b, "text", 3, 3000, "التفاصيل"); val file = V.str(b, "file", 0, 150, "المرفق")
        return st.write {
            val t = st.insert(st.tickets, obj("userId" to c.myId, "type" to type, "text" to text, "status" to S.OPEN, "reply" to "", "file" to file, "ts" to app.clock.now()))
            val tid = t.long("id")
            for (a in app.adminIds()) app.notify(a, "بلاغ جديد من ${c.me.str("name")}", type, "tkd:$tid")
            app.notify(c.myId, "تم استلام بلاغك", "رقم $tid", "tkd:$tid")
            ok(t, 201)
        }
    }

    private fun replyTicket(c: Ctx): Response {
        needRole(c, R.ADMIN); val reply = V.str(c.json(), "reply", 1, 3000, "الرد")
        return st.write {
            val t = st.tickets[c.id()] ?: throw notFound()
            if (t.str("status") == S.CLOSED) throw conflict("closed", "البلاغ مغلق")
            t["reply"] = reply; t["status"] = S.REPLIED
            app.notify(t.long("userId")!!, "تم الرد على بلاغك", reply.take(160), "tkd:${t.long("id")}")
            ok(t)
        }
    }

    private fun closeTicket(c: Ctx): Response {
        needRole(c, R.ADMIN)
        return st.write { val t = st.tickets[c.id()] ?: throw notFound(); t["status"] = S.CLOSED; ok(t) }
    }

    // =============================================================== feedback (company -> graduate)
    private fun createFeedback(c: Ctx): Response {
        needRole(c, R.COMPANY)
        val b = c.json(); val appId = V.long(b, "applicationId"); val score = b.long("score") ?: 0L
        if (score !in 1..5) throw badRequest("invalid_score", "التقييم من 1 إلى 5")
        val text = V.str(b, "text", 0, 500, "الملاحظات")
        return st.write {
            val a = st.applications[appId] ?: throw notFound()
            val j = st.jobs[a.long("jobId")] ?: throw notFound()
            if (j.long("companyId") != c.myId) throw forbidden()
            if (a.str("status") != S.ACCEPTED) throw conflict("not_accepted", "يمكن التقييم بعد قبول الطلب فقط")
            if (st.feedback.values.any { it.long("applicationId") == appId }) throw conflict("already_rated", "تم تقييم هذا الطلب من قبل")
            val f = st.insert(st.feedback, obj("userId" to a["userId"], "byId" to c.myId, "by" to c.me.str("name"), "job" to j.str("title"), "score" to score, "text" to text, "applicationId" to appId, "ts" to app.clock.now()))
            app.notify(a.long("userId")!!, "تقييم جديد من ${c.me.str("name")}", "قيّمك على «${j.str("title")}»")
            for (s in app.staffIds()) app.notify(s, "تغذية راجعة جديدة", c.me.str("name")!!)
            ok(f, 201)
        }
    }
}
