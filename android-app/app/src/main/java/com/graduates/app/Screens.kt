@file:OptIn(ExperimentalMaterial3Api::class)
package com.graduates.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts

fun after(ok: () -> Unit = {}): (String?) -> Unit = { e -> if (e != null) Repo.toast(e) else ok() }

@Composable fun Tab(me: User, n: String) {
    when (n) {
        "الرئيسية" -> Home(me)
        "الوظائف" -> Page { SearchJobs(me) }
        "طلباتي" -> Page { if (Repo.reqs.none { it.userId == me.id }) C { Muted("لم تقدّم على أي وظيفة بعد."); Btn("تصفّح الوظائف") { Repo.go(1) } }; Repo.reqs.filter { it.userId == me.id }.forEach { ReqRow(it) } }
        "وظائفي" -> MyJobs(me)
        "الطلبات" -> CompanyReqs(me)
        "المستخدمون" -> UsersTab()
        "الخريجون" -> GradsTab()
        "التقارير" -> Page { Item("📊", "تقارير الأداء", "الطلبات والوثائق والمقترحات", click = { Repo.sub = "rep" }); Item("✅", "اعتماد الشركات", "مراجعة الشركات الجديدة", click = { Repo.sub = "approvals" }); Item("📢", "إعلانات المعهد", "نشر الإعلانات للخريجين والشركات", click = { Repo.sub = "announce" }); Item("📑", "طلبات الوثائق", "مراجعة وإصدار الوثائق", click = { Repo.sub = "docs" }); Item("📈", "أداء الخريجين", "نسب التوظيف والتقييمات", click = { Repo.sub = "perf" })
            Item("🌱", "تأثير المبادرات", "المشاركات والأثر", click = { Repo.sub = "imp" }); Item("🤝", "المبادرات والفعاليات", "إدارة وإضافة", click = { Repo.sub = "init" })
            Item("💡", "المقترحات", "الرد على المجتمع", click = { Repo.sub = "sug" }); Item("🏢", "الشركاء والجمعيات", "قاعدة البيانات", click = { Repo.sub = "partners" }) }
        "الدعم" -> Page { if (Repo.tickets.isEmpty()) Muted("لا توجد بلاغات."); Repo.tickets.forEach { TkRow(it) } }
        "الإشعارات" -> Notes(me)
        else -> AccountList(me)
    }
}

@Composable fun Sub(me: User, s: String) {
    val id = s.substringAfter(':', "").toIntOrNull()
    when (s.substringBefore(':')) {
        "announce" -> AnnounceSub(me); "approvals" -> ApprovalsSub(me); "chat" -> Chat(me); "rec" -> Page { Rec(me) }; "post" -> PostJob(me, id); "doc" -> DocForm(me); "docs" -> Page { if (Repo.docs.isEmpty()) Muted("لا توجد طلبات."); Repo.docs.forEach { DocRow(it) } }
        "dd" -> DdDet(me, id); "sug" -> SugSub(me); "init" -> InitSub(me); "imp" -> ImpSub(); "perf" -> PerfSub(); "rep" -> RepSub(); "partners" -> PartnersSub(me)
        "tk" -> TkSub(me); "tkd" -> TkDet(me, id); "rq" -> RqDet(me, id); "job" -> JobDet(me, id); "dm" -> if (id != null) DmSub(me, id) else Missing()
        "inbox" -> InboxSub(me); "about" -> AboutSub(); "privacy" -> PrivacySub(); "fb" -> FbSub(me, id); "ud" -> UdDet(me, id); "ge" -> GradEdit(id); "basic" -> Basic(me); "edit" -> EditSub(me); "pw" -> PwSub(me); "perks" -> PerksSub(me); "myrep" -> MyRep(me)
        else -> Missing()
    }
}

@Composable fun ReqRow(r: Req) = Item("💼", Repo.jobOf(r.jobId).title, "رقم الطلب ${r.id}", trail = { Pill(r.status) }, click = { Repo.sub = "rq:${r.id}" })
@Composable fun DocRow(d: Doc) = Item("📑", d.type, "رقم الطلب ${d.id}", trail = { Pill(d.status) }, click = { Repo.sub = "dd:${d.id}" })
@Composable fun TkRow(k: Ticket) = Item("🚩", k.type, Repo.userOf(k.uid).name + " — " + k.t.take(50), trail = { Pill(k.status) }, click = { Repo.sub = "tkd:${k.id}" })

@Composable fun JobCard(me: User, j: Job) { val ap = Repo.reqs.any { it.jobId == j.id && it.userId == me.id }
    C(click = { Repo.sub = "job:${j.id}" }) { Row { Column(Modifier.weight(1f)) { Text(j.title, fontWeight = FontWeight.Bold, fontSize = 15.sp); Muted("${Repo.userOf(j.companyId).name} • ${j.loc}") }; Pill("توافق ${Repo.score(me, j)}%") }
        Text(j.desc, Modifier.padding(vertical = 6.dp)); Muted("المهارات: ${j.skills}"); Btn(if (ap) "عرض الطلب" else "التفاصيل والتقديم") { Repo.sub = "job:${j.id}" } } }
@Composable fun SearchJobs(me: User) {
    var q by remember { mutableStateOf("") }; var loc by remember { mutableStateOf("") }; var best by remember { mutableStateOf(false) }
    F("ابحث بالمسمى أو المكان…", q) { q = it }
    val locs = Repo.jobs.map { it.loc }.filter { it.isNotBlank() }.distinct()
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        FilterChip(loc.isEmpty(), { loc = "" }, { Text("الكل") }, Modifier.padding(end = 4.dp))
        locs.forEach { l -> FilterChip(loc == l, { loc = l }, { Text(l) }, Modifier.padding(end = 4.dp)) }
        FilterChip(best, { best = !best }, { Text("⭐ الأنسب أولًا") })
    }
    var l = Repo.jobs.filter { (q.isBlank() || (it.title + " " + it.loc + " " + it.skills).contains(q, true)) && (loc.isEmpty() || it.loc == loc) }
    if (best) l = l.sortedByDescending { Repo.score(me, it) }
    if (l.isEmpty()) Muted("لا توجد وظائف مطابقة.")
    l.forEach { JobCard(me, it) }
}

@Composable fun Rec(me: User) { if (me.skills.isBlank()) Muted("أضف مهاراتك من «حسابي» لتظهر لك ترشيحات.")
    Repo.jobs.filter { Repo.score(me, it) > 0 }.sortedByDescending { Repo.score(me, it) }.forEach { JobCard(me, it) } }

@Composable fun JobDet(me: User, id: Int?) {
    val j = Repo.jobs.firstOrNull { it.id == id }; if (j == null) { Missing(); return }
    val ap = Repo.reqs.firstOrNull { it.jobId == j.id && it.userId == me.id }
    var cv by remember { mutableStateOf<FileRef?>(null) }; var cert by remember { mutableStateOf<FileRef?>(null) }; var cl by remember { mutableStateOf<FileRef?>(null) }; var err by remember { mutableStateOf("") }
    val saved = Repo.myCv()
    Page { C { Row { Column(Modifier.weight(1f)) { Text(j.title, fontWeight = FontWeight.Bold, fontSize = 16.sp); Muted("${Repo.userOf(j.companyId).name} • ${j.loc}") }; Pill("توافق ${Repo.score(me, j)}%") }
        Text(j.desc, Modifier.padding(vertical = 6.dp)); Muted("المتطلبات والمهارات المطلوبة: ${j.skills}") }
        if (me.role == Role.GRADUATE) MatchCard(me, j)
        if (me.role == Role.GRADUATE) {
            if (ap != null) { C { Row(verticalAlignment = Alignment.CenterVertically) { Text("تم التقديم على هذه الوظيفة — الحالة:"); Spacer(Modifier.width(6.dp)); Pill(ap.status) } }; Btn("عرض الطلب", false) { Repo.sub = "rq:${ap.id}" } }
            else { H3("المستندات المطلوبة"); Slot("السيرة الذاتية", true, cv?.second ?: saved?.second ?: "") { cv = it }; Slot("شهادات / مؤهلات", false, cert?.second ?: "") { cert = it }; Slot("خطاب تقديم", false, cl?.second ?: "") { cl = it }
                if (err.isNotEmpty()) Text(err, color = Bad)
                Btn("مراجعة وإرسال", on = !Repo.busy) { val c = cv ?: saved
                    if (c == null) err = "ارفع السيرة الذاتية أولًا" else { err = ""
                        Repo.apply(j, listOfNotNull(c, cert, cl), after { Repo.sub = "rq:${Repo.lastId}" }) } } } }
    }
}

@Composable fun RqDet(me: User, id: Int?) {
    val r = Repo.reqs.firstOrNull { it.id == id }; if (r == null) { Missing(); return }
    val j = Repo.jobOf(r.jobId); val bad = r.status == "مرفوض"; val done = r.status != "قيد المراجعة"; val peer = if (me.id == r.userId) j.companyId else r.userId
    Page { Item("💼", j.title, "رقم الطلب ${r.id} • ${r.date}", trail = { Pill(r.status) })
        Timeline(listOf("تم تقديم الطلب" to true, "قيد المراجعة" to true, (if (bad) "تم الرفض" else "تمت الموافقة") to done), bad)
        H3("بيانات الطلب"); C { Muted("الشركة: ${Repo.userOf(j.companyId).name}\nالموقع: ${j.loc}\nمقدّم الطلب: ${Repo.userOf(r.userId).name}") }
        H3("المرفقات"); FilesList(r.files)
        Btn(if (me.id == r.userId) "💬 مراسلة الشركة" else "💬 مراسلة المتقدم", false) { Repo.sub = "dm:$peer" }
        if (r.status == "قيد المراجعة" && me.id == r.userId) OutlinedButton({ Repo.ask("هل تريد إلغاء هذا الطلب؟") { Repo.cancelReq(r, after { Repo.sub = null }) } }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("إلغاء الطلب") } }
}

@Composable fun DocForm(me: User) {
    var type by remember { mutableStateOf(DT[0]) }; val picks = remember { mutableStateMapOf<String, FileRef>() }; var err by remember { mutableStateOf("") }
    val req = DOCREQ[type] ?: emptyList()
    Page { if (!me.verified) C { Text("⏳ لا يمكن طلب وثيقة قبل اعتماد المعهد لحسابك. تواصل مع شؤون الخريجين بالمعهد.", color = Bad, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
        Muted("نوع الوثيقة"); DT.forEach { FilterChip(type == it, { type = it; picks.clear() }, { Text(it) }, Modifier.padding(2.dp)) }
        H3("المستندات المطلوبة"); req.forEach { l -> Slot(l, true, picks[l]?.second ?: "") { picks[l] = it } }; Slot("مرفقات إضافية", false, picks["x"]?.second ?: "") { picks["x"] = it }
        if (err.isNotEmpty()) Text(err, color = Bad)
        Btn("مراجعة وإرسال", on = me.verified && !Repo.busy) {
            if (req.any { picks[it] == null }) err = "ارفع كل المستندات المطلوبة" else { err = ""
                val f = req.map { picks[it]!!.copy(first = it) } + listOfNotNull(picks["x"]?.copy(first = "مرفقات إضافية"))
                Repo.requestDoc(type, f, after { Repo.sub = "dd:${Repo.lastId}" }) } }
        H3("طلباتي"); Repo.docs.filter { it.uid == me.id }.forEach { DocRow(it) } }
}
@Composable fun DdDet(me: User, id: Int?) {
    val d = Repo.docs.firstOrNull { it.id == id }; if (d == null) { Missing(); return }
    val bad = d.status == "مرفوض"; val done = d.status != "قيد المراجعة"
    Page { Item("📑", d.type, "رقم الطلب ${d.id} • ${Repo.userOf(d.uid).name}", trail = { Pill(d.status) })
        Timeline(listOf("تم تقديم الطلب" to true, "قيد المراجعة" to true, (if (bad) "تم الرفض" else "تمت الموافقة") to done), bad); H3("المرفقات"); FilesList(d.files)
        if (Repo.isStaff(me) && d.status == "قيد المراجعة") Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Button({ Repo.setDoc(d, "مقبول", after()) }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Ok)) { Text("قبول") }
            OutlinedButton({ Repo.setDoc(d, "مرفوض", after()) }, Modifier.weight(1f)) { Text("رفض") } }
        if (me.id == d.uid && d.status == "قيد المراجعة") OutlinedButton({ Repo.ask("هل تريد إلغاء هذا الطلب؟") { Repo.cancelDoc(d, after { Repo.sub = null }) } }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("إلغاء الطلب") } }
}

@Composable fun CompanyReqs(me: User) { val ids = Repo.jobs.filter { it.companyId == me.id }.map { it.id }
    Page { if (Repo.reqs.none { it.jobId in ids }) Muted("لا توجد طلبات بعد.")
        Repo.reqs.filter { it.jobId in ids }.forEach { r -> val u = Repo.userOf(r.userId)
            C(click = { Repo.sub = "rq:${r.id}" }) { Row(verticalAlignment = Alignment.CenterVertically) { Avatar(u, 40.dp); Spacer(Modifier.width(8.dp)); Column(Modifier.weight(1f)) { Text(u.name, fontWeight = FontWeight.Bold); Muted(Repo.jobOf(r.jobId).title + if (u.major.isNotBlank()) " • " + u.major else "") }; Pill(r.status) }
                Muted("المهارات: ${u.skills.ifBlank { "—" }}\nالسيرة: ${u.cv.ifBlank { "—" }}\nالمرفقات: ${r.files.joinToString("، ") { "📎 " + it.first }.ifBlank { "—" }}")
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    Button({ Repo.setStatus(r, "مقبول", after()) }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Ok)) { Text("قبول") }
                    OutlinedButton({ Repo.setStatus(r, "مرفوض", after()) }, Modifier.weight(1f)) { Text("رفض") }; OutlinedButton({ Repo.sub = "dm:${u.id}" }, Modifier.weight(1f)) { Text("💬") } }
                if (r.status == "مقبول") Btn("⭐ تقييم الخريج") { Repo.sub = "fb:${r.id}" } } } }
}

@Composable fun MyJobs(me: User) = Page { if (!me.verified) C { Text("⏳ حسابك قيد اعتماد المعهد — لا يمكنك نشر وظائف قبل الاعتماد", color = Bad, fontWeight = FontWeight.Bold, fontSize = 13.sp) }; Btn("+ نشر وظيفة جديدة", on = me.verified) { Repo.sub = "post" }
    Repo.jobs.filter { it.companyId == me.id }.forEach { j -> val cs = Repo.users.filter { it.role == Role.GRADUATE && Repo.score(it, j) > 0 }
        C { Text(j.title, fontWeight = FontWeight.Bold, fontSize = 15.sp); Muted("${j.loc} • ${j.skills}"); Spacer(Modifier.height(6.dp)); Muted("المرشحون المناسبون:")
            if (cs.isEmpty()) Muted("—")
            cs.forEach { u -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("${u.name}  ${Repo.score(u, j)}%", Modifier.weight(1f), fontSize = 13.sp)
                TextButton({ Repo.invite(u, j, me, after()) }) { Text("📨 دعوة") } } }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { OutlinedButton({ Repo.sub = "post:${j.id}" }, Modifier.weight(1f)) { Text("تعديل") }
                OutlinedButton({ Repo.ask("هل تريد حذف هذه الوظيفة؟") { Repo.deleteJob(j, after()) } }, Modifier.weight(1f)) { Text("حذف", color = Bad) } } } } }
@Composable fun PostJob(me: User, id: Int?) { val j = Repo.jobs.firstOrNull { it.id == id }
    var t by remember { mutableStateOf(j?.title ?: "") }; var d by remember { mutableStateOf(j?.desc ?: "") }; var l by remember { mutableStateOf(j?.loc ?: "") }; var k by remember { mutableStateOf(j?.skills ?: "") }
    Page { F("المسمى", t) { t = it }; F("الوصف", d, lines = 3) { d = it }; F("الموقع", l) { l = it }; F("المتطلبات والمهارات المطلوبة", k) { k = it }
        Btn(if (j != null) "حفظ التعديلات" else "نشر", on = !Repo.busy) { if (j != null) Repo.updateJob(j, t, d, l, k, after { Repo.sub = null }) else Repo.addJob(me, t, d, l, k, after { Repo.sub = null }) } } }

@Composable fun GradsTab() { var q by remember { mutableStateOf("") }
    Page { F("ابحث بالاسم", q) { q = it }; Repo.users.filter { it.role == Role.GRADUATE && it.name.contains(q, true) }.forEach { u ->
        AItem(u, "${u.major.ifBlank { "—" }} • ${u.email}", trail = { Column(horizontalAlignment = Alignment.End) { Pill("${completeness(u)}%"); if (u.verified) Text("معتمد ✓", fontSize = 11.sp, color = Ok) } }, click = { Repo.sub = "ge:${u.id}" }) } } }
@Composable fun AItem(u: User, sub: String, trail: (@Composable () -> Unit)? = null, click: (() -> Unit)? = null) = C(click) {
    Row(verticalAlignment = Alignment.CenterVertically) { Avatar(u, 40.dp); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { Text(u.name, fontWeight = FontWeight.Bold, fontSize = 15.sp); if (sub.isNotBlank()) Muted(sub) }
        if (trail != null) { Spacer(Modifier.width(6.dp)); trail() }; if (click != null) Text(if (Repo.lang == "ar") "‹" else "›", fontSize = 22.sp) } }
@Composable fun GradEdit(id: Int?) { val u = Repo.users.firstOrNull { it.id == id }; if (u == null) { Missing(); return }
    var n by remember { mutableStateOf(u.name) }; var p by remember { mutableStateOf(u.phone) }; var m by remember { mutableStateOf(u.major) }; var y by remember { mutableStateOf(u.year) }; var s by remember { mutableStateOf(u.skills) }
    Page { Muted("${u.email} • ${completeness(u)}%"); F("الاسم الكامل", n) { n = it }; F("رقم الهاتف", p) { p = it }; F("القسم", m) { m = it }; F("سنة التخرج", y) { y = it }; F("المهارات (مفصولة بفاصلة)", s) { s = it }
        Row(verticalAlignment = Alignment.CenterVertically) { Avatar(u, 56.dp); Spacer(Modifier.width(10.dp)); if (u.verified) Pill("معتمد من المعهد") else Pill("غير معتمد") }
        Btn(if (u.verified) "إلغاء اعتماد الخريج" else "اعتماد الخريج ✓", gold = !u.verified) { Repo.verify(u, !u.verified, after()) }
        Btn("حفظ التغييرات", on = !Repo.busy) { Repo.editGrad(u, n, p, m, y, s, after { Repo.sub = null }) }
        if (Repo.me?.role == Role.ADMIN) OutlinedButton({ Repo.toggleSuspend(u, after()) }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(if (u.sus) "تفعيل الحساب" else "إيقاف الحساب") } } }
@Composable fun UdDet(me: User, id: Int?) { val u = Repo.users.firstOrNull { it.id == id }; if (u == null) { Missing(); return }
    Page { C { Row(verticalAlignment = Alignment.CenterVertically) { Avatar(u, 56.dp); Spacer(Modifier.width(10.dp)); Column { Text(u.name, fontWeight = FontWeight.Bold, fontSize = 16.sp); Muted("${u.email} • ${u.role.ar}" + (if (u.sus) " • موقوف" else "") + (if (u.verified) " • معتمد ✓" else "")) } } }
        C { KV("رقم الهاتف", u.phone); KV("القسم", u.major); KV("المهارات", u.skills); KV("مجال العمل", u.field); KV("الموقع", u.loc) }
        if (u.role == Role.COMPANY || u.role == Role.GRADUATE) Btn(if (u.verified) "إلغاء الاعتماد" else "اعتماد من المعهد ✓", gold = !u.verified) { Repo.verify(u, !u.verified, after()) }
        if (u.id != me.id) { Muted("الصلاحية"); Role.values().forEach { r -> FilterChip(u.role == r, { Repo.setRole(u, r, after()) }, { Text(r.ar) }, Modifier.padding(2.dp)) }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { OutlinedButton({ Repo.toggleSuspend(u, after()) }, Modifier.weight(1f)) { Text(if (u.sus) "تفعيل" else "إيقاف") }
                Button({ Repo.ask("هل تريد حذف هذا المستخدم نهائيًا؟") { Repo.deleteUser(u, after { Repo.sub = null }) } }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Bad)) { Text("حذف") } } } } }

@Composable fun SugSub(me: User) { val stf = me.role == Role.ADMIN || me.role == Role.INSTITUTE; var t by remember { mutableStateOf("") }; var f by remember { mutableStateOf("") }; val rs = remember { mutableStateMapOf<Int, String>() }
    Page { if (stf) { if (Repo.sugs.isEmpty()) Empty("💡", "لا توجد مقترحات بعد", "ستظهر هنا مقترحات الخريجين والشركات لتردّ عليها."); Repo.sugs.forEach { x -> C { Text(x.u, fontWeight = FontWeight.Bold); Muted(x.t + if (x.f.isNotBlank()) "\n📎 " + x.f else "")
            if (x.reply.isNotBlank()) Text("الرد: ${x.reply}") else { F("اكتب ردك", rs[x.id] ?: "") { rs[x.id] = it }
                Btn("إرسال الرد") { val v = rs[x.id] ?: ""; if (v.isNotBlank()) Repo.replySug(x, v, after()) } } } } }
        else { F("اكتب مقترحك أو فكرتك", t, lines = 4) { t = it }; Slot("مرفق (اختياري)", false, f) { f = it.second }
            Btn("إرسال", on = !Repo.busy) { Repo.suggest(t, f, after { t = ""; f = "" }) }
            Muted("اقتراحك يصل مباشرة لإدارة المعهد وسيصلك إشعار عند الرد."); H3("مقترحاتي"); val mine = Repo.sugs.filter { it.uid == me.id }; if (mine.isEmpty()) Muted("لم ترسل مقترحات بعد.")
                mine.forEach { x -> C { Row { Text(x.t.take(60), Modifier.weight(1f), fontWeight = FontWeight.Bold); Pill(if (x.reply.isNotBlank()) "تم الرد" else "قيد المراجعة") }; Muted(x.t); if (x.reply.isNotBlank()) Text("الرد: ${x.reply}") } } } } }

@Composable fun InitSub(me: User) { val stf = me.role == Role.ADMIN || me.role == Role.INSTITUTE
    var kind by remember { mutableStateOf("مبادرة") }; var cat by remember { mutableStateOf("أكاديمي") }; var t by remember { mutableStateOf("") }; var d by remember { mutableStateOf("") }; var dt by remember { mutableStateOf("") }
    Page { Repo.inits.forEach { i -> C { Row { Column(Modifier.weight(1f)) { Text(i.title, fontWeight = FontWeight.Bold, fontSize = 15.sp); Muted("${i.date} • ${i.count} مشارك • ${i.cat}") }; Pill(i.kind) }
        Text(i.desc, Modifier.padding(vertical = 6.dp))
        if (stf) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Muted("المشاركون: " + i.parts.joinToString("، ") { Repo.userOf(it).name }.ifBlank { "—" }) }
            TextButton({ Repo.ask("هل تريد حذف هذه المبادرة؟") { Repo.deleteInit(i, after()) } }) { Text("حذف", color = Bad) } }
        else if (me.id in i.parts) OutlinedButton({ Repo.joinInit(i, false, after()) }, Modifier.fillMaxWidth()) { Text("إلغاء المشاركة") }
        else Btn("شارك") { Repo.joinInit(i, true, after()) } } }
        if (me.role != Role.GRADUATE) { H3("إضافة مبادرة / فعالية"); Row { listOf("مبادرة", "فعالية", "مشروع تطوعي").forEach { FilterChip(kind == it, { kind = it }, { Text(it) }, Modifier.padding(2.dp)) } }
            Row { listOf("أكاديمي", "ثقافي", "رياضي", "اجتماعي").forEach { FilterChip(cat == it, { cat = it }, { Text(it) }, Modifier.padding(2.dp)) } }
            F("العنوان", t) { t = it }; F("الوصف", d) { d = it }; F("الموعد", dt) { dt = it }
            Btn("إضافة") { Repo.addInit(kind, cat, t, d, dt, after { t = ""; d = ""; dt = "" }) } } } }

@Composable fun ImpSub() = Page { Repo.inits.forEach { i -> C { Text(i.title, fontWeight = FontWeight.Bold); Muted("${i.kind} • ${i.count} مشارك\n" + i.parts.joinToString("، ") { Repo.userOf(it).name }.ifBlank { "لا مشاركين بعد" }) } } }
@Composable fun PerfSub() { val g = Repo.users.filter { it.role == Role.GRADUATE }; val hh = g.count { u -> Repo.reqs.any { it.userId == u.id && it.status == "مقبول" } }
    Page { C { Text("نسبة التوظيف: ${if (g.isEmpty()) 0 else hh * 100 / g.size}% ($hh من ${g.size})", fontWeight = FontWeight.Bold) }
        if (g.isEmpty()) Muted("لا يوجد خريجون.")
        g.forEach { u -> val m = Repo.reqs.filter { it.userId == u.id }; val a = m.count { it.status == "مقبول" }; val f = Repo.fbs.filter { it.uid == u.id }
            val avg = if (f.isEmpty()) "—" else "%.1f ⭐".format(f.sumOf { it.s }.toDouble() / f.size)
            C { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(u.name, fontWeight = FontWeight.Bold); Muted("طلبات: ${m.size} • مقبول: $a • التقييم: $avg") }; Pill(if (a > 0) "تم التوظيف" else "يبحث") }
                f.forEach { Muted("⭐${it.s} — ${it.by}: ${it.t}") } } } } }
@Composable fun RepSub() { val a = Repo.reqs; val ok = a.count { it.status == "مقبول" }
    val top = Repo.jobs.flatMap { j -> j.skills.split(",", "،", " ").map { it.trim().lowercase() }.filter { it.isNotEmpty() } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6)
    Page { C { KV("الطلبات", "${a.size}"); KV("مقبول", "$ok"); KV("مرفوض", "${a.count { it.status == "مرفوض" }}"); KV("قيد المراجعة", "${a.count { it.status == "قيد المراجعة" }}")
        KV("نسبة القبول", "${if (a.isEmpty()) 0 else ok * 100 / a.size}%"); KV("المبادرات", "${Repo.inits.size}"); KV("المشاركات", "${Repo.inits.sumOf { it.count }}")
        KV("طلبات الوثائق", "${Repo.docs.size}"); KV("المقترحات", "${Repo.sugs.size}"); KV("إجمالي البلاغات", "${Repo.tickets.size}") }
        H3("أكثر المهارات المطلوبة في سوق العمل")
        C { if (top.isEmpty()) Muted("—"); top.forEach { Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) { Text(it.key, Modifier.weight(1f)); Pill("${it.value}") } } } } }

@Composable fun PartnersSub(me: User) { val stf = me.role == Role.ADMIN || me.role == Role.INSTITUTE
    var k by remember { mutableStateOf("شركة") }; var n by remember { mutableStateOf("") }; var f by remember { mutableStateOf("") }; var c by remember { mutableStateOf("") }
    Page { Repo.partners.forEach { pt -> Item("🏢", pt.name, "${pt.field} • ${pt.contact}", trail = { Row(verticalAlignment = Alignment.CenterVertically) { Pill(pt.kind); Spacer(Modifier.width(4.dp))
            if (stf) { TextButton({ Repo.cyclePartner(pt, after()) }) { Text(pt.st) }
                TextButton({ Repo.ask("هل تريد حذف هذا الشريك؟") { Repo.deletePartner(pt, after()) } }) { Text("✕", color = Bad) } } else Pill(pt.st) } }) }
        if (stf) { H3("إضافة شريك"); Row { listOf("شركة", "جمعية حكومية").forEach { FilterChip(k == it, { k = it }, { Text(it) }, Modifier.padding(2.dp)) } }
            Row { listOf("جمعية خاصة", "نادي طلابي").forEach { FilterChip(k == it, { k = it }, { Text(it) }, Modifier.padding(2.dp)) } }
            F("الاسم", n) { n = it }; F("مجال العمل", f) { f = it }; F("وسيلة التواصل", c) { c = it }
            Btn("إضافة") { Repo.addPartner(k, n, f, c, after { n = ""; f = ""; c = "" }) } } } }

@Composable fun TkSub(me: User) { var type by remember { mutableStateOf("دعم فني") }; var t by remember { mutableStateOf("") }; var f by remember { mutableStateOf("") }
    Page { Muted("نوع البلاغ"); Row { listOf("دعم فني", "بلاغ فني").forEach { FilterChip(type == it, { type = it }, { Text(it) }, Modifier.padding(2.dp)) } }
        Row { listOf("بلاغ إداري", "استفسار").forEach { FilterChip(type == it, { type = it }, { Text(it) }, Modifier.padding(2.dp)) } }
        F("اكتب تفاصيل البلاغ", t, lines = 4) { t = it }; Slot("مرفق (اختياري)", false, f) { f = it.second }
        Btn("إرسال", on = !Repo.busy) { Repo.addTicket(type, t, f, after { Repo.sub = "tkd:${Repo.lastId}" }) }
        H3("طلباتي للدعم"); Repo.tickets.filter { it.uid == me.id }.forEach { TkRow(it) } } }
@Composable fun TkDet(me: User, id: Int?) { val k = Repo.tickets.firstOrNull { it.id == id }; if (k == null) { Missing(); return }; var r by remember { mutableStateOf("") }
    Page { Item("🚩", k.type, "رقم ${k.id} • ${Repo.userOf(k.uid).name}", trail = { Pill(k.status) }); C { Text(k.t) }; if (k.f.isNotBlank()) FilesList(listOf(FileRef("مرفق", k.f)))
        if (k.reply.isNotBlank()) { H3("الرد:"); C { Text(k.reply) } }
        if (me.role == Role.ADMIN && k.status != "مغلق") { F("اكتب ردك", r, lines = 3) { r = it }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Button({ if (r.isNotBlank()) Repo.replyTicket(k, r, after()) }, Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF3B2D00))) { Text("إرسال الرد") }
                OutlinedButton({ Repo.closeTicket(k, after()) }, Modifier.weight(1f)) { Text("إغلاق") } } } } }

@Composable fun FbSub(me: User, id: Int?) { val r = Repo.reqs.firstOrNull { it.id == id }; if (r == null) { Missing(); return }
    var s by remember { mutableIntStateOf(5) }; var t by remember { mutableStateOf("") }
    Page { C { Text("${Repo.userOf(r.userId).name} — ${Repo.jobOf(r.jobId).title}") }; Muted("التقييم"); Row { (5 downTo 1).forEach { FilterChip(s == it, { s = it }, { Text("$it ⭐") }, Modifier.padding(2.dp)) } }
        F("ملاحظاتك على أداء الخريج", t, lines = 4) { t = it }
        Btn("إرسال التقييم") { Repo.rate(r, s, t, after { Repo.sub = null }) } } }

@Composable fun PerksSub(me: User) { val c = completeness(me)
    Page { C { Text("اكتمال بياناتك: $c%", fontWeight = FontWeight.Bold); LinearProgressIndicator(progress = { c / 100f }, Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Gold); Muted("حدّث بياناتك لفتح الميزات الحصرية")
        OutlinedButton({ Repo.sub = "edit" }, Modifier.fillMaxWidth()) { Text("تعديل البيانات") } }
        listOf(Triple("p1", "دورة تطوير الواجهات الأمامية", "8 ساعات تدريبية" to "🎓"), Triple("p2", "مهارات المقابلة الشخصية", "ورشة عملية" to "🎤"), Triple("p3", "المكتبة الرقمية", "آلاف الكتب والمراجع" to "📚")).forEach { (pid, t, p) ->
            val on = "${me.id}$pid" in Repo.enr; val lock = c < 80
            Item(if (lock) "🔒" else p.second, t, if (lock) "أكمل بياناتك لفتحها" else p.first, trail = { if (!lock) { if (on) Pill("تم التسجيل") else TextButton({ Repo.enroll(pid, after()) }) { Text("ابدأ") } } }) } } }

@Composable fun Empty(icon: String, title: String, text: String) = C { Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(icon, fontSize = 38.sp); Text(title, fontWeight = FontWeight.Bold); Muted(text) } }
@Composable fun BarRow(label: String, v: Int, max: Int) { Column(Modifier.padding(vertical = 5.dp)) { Row { Text(label, Modifier.weight(1f), fontSize = 13.sp); Text("$v", fontWeight = FontWeight.Bold) }
    LinearProgressIndicator(progress = { if (max == 0) 0f else (v.toFloat() / max).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 3.dp), color = Gold) } }
@Composable fun MyRep(me: User) { val g = me.role == Role.GRADUATE; val c = me.role == Role.COMPANY; val ids = Repo.jobs.filter { it.companyId == me.id }.map { it.id }
    val m = when { g -> Repo.reqs.filter { it.userId == me.id }; c -> Repo.reqs.filter { it.jobId in ids }; else -> Repo.reqs.toList() }
    val ok = m.count { it.status == "مقبول" }; val no = m.count { it.status == "مرفوض" }; val wait = m.size - ok - no
    Page { Stats(listOf(m.size to (if (g) "طلباتي" else if (c) "المتقدمون" else "كل الطلبات"), ok to "مقبول", wait to "قيد المراجعة"))
        if (g) {
            C { Text("اكتمال الملف الشخصي", fontWeight = FontWeight.ExtraBold); BarRow("البيانات المكتملة", completeness(me), 100); Muted(if (completeness(me) < 80) "أكمل بياناتك (المهارات، السيرة، الصورة) لفتح الميزات الحصرية." else "ملفك مكتمل — الميزات الحصرية مفتوحة.") }
            C { Text("نشاطك", fontWeight = FontWeight.ExtraBold); KV("الوثائق المطلوبة", "${Repo.docs.count { it.uid == me.id }}"); KV("المبادرات المسجّل بها", "${Repo.inits.count { me.id in it.parts }}")
                KV("المقترحات المرسلة", "${Repo.sugs.count { it.uid == me.id }}"); KV("بلاغات الدعم", "${Repo.tickets.count { it.uid == me.id }}"); KV("تقييمات الشركات", "${Repo.fbs.count { it.uid == me.id }}") }
            H3("آخر طلباتي"); if (m.isEmpty()) Muted("لم تقدّم على أي وظيفة بعد.") else m.takeLast(3).reversed().forEach { ReqRow(it) }
        } else if (c) {
            C { Text("وظائفي", fontWeight = FontWeight.ExtraBold); if (ids.isEmpty()) Muted("لم تنشر وظائف بعد.")
                Repo.jobs.filter { it.companyId == me.id }.forEach { j -> BarRow(j.title, Repo.reqs.count { it.jobId == j.id }, maxOf(1, m.size)) } }
            C { Text("القرارات", fontWeight = FontWeight.ExtraBold); KV("مقبول", "$ok"); KV("مرفوض", "$no"); KV("بانتظار القرار", "$wait"); KV("تقييمات أرسلتها", "${Repo.fbs.count { it.by == me.name }}") }
        } else {
            C { Text("المستخدمون", fontWeight = FontWeight.ExtraBold); Role.values().forEach { r -> BarRow(r.ar, Repo.users.count { it.role == r }, maxOf(1, Repo.users.size)) } }
            C { Text("النظام", fontWeight = FontWeight.ExtraBold); KV("إجمالي المستخدمين", "${Repo.users.size}"); KV("الوظائف", "${Repo.jobs.size}"); KV("الطلبات", "${m.size}"); KV("نسبة القبول", "${if (m.isEmpty()) 0 else ok * 100 / m.size}%")
                KV("طلبات الوثائق", "${Repo.docs.size}"); KV("إجمالي البلاغات", "${Repo.tickets.size}"); KV("المقترحات", "${Repo.sugs.size}"); KV("المبادرات", "${Repo.inits.size}"); KV("الشركاء", "${Repo.partners.size}") }
        } } }

@Composable fun Notes(me: User) = Page { val l = Repo.notes.filter { it.uid == me.id }
    if (l.isEmpty()) Muted("لا توجد إشعارات.") else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ Repo.readAll() }, Modifier.weight(1f)) { Text("تحديد الكل كمقروء", fontSize = 13.sp) }
        OutlinedButton({ Repo.ask("هل تريد مسح كل الإشعارات؟") { Repo.clearNotes() } }, Modifier.weight(1f)) { Text("مسح الكل", fontSize = 13.sp) } }
    l.forEach { n -> C(click = { Repo.readOne(n); n.link?.let { Repo.goLink(it) } }) { Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("🔔 " + n.t, fontWeight = if (n.read) FontWeight.Normal else FontWeight.ExtraBold); Muted(n.b); Muted(fmt(n.ts), 11) }; TextButton({ Repo.delNote(n) }) { Text("✕") } } } } }

@Composable fun AccountList(me: User) = Page {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Avatar(me, 84.dp)
        Text(me.name, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp)); Muted("${me.email} • ${me.role.ar}"); if (me.verified && me.role != Role.ADMIN) Pill(if (me.role == Role.COMPANY) "شريك معتمد من المعهد ✓" else if (me.role == Role.GRADUATE) "خريج معتمد من المعهد ✓" else "معتمد") }
    if (me.role == Role.INSTITUTE || me.role == Role.ADMIN) C { Row(verticalAlignment = Alignment.CenterVertically) { Image(painterResource(if (Repo.dark) R.drawable.logo_w else R.drawable.logo_n), null, Modifier.width(88.dp), contentScale = ContentScale.FillWidth); Spacer(Modifier.width(12.dp)); Column { Text("معهد مصر العالي للتجارة والحاسبات", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp); Muted("المنصورة — جمهورية مصر العربية") } } }
    Spacer(Modifier.height(10.dp)); Item("👤", "البيانات الأساسية", "كل بياناتك الشخصية", click = { Repo.sub = "basic" }); Item("✏️", "تعديل البيانات", "الصورة والسيرة ومعلومات الاتصال", click = { Repo.sub = "edit" })
    Item("🔒", "تغيير كلمة المرور", "تحديث كلمة المرور", click = { Repo.sub = "pw" }); Item("📈", "تقريري", "ملخص نشاطك", click = { Repo.sub = "myrep" }); Item("ℹ️", "عن البوابة", "الفكرة والأهداف", click = { Repo.sub = "about" }); Item("🛡️", "الخصوصية والأمان", "الصلاحيات وحماية البيانات", click = { Repo.sub = "privacy" })
    if (me.role == Role.GRADUATE) Item("🎓", "دورات ومكتبة", "ميزات حصرية", click = { Repo.sub = "perks" })
    Item("🚩", "الدعم والبلاغات", "أرسل بلاغًا أو استفسارًا وتابع الرد", click = { Repo.sub = "tk" }); Item("💬", "المحادثات", "رسائلك مع الشركات والخريجين", click = { Repo.sub = "inbox" })
    Item("🌐", if (Repo.lang == "ar") "English" else "العربية", "لغة التطبيق", click = { Repo.lang = if (Repo.lang == "ar") "en" else "ar" })
    Item(if (Repo.dark) "☀️" else "🌙", if (Repo.dark) "الوضع الفاتح" else "الوضع الداكن", click = { Repo.dark = !Repo.dark })
    Btn("تسجيل الخروج", false) { Repo.logout() } }

@Composable fun Basic(me: User) = Page { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Avatar(me, 84.dp) }; C { KV("الاسم الكامل", me.name); KV("البريد الإلكتروني", me.email); KV("الدور", me.role.ar); KV("رقم الهاتف", me.phone)
    if (me.role == Role.GRADUATE) { KV("القسم", me.major); KV("سنة التخرج", me.year); KV("المهارات", me.skills); KV("ملف السيرة الذاتية", me.cvFile) }
    if (me.role == Role.COMPANY) { KV("مجال العمل", me.field); KV("الموقع", me.loc); KV("وصف الشركة", me.desc) } }
    C { Muted("🔒 البيانات مشفّرة ومحمية بصلاحيات الوصول") } }
@Composable fun EditSub(me: User) {
    var n by remember { mutableStateOf(me.name) }; var p by remember { mutableStateOf(me.phone) }; var m by remember { mutableStateOf(me.major) }; var y by remember { mutableStateOf(me.year) }
    var s by remember { mutableStateOf(me.skills) }; var cv by remember { mutableStateOf(me.cv) }; var cf by remember { mutableStateOf(me.cvFile) }; var f by remember { mutableStateOf(me.field) }
    var l by remember { mutableStateOf(me.loc) }; var d by remember { mutableStateOf(me.desc) }; var err by remember { mutableStateOf("") }
    Page { PhotoSection(me); F("الاسم الكامل", n) { n = it }; F("رقم الهاتف", p) { p = it }
        if (me.role == Role.GRADUATE) { F("القسم", m) { m = it }; F("سنة التخرج", y) { y = it }; F("المهارات (مفصولة بفاصلة)", s) { s = it }; F("السيرة الذاتية", cv, lines = 4) { cv = it }; Slot("ملف السيرة الذاتية (PDF / Word)", false, cf) { cf = it.second; Repo.rememberCv(it.id) } }
        if (me.role == Role.COMPANY) { F("مجال العمل", f) { f = it }; F("الموقع", l) { l = it }; F("وصف الشركة", d, lines = 3) { d = it } }
        if (err.isNotEmpty()) Text(err, color = Bad, fontSize = 13.sp)
        Btn("حفظ التغييرات") {
            if (p.isNotBlank() && !Regex("^01\\d{9}$").matches(p.trim())) err = "رقم الهاتف غير صحيح (11 رقمًا يبدأ بـ 01)"
            else { err = ""; Repo.updateMe(me.copy(name = n.ifBlank { me.name }, phone = p.trim(), major = m, year = y, skills = s, cv = cv, cvFile = cf, field = f, loc = l, desc = d), after { Repo.sub = null }) } } }
}

@Composable fun PwSub(me: User) { var o by remember { mutableStateOf("") }; var n by remember { mutableStateOf("") }; var c by remember { mutableStateOf("") }; var e by remember { mutableStateOf("") }
    Page { F("كلمة المرور الحالية", o, true) { o = it }; F("كلمة المرور الجديدة", n, true) { n = it }; F("تأكيد كلمة المرور", c, true) { c = it }; if (e.isNotEmpty()) Text(e, color = Bad)
        Muted(Policy.PASSWORD_MSG, 12)
        Btn("حفظ كلمة المرور", on = !Repo.busy) { if (n != c) e = "كلمتا المرور غير متطابقتين" else Repo.changePassword(o, n) { r -> e = r ?: ""; if (r == null) Repo.sub = null } } } }

@Composable fun Chat(me: User) { var t by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(12.dp).imePadding()) {
        LazyColumn(Modifier.weight(1f)) { items(Repo.msgs) { (mine, txt) -> Row(Modifier.fillMaxWidth(), if (mine) Arrangement.Start else Arrangement.End) {
            Box(Modifier.padding(vertical = 4.dp).background(if (mine) Navy else MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp)).padding(10.dp)) { Text(txt, color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface) } } } }
        Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(t, { t = it }, Modifier.weight(1f), placeholder = { Text("اكتب سؤالك") }, shape = RoundedCornerShape(14.dp)); Spacer(Modifier.width(8.dp))
            Button({ if (t.isNotBlank()) { val q = t; Repo.msgs.add(true to q); t = ""; Repo.askBot(q) { r -> Repo.msgs.add(false to r) } } }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF3B2D00))) { Text("إرسال") } } } }
@Composable fun DmSub(me: User, pid: Int) { var t by remember { mutableStateOf("") }
    val l = Repo.dms.filter { (it.a == me.id && it.b == pid) || (it.a == pid && it.b == me.id) }
    Column(Modifier.fillMaxSize().padding(12.dp).imePadding()) { Row(verticalAlignment = Alignment.CenterVertically) { Avatar(Repo.userOf(pid), 36.dp); Spacer(Modifier.width(8.dp)); Text(Repo.userOf(pid).name, fontWeight = FontWeight.Bold) }
        LazyColumn(Modifier.weight(1f)) { items(l) { m -> val mine = m.a == me.id; Row(Modifier.fillMaxWidth(), if (mine) Arrangement.Start else Arrangement.End) {
            Box(Modifier.padding(vertical = 4.dp).background(if (mine) Navy else MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp)).padding(10.dp)) { Column {
                Text(m.t, color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface)
                Text(fmt(m.ts), fontSize = 10.sp, color = if (mine) Color.White.copy(.7f) else MaterialTheme.colorScheme.onSurface.copy(.55f)) } } } } }
        Row(verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(t, { t = it }, Modifier.weight(1f), placeholder = { Text("اكتب رسالة") }, shape = RoundedCornerShape(14.dp)); Spacer(Modifier.width(8.dp))
            Button({ if (t.isNotBlank()) { Repo.sendDm(pid, t, after()); t = "" } }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF3B2D00))) { Text("إرسال") } } } }



fun fmt(ts: Long): String = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date(ts))
fun lt(a: String, e: String): String = if (Repo.lang == "en") e else a

@Composable fun Overlays() {
    val t = Repo.toastMsg
    LaunchedEffect(t) { if (t != null) { kotlinx.coroutines.delay(2300); if (Repo.toastMsg == t) Repo.toastMsg = null } }
    Box(Modifier.fillMaxSize()) { if (Repo.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = Gold); if (t != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp).background(Color(0xFF1C2A47), RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 10.dp)) { Text(t, color = Color.White, fontSize = 14.sp) } }
    Repo.confirm?.let { (m, f) -> AlertDialog({ Repo.confirm = null }, confirmButton = { TextButton({ Repo.confirm = null; f() }) { Text("تأكيد") } }, dismissButton = { TextButton({ Repo.confirm = null }) { Text("إلغاء") } }, text = { Text(m) }) }
}

@Composable fun UsersTab() { var q by remember { mutableStateOf("") }; var r by remember { mutableStateOf<Role?>(null) }
    Page { F("ابحث بالاسم أو البريد", q) { q = it }
        Row(Modifier.horizontalScroll(rememberScrollState())) { FilterChip(r == null, { r = null }, { Text("الكل") }, Modifier.padding(end = 4.dp)); Role.values().forEach { x -> FilterChip(r == x, { r = x }, { Text(x.ar) }, Modifier.padding(end = 4.dp)) } }
        val l = Repo.users.filter { (r == null || it.role == r) && (q.isBlank() || (it.name + " " + it.email).contains(q, true)) }
        if (l.isEmpty()) Muted("لا يوجد مستخدمون مطابقون.")
        l.forEach { u -> AItem(u, u.email + if (u.sus) " • موقوف" else "", trail = { Pill(u.role.ar) }, click = { Repo.sub = "ud:${u.id}" }) } } }

@Composable fun MatchCard(me: User, j: Job) { val have = Repo.tok(me.skills); val need = Repo.tok(j.skills).toList(); val ok = need.filter { it in have }; val miss = need.filter { it !in have }; val sc = Repo.score(me, j)
    C { Row { Text("مدى توافقك مع الوظيفة", Modifier.weight(1f), fontWeight = FontWeight.Bold); Pill("$sc%") }
        LinearProgressIndicator(progress = { sc / 100f }, Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Gold)
        Muted("✅ مهاراتك المطابقة: " + (if (ok.isEmpty()) "لا شيء" else ok.joinToString("، "))); Muted("➕ مهارات ينقصك: " + (if (miss.isEmpty()) "لا شيء" else miss.joinToString("، "))) } }

@Composable fun InboxSub(me: User) { val last = LinkedHashMap<Int, Dm>(); Repo.dms.filter { it.a == me.id || it.b == me.id }.forEach { last[if (it.a == me.id) it.b else it.a] = it }
    val pool = Repo.users.filter { u -> u.id != me.id && u.role != Role.ADMIN && u.id !in last.keys && (me.role == Role.ADMIN || me.role == Role.INSTITUTE || (if (me.role == Role.GRADUATE) u.role != Role.GRADUATE else u.role != Role.COMPANY)) }
    Page { if (last.isEmpty()) Empty("💬", "لا توجد محادثات بعد", "ابدأ محادثة جديدة من القائمة أدناه أو من تفاصيل أي طلب.")
        last.entries.reversed().forEach { (p, m) -> Item("💬", Repo.userOf(p).name, m.t.take(70), trail = { Muted(fmt(m.ts), 11) }, click = { Repo.sub = "dm:$p" }) }
        H3("ابدأ محادثة جديدة"); if (pool.isEmpty()) Muted("لا توجد جهات متاحة للمراسلة حاليًا.")
        pool.forEach { u -> AItem(u, u.role.ar + if (u.verified) " • معتمد" else "", click = { Repo.sub = "dm:${u.id}" }) } } }

@Composable fun Num(items: List<String>) = C { items.forEachIndexed { i, x -> Text("${i + 1}. $x", Modifier.padding(vertical = 4.dp), fontSize = 14.sp) } }
@Composable fun Bul(items: List<String>) = C { items.forEach { x -> Text("• $x", Modifier.padding(vertical = 3.dp), fontSize = 14.sp) } }

@Composable fun AboutSub() = Page {
    C { Text(lt("البوابة الرقمية المركزية", "Central Digital Gateway"), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        Muted(lt("بوابة رقمية مركزية ومستقلة تهدف إلى تعزيز التواصل والتفاعل بين المعهد ومحيطها الداخلي والخارجي، مع تقديم حلول ذكية لإدارة المبادرات المجتمعية وربط الخريجين بسوق العمل بطريقة منظمة وشفافة.",
            "A central, independent digital gateway that strengthens communication between the institute and its internal and external community, with smart solutions to manage community initiatives and connect graduates with the job market in an organised and transparent way.")) }
    H3(lt("الأهداف", "Goals"))
    Num(if (Repo.lang == "en") listOf("A permanent digital bridge between the institute and its graduates to boost employment, exchange expertise and develop curricula according to market needs.", "Save staff time and effort by automating replies and offering instant self-service.", "Strengthen communication between the institute, graduates and external institutions.", "Manage academic, cultural, sports and social events and initiatives centrally.")
        else listOf("بناء جسر رقمي دائم بين المؤسسة والخريجين لتعزيز فرص التوظيف وتبادل الخبرات وتطوير المناهج بناءً على متطلبات سوق العمل.", "توفير وقت وجهد الموظفين عبر أتمتة الردود وتقديم خدمات ذاتية فورية.", "تعزيز التواصل بين المعهد والخريجين والمؤسسات الخارجية.", "إدارة الفعاليات والمبادرات الأكاديمية والثقافية والرياضية والاجتماعية بشكل مركزي."))
    H3(lt("المشاكل التي تعالجها", "Problems it solves"))
    Bul(if (Repo.lang == "en") listOf("Weak communication with graduates and the community.", "Difficulty organising events and initiatives.", "No documentation of volunteer projects and partnerships.", "No official channel for proposals and initiatives.", "Lack of data analysis for decisions.", "No information about the impact of initiatives.")
        else listOf("ضعف التواصل مع الخريجين والمجتمع.", "صعوبة تنظيم الفعاليات والمبادرات.", "عدم توثيق المشاريع التطوعية والشراكات.", "غياب قنوات رسمية لتلقي المقترحات والمبادرات.", "نقص تحليل البيانات لاتخاذ القرارات.", "غياب معلومات عن تأثير المبادرات."))
    H3(lt("الفائدة الاستراتيجية", "Strategic benefits"))
    Bul(if (Repo.lang == "en") listOf("Higher ranking: effective communication with graduates is a strong global indicator.", "Academic development: market feedback on graduate performance improves study plans.", "Employment support: direct links with employers reduce graduate unemployment.")
        else listOf("رفع التصنيف: التواصل الفعال مع الخريجين مؤشر عالمي قوي.", "التطوير الأكاديمي: تغذية راجعة من سوق العمل لتطوير الخطط الدراسية.", "دعم التوظيف: ربط مباشر مع أصحاب العمل لتقليل البطالة بين الخريجين."))
    Muted(lt("معهد مصر العالي للتجارة والحاسبات بالمنصورة", "Egypt Higher Institute of Commerce & Computers, Mansoura") + " • v1.0")
}

@Composable fun PrivacySub() = Page {
    H3(lt("حماية بياناتك", "Protecting your data"))
    Bul(if (Repo.lang == "en") listOf("The design relies on encrypted connections, encrypted storage and hashed passwords (passwords are hashed with PBKDF2 on the server and never stored in the app).", "Uploaded files are visible only to authorised people.", "Your data is never shared with any external party.")
        else listOf("يعتمد التصميم على اتصال مشفّر وتخزين مشفّر وتجزئة كلمات المرور (كلمات المرور مجزّأة بـ PBKDF2 على السيرفر ولا تُخزَّن في التطبيق).", "الملفات المرفوعة تظهر للجهات المصرّح لها فقط.", "لا تُشارَك بياناتك مع أي جهة خارجية."))
    H3(lt("صلاحيات الوصول", "Access permissions"))
    Bul(if (Repo.lang == "en") listOf("Graduate: own profile, requests, documents and chats only.", "Company: own jobs and the applicants who applied to them.", "Institute / Admin: graduates’ data, reports, initiatives and partners.", "System admin: users and permissions, document requests, support tickets and reports.")
        else listOf("الخريج: ملفه وطلباته ووثائقه ومحادثاته فقط.", "الشركة: وظائفها والمتقدمون عليها فقط.", "المعهد / الإدارة: بيانات الخريجين والتقارير والمبادرات والشركاء.", "مدير النظام: المستخدمون والصلاحيات وطلبات الوثائق والدعم والتقارير."))
    H3(lt("تحكّمك في بياناتك", "Your control"))
    Bul(if (Repo.lang == "en") listOf("Edit your information any time from “Account”.", "Change your password regularly.", "Contact “Support & reports” to request account deletion.")
        else listOf("عدّل بياناتك في أي وقت من «حسابي».", "غيّر كلمة المرور بشكل دوري.", "تواصل مع «الدعم والبلاغات» لطلب حذف الحساب."))
}

// ---------- الصورة الشخصية (تعديل البيانات) ----------
@Composable fun PhotoSection(me: User) {
    val ctx = LocalContext.current; var err by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) { val (b, e) = Media.avatar(ctx, u); if (b == null) err = e ?: "تعذر قراءة الصورة" else { err = ""; Repo.setAvatar(b, after()) } } }
    C { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(me, 96.dp)
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            Button({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !Repo.busy, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF3B2D00))) { Text("📷 اختيار صورة") }
            if (me.avatarV > 0) OutlinedButton({ err = ""; Repo.removeAvatar(after()) }, enabled = !Repo.busy) { Text("إزالة الصورة") } }
        if (err.isNotEmpty()) Text(err, color = Bad, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(8.dp))
        Muted("• الصيغ المسموحة: JPG / PNG / WEBP\n• الحد الأقصى للحجم: 2 ميجابايت\n• تُقصّ تلقائيًا بشكل دائري وتُصغَّر إلى 512 بكسل\n• تُختار من معرض الصور بدون أي صلاحيات تخزين\n• تظهر للمعهد وللشركات التي تقدّمت إليها وفي المحادثات", 12) } }
}

// ---------- إعلانات المعهد ----------
@Composable fun AnnounceSub(me: User) { val stf = Repo.isStaff(me)
    var t by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }; var aud by remember { mutableStateOf("all") }
    val l = Repo.anns.filter { stf || it.aud == "all" || it.aud == me.role.api }
    Page { if (l.isEmpty()) Muted("لا توجد إعلانات حاليًا.")
        l.forEach { a -> C { Row(verticalAlignment = Alignment.CenterVertically) { Text("📢 " + a.t, Modifier.weight(1f), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp); if (stf) Pill(when (a.aud) { "graduate" -> "الخريجون"; "company" -> "الشركات"; else -> "الجميع" }) }
            Text(a.b, Modifier.padding(vertical = 6.dp)); Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Muted(fmt(a.ts), 11) }
                if (stf) TextButton({ Repo.ask("هل تريد حذف هذا الإعلان؟") { Repo.deleteAnn(a, after()) } }) { Text("حذف", color = Bad) } } } }
        if (stf) { H3("نشر إعلان جديد"); F("عنوان الإعلان", t) { t = it }; F("نص الإعلان", b, lines = 4) { b = it }; Muted("الفئة المستهدفة")
            Row { listOf("all" to "الجميع", "graduate" to "الخريجون", "company" to "الشركات").forEach { (k, v) -> FilterChip(aud == k, { aud = k }, { Text(v) }, Modifier.padding(2.dp)) } }
            Btn("نشر الإعلان", on = !Repo.busy) { Repo.announce(t, b, aud, after { t = ""; b = "" }) } } } }

// ---------- اعتماد الشركات (المعهد) ----------
@Composable fun ApprovalsSub(me: User) {
    val cs = Repo.users.filter { it.role == Role.COMPANY }.sortedBy { it.verified }
    Page { Stats(listOf(cs.count { !it.verified } to "بانتظار الاعتماد", cs.count { it.verified } to "معتمدة"))
        if (cs.isEmpty()) Muted("لا توجد شركات مسجّلة.")
        cs.forEach { u -> C { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(u.name, fontWeight = FontWeight.Bold); Muted("${u.field.ifBlank { "—" }} • ${u.loc.ifBlank { "—" }}\n${u.email}") }; Pill(if (u.verified) "نشط" else "قيد المراجعة") }
            if (u.desc.isNotBlank()) Muted(u.desc)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
                if (!u.verified) Button({ Repo.verify(u, true, after()) }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Ok)) { Text("اعتماد") }
                else OutlinedButton({ Repo.ask("إلغاء اعتماد هذه الشركة؟") { Repo.verify(u, false, after()) } }, Modifier.weight(1f)) { Text("إلغاء الاعتماد") }
                OutlinedButton({ Repo.sub = "dm:${u.id}" }, Modifier.weight(1f)) { Text("💬 مراسلة") } } } } }
}

/** نسبة اكتمال ملف الخريج (يستخدمها أكثر من شاشة). */
fun completeness(u: User): Int = Repo.completeness(u)
