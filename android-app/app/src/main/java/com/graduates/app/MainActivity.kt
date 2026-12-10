@file:OptIn(ExperimentalMaterial3Api::class)
package com.graduates.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.List as ListIcon
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi

val Navy = Color(0xFF2A4A85); val Navy2 = Color(0xFF203C70); val Gold = Color(0xFFEEBB3F); val GoldL = Color(0xFFFBF0D2)
val Ok = Color(0xFF1A9A55); val Bad = Color(0xFFD04545)

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (!Integrity.ok(this)) { finishAffinity(); return }          // توقيع غير مطابق = نسخة معدّلة
        if (!BuildConfig.DEBUG) window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
        Repo.configure(BuildConfig.API_BASE_URL, PrefsPersist(applicationContext), CoroutineScope(SupervisorJob() + Dispatchers.Default), Dispatchers.Main)
        setContent {
            val cs = if (Repo.dark) darkColorScheme(primary = Gold, onPrimary = Color.Black, background = Color(0xFF0B1431), surface = Color(0xFF13204A), onSurface = Color(0xFFE9EDF8), onBackground = Color(0xFFE9EDF8))
            else lightColorScheme(primary = Navy, background = Color(0xFFF3F6FB), surface = Color.White, onSurface = Color(0xFF1A2447), onBackground = Color(0xFF1A2447))
            MaterialTheme(colorScheme = cs) { CompositionLocalProvider(LocalLayoutDirection provides if (Repo.lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize()) { when { Repo.splash -> Splash(); Repo.me == null -> Auth(); else -> Shell(Repo.me!!) }; Overlays() }
                }
            } }
        }
    }
}

// ---------- مكونات مشتركة ----------
class Arc(val ry: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { ry.toPx() }.coerceAtMost(size.height / 2)
        return Outline.Generic(Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height - r)
            arcTo(Rect(0f, size.height - 2 * r, size.width, size.height), 0f, 180f, false); close() })
    }
}
@Composable fun Banner(content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxWidth().background(Gold, Arc(26.dp))) {
    Box(Modifier.fillMaxWidth().padding(bottom = 5.dp).clip(Arc(26.dp)).background(Brush.verticalGradient(listOf(Navy, Navy2)))
        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 26.dp).heightIn(min = 58.dp), content = content)
}
@Composable fun Hd(title: String, onBack: (() -> Unit)? = null) = Banner {
    Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center))
    if (onBack != null) Text(if (Repo.lang == "ar") "→" else "←", color = Color.White, fontSize = 24.sp, modifier = Modifier.align(Alignment.CenterStart).clickable { onBack() })
}
@Composable fun Page(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), content = content)
@Composable fun C(click: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.fillMaxWidth().padding(vertical = 4.dp).then(if (click != null) Modifier.clickable { click() } else Modifier),
    shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) { Column(Modifier.padding(13.dp), content = content) }
@Composable fun Btn(t: String, gold: Boolean = true, on: Boolean = true, click: () -> Unit) = Button(click, Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(top = 6.dp), enabled = on, shape = RoundedCornerShape(14.dp),
    colors = ButtonDefaults.buttonColors(containerColor = if (gold) Gold else Navy, contentColor = if (gold) Color(0xFF3B2D00) else Color.White)) { Text(t, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp) }
@Composable fun Pill(t: String) {
    val (bg, fg) = when (t) { "مقبول", "تم التوظيف", "تم الرد", "مغلق", "تم التسجيل", "نشط" -> Ok to Color.White; "مرفوض" -> Bad to Color.White; else -> Gold to Color(0xFF3B2D00) }
    Box(Modifier.background(bg, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 3.dp)) { Text(t, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}
@Composable fun F(l: String, v: String, pw: Boolean = false, lines: Int = 1, on: (String) -> Unit) = OutlinedTextField(v, on, Modifier.fillMaxWidth().padding(vertical = 4.dp), label = { Text(l) },
    shape = RoundedCornerShape(14.dp), singleLine = lines == 1, minLines = lines, visualTransformation = if (pw) PasswordVisualTransformation() else VisualTransformation.None)
@Composable fun H3(t: String) = Row(Modifier.padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.width(4.dp).height(18.dp).background(Gold)); Spacer(Modifier.width(8.dp)); Text(t, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp) }
@Composable fun Muted(t: String, fs: Int = 13) = Text(t, fontSize = fs.sp, color = MaterialTheme.colorScheme.onSurface.copy(.78f))
@Composable fun Missing() = Page { Text("غير موجود") }
data class Tile(val e: String, val l: String, val f: () -> Unit)
@Composable fun Grid(ts: List<Tile>) = ts.chunked(3).forEach { row ->
    Row(Modifier.fillMaxWidth()) {
        row.forEach { t -> Card(Modifier.weight(1f).padding(4.dp).clickable { t.f() }, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(46.dp).background(GoldL, RoundedCornerShape(12.dp)), Alignment.Center) { Text(t.e, fontSize = 22.sp) }
                Spacer(Modifier.height(6.dp)); Text(t.l, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            } } }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
    }
}
@Composable fun Stats(s: List<Pair<Int, String>>) = Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.spacedBy(10.dp)) {
    s.forEach { (n, l) -> Card(Modifier.weight(1f), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$n", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = if (Repo.dark) Gold else Navy); Muted(l) } } }
}
@Composable fun Item(icon: String, title: String, sub: String = "", trail: (@Composable () -> Unit)? = null, click: (() -> Unit)? = null) = C(click) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).background(GoldL, RoundedCornerShape(12.dp)), Alignment.Center) { Text(icon, fontSize = 18.sp) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp); if (sub.isNotBlank()) Muted(sub) }
        if (trail != null) { Spacer(Modifier.width(6.dp)); trail() }
        if (click != null) Text(if (Repo.lang == "ar") "‹" else "›", fontSize = 22.sp)
    }
}
@Composable fun Slot(label: String, req: Boolean, value: String, onPick: (FileRef) -> Unit) {
    val ctx = LocalContext.current; var up by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) { val (f, err) = Media.file(ctx, u)
            if (f == null) Repo.toast(err ?: "تعذر قراءة الملف") else { up = true
                Repo.upload(f.name, f.bytes) { id, e -> up = false; if (e != null) Repo.toast(e) else onPick(FileRef(label, f.name, id)) } } }
    }
    C { Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.CenterVertically) { Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp); Spacer(Modifier.width(6.dp)); Pill(if (req) "مطلوب" else "اختياري") }
            Muted(if (up) "جارٍ الرفع…" else value.ifBlank { "لم يُرفع" }) }
        OutlinedButton({ pick.launch("*/*") }, enabled = !up) { Text("📎 رفع") } } }
}
@Composable fun Timeline(steps: List<Pair<String, Boolean>>, bad: Boolean) = C {
    steps.forEachIndexed { i, (l, on) -> Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(if (!on) Color.Transparent else if (bad && i == 2) Bad else Ok).border(2.dp, if (on) Color.Transparent else Color.Gray.copy(.4f), CircleShape), Alignment.Center) {
            if (on) Text(if (bad && i == 2) "✕" else "✓", color = Color.White, fontSize = 12.sp) }
        Spacer(Modifier.width(10.dp)); Text(l, fontWeight = FontWeight.Bold) } }
}
@Composable fun FilesList(f: Files) { val ctx = LocalContext.current
    if (f.isEmpty()) Muted("لا توجد مرفقات.") else f.forEach { x -> Item("📎", x.first, x.second, click = if (x.id > 0) ({ Repo.download(x.id) { b, e -> if (b != null) Media.open(ctx, x.second, b) else Repo.toast(e ?: "تعذر التنزيل") } }) else null) } }
@Composable fun KV(k: String, v: String) { if (v.isNotBlank()) Row(Modifier.padding(vertical = 4.dp)) { Box(Modifier.width(110.dp)) { Muted(k) }; Text(v, fontWeight = FontWeight.Bold, fontSize = 14.sp) } }
@Composable fun HChip(t: String, click: () -> Unit) = Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(.15f)).clickable { click() }, Alignment.Center) {
    Text(t, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
@Composable fun DocIcon(c: Color) = Canvas(Modifier.size(22.dp)) {
    val w = size.width; val s = Stroke(2.dp.toPx())
    drawRoundRect(c, Offset(w * .2f, w * .08f), Size(w * .6f, w * .84f), CornerRadius(3.dp.toPx()), style = s)
    drawLine(c, Offset(w * .33f, w * .45f), Offset(w * .67f, w * .45f), 2.dp.toPx()); drawLine(c, Offset(w * .33f, w * .65f), Offset(w * .67f, w * .65f), 2.dp.toPx())
}
@Composable fun NavIcon(i: Int, tint: Color, badge: Boolean) {
    when (i) {
        0 -> Icon(Icons.Outlined.Home, null, tint = tint)
        1 -> Icon(Icons.Outlined.ListIcon, null, tint = tint)
        2 -> DocIcon(tint)
        3 -> BadgedBox(badge = { if (badge) Badge(containerColor = Bad) }) { Icon(Icons.Outlined.Notifications, null, tint = tint) }
        else -> Text("•••", color = tint, fontWeight = FontWeight.ExtraBold)
    }
}

// ---------- البداية والدخول ----------
class ArcTop(val ry: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { ry.toPx() }.coerceAtMost(size.height / 2)
        return Outline.Generic(Path().apply { moveTo(0f, size.height); lineTo(0f, r); arcTo(Rect(0f, 0f, size.width, 2 * r), 180f, 180f, false); lineTo(size.width, size.height); close() })
    }
}
// صورة المبنى بحافة علوية مقوّسة وخط ذهبي (عكس خط الهيدر)
// صورة المبنى ثابتة أسفل الصفحة وملتحمة بالخلفية (تلاشٍ ناعم من الأعلى)
@Composable fun BuildingFixed(h: Dp) = Box(Modifier.fillMaxWidth().height(h)) {
    Image(painterResource(R.drawable.building), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxWidth().fillMaxHeight(.42f).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background, Color.Transparent))))
}

@Composable fun Splash() {
    LaunchedEffect(Unit) { delay(5000); Repo.splash = false }
    Box(Modifier.fillMaxSize().background(Color(0xFF2A4A85))) {
        Image(painterResource(R.drawable.splash_bg), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xD9344E8A), Color(0xE3283E74), Color(0xEB203464)))))
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo_glow), null, Modifier.width(210.dp), contentScale = ContentScale.FillWidth)
            Text("معهد مصر العالي\nللتجارة والحاسبات بالمنصورة", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Box(Modifier.padding(top = 14.dp, bottom = 16.dp).width(170.dp).height(2.dp).background(Gold))
            Text("البوابة الرقمية المركزية", color = Gold, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Text("فرص العمل والتواصل في مكان واحد", color = Color(0xFFCFD9F7), fontSize = 14.sp)
            Spacer(Modifier.height(38.dp))
            CircularProgressIndicator(color = Gold, trackColor = Color.White.copy(.22f), strokeWidth = 4.dp, modifier = Modifier.size(42.dp))
        }
    }
}

@Composable fun PF(l: String, v: String, icon: String, pw: Boolean = false, on: (String) -> Unit) = OutlinedTextField(v, on, Modifier.fillMaxWidth().padding(vertical = 4.dp),
    placeholder = { Text(l) }, singleLine = true, shape = RoundedCornerShape(50), trailingIcon = { Text(icon) }, visualTransformation = if (pw) PasswordVisualTransformation() else VisualTransformation.None)

@Composable fun DemoAccounts(fill: (Role, String, String) -> Unit) = C {
    Text("🧪 حسابات التجربة (اضغط للتعبئة)", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
    Repo.demoAccounts.forEach { (r, e, p) -> Row(Modifier.fillMaxWidth().clickable { fill(r, e, p) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Pill(r.ar); Spacer(Modifier.width(8.dp)); Column { Text(e, fontSize = 12.sp, fontWeight = FontWeight.SemiBold); Muted(p, 11) } } }
}

@Composable fun Auth() {
    val prefs = LocalContext.current.getSharedPreferences("gp", 0)
    var reg by remember { mutableStateOf(false) }; var fp by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }; var email by remember { mutableStateOf(prefs.getString("email", "") ?: "") }
    var pass by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    var rm by remember { mutableStateOf(prefs.contains("email")) }; var acct by remember { mutableStateOf(Role.GRADUATE) }
    var fe by remember { mutableStateOf("") }; var fc by remember { mutableStateOf("") }; var np by remember { mutableStateOf("") }; var np2 by remember { mutableStateOf("") }; var fer by remember { mutableStateOf("") }
    BackHandler(enabled = reg || fp > 0) { if (fp > 0) fp = 0 else reg = false }
    fun step() {
        fun fail(m: String?) { fer = m ?: "" }
        when (fp) {
            1 -> Repo.forgot(fe) { e, _ -> if (e != null) fail(e) else { fer = ""; fp = 2 } }      // رسالة محايدة: لا نكشف وجود البريد
            2 -> Repo.verifyCode(fe, fc) { e -> if (e != null) fail(e) else { fer = ""; fp = 3 } }
            3 -> if (np != np2) fail("كلمتا المرور غير متطابقتين") else Repo.resetPassword(fe, np) { e -> if (e != null) fail(e) else { fer = ""; fp = 4 } }
            else -> fp = 0
        }
    }
    if (fp > 0) AlertDialog({ fp = 0 }, confirmButton = { TextButton({ step() }) { Text(when (fp) { 1 -> "إرسال رمز التأكيد"; 2 -> "تأكيد"; 3 -> "حفظ كلمة المرور"; else -> "حسنًا" }) } },
        dismissButton = { if (fp < 4) TextButton({ fp = 0 }) { Text("إلغاء") } },
        title = { Text(when (fp) { 1 -> "استرداد كلمة المرور"; 2 -> "رمز التأكيد"; 3 -> "كلمة مرور جديدة"; else -> "اكتمل" }) },
        text = { Column {
            when (fp) {
                1 -> { Muted("أدخل بريدك الإلكتروني وسنرسل لك رمز تأكيد."); F("البريد الإلكتروني", fe) { fe = it } }
                2 -> { Muted(if (Repo.online) "إن كان البريد مسجّلًا لدينا فسيصلك رمز تأكيد مكوّن من 6 أرقام." else "إن كان البريد مسجّلًا لدينا فسيصلك رمز تأكيد. (وضع التجربة: الرمز 482915)"); F("أدخل الرمز المكوّن من 6 أرقام", fc) { fc = it } }
                3 -> { Muted(Policy.PASSWORD_MSG, 12); F("كلمة المرور الجديدة", np, true) { np = it }; F("تأكيد كلمة المرور", np2, true) { np2 = it } }
                else -> Text("تم تغيير كلمة المرور. يمكنك تسجيل الدخول الآن.")
            }
            if (fer.isNotEmpty()) Text(fer, color = Bad, fontSize = 13.sp) } })
    Column(Modifier.fillMaxSize()) {
        Banner { Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            HChip(if (Repo.dark) "☀️" else "🌙") { Repo.dark = !Repo.dark }
            Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(.18f)).clickable { Repo.lang = if (Repo.lang == "ar") "en" else "ar" }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(if (Repo.lang == "ar") "English" else "عربي", color = Color.White, fontSize = 12.sp) } } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(if (Repo.dark) R.drawable.logo_w else R.drawable.logo_n), null, Modifier.width(170.dp), contentScale = ContentScale.FillWidth)
            Text("معهد مصر العالي\nللتجارة والحاسبات بالمنصورة", color = if (Repo.dark) Color.White else Navy, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            if (reg) PF("الاسم / اسم الشركة", name, "👤") { name = it }
            PF("البريد الإلكتروني", email, "✉️") { email = it }; PF("كلمة المرور", pass, "🔒", true) { pass = it }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.Start) { Row(Modifier.border(1.5.dp, Color(0xFFD5DBE8), RoundedCornerShape(12.dp)).padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(rm, { rm = it }, colors = CheckboxDefaults.colors(checkedColor = Navy)); Text("تذكرني", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) } }
            (if (reg) listOf(Role.GRADUATE, Role.COMPANY) else Role.values().toList()).chunked(2).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.Center) {
                row.forEach { r -> Row(Modifier.clickable { acct = r }.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(acct == r, { acct = r }, colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF1A73E8))); Text(r.ar, fontSize = 14.sp) } } } }
            if (err.isNotEmpty()) Text(err, color = Bad, fontSize = 13.sp)
            Btn(if (Repo.busy) "…" else if (reg) "تسجيل" else "دخول ←", false, on = !Repo.busy) {
                if (reg) Repo.register(name, email, pass, if (acct == Role.COMPANY) Role.COMPANY else Role.GRADUATE) { err = it ?: "" }
                else Repo.login(email, pass, acct) { e -> err = e ?: ""; if (e == null) { if (rm) prefs.edit().putString("email", email).apply() else prefs.edit().remove("email").apply() } }
            }
            if (!Repo.online && !reg) DemoAccounts { r, e, p -> acct = r; email = e; pass = p }
            Row { if (!reg) TextButton({ fe = email; fc = ""; np = ""; np2 = ""; fer = ""; fp = 1 }) { Text("نسيت كلمة المرور؟", fontSize = 13.sp) }
                TextButton({ reg = !reg; err = ""; if (reg) acct = Role.GRADUATE }) { Text(if (reg) "لدي حساب" else "إنشاء حساب جديد", fontSize = 13.sp) } }
        }
        BuildingFixed(150.dp)
    }
}

// ---------- الهيكل ----------
@Composable fun HomeBanner(me: User) {
    val unread = Repo.notes.any { it.uid == me.id && !it.read }
    Banner { Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row { HChip(if (Repo.lang == "ar") "EN" else "ع") { Repo.lang = if (Repo.lang == "ar") "en" else "ar" }; Spacer(Modifier.width(8.dp)); HChip(if (Repo.dark) "☀️" else "🌙") { Repo.dark = !Repo.dark } }
            Box { HChip("🔔") { Repo.go(3) }; if (unread) Box(Modifier.size(9.dp).clip(CircleShape).background(Bad).align(Alignment.TopEnd)) }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(me, 52.dp)
            Spacer(Modifier.width(10.dp))
            Column { Text("مرحبًا،", color = Color.White.copy(.85f), fontSize = 12.sp); Text(Policy.greeting(me), color = Color.White, fontWeight = FontWeight.ExtraBold); if (me.verified && me.role != Role.ADMIN) Text(when (me.role) { Role.GRADUATE -> "خريج معتمد من المعهد ✓"; Role.COMPANY -> "شريك معتمد من المعهد ✓"; else -> "" }, color = Gold, fontSize = 11.sp) }
        }
    } }
}

fun subTitle(s: String): String = when (s.substringBefore(':')) {
    "chat" -> "المساعد الذكي"; "rec" -> "ترشيحات ذكية"; "post" -> if (s.contains(':')) "تعديل وظيفة" else "نشر وظيفة"; "doc" -> "طلب وثيقة"; "docs" -> "طلبات الوثائق"; "dd", "rq" -> "تفاصيل الطلب"
    "sug" -> "المقترحات"; "init" -> "المبادرات والفعاليات"; "imp" -> "تأثير المبادرات"; "perf" -> "أداء الخريجين"; "rep" -> "تقارير الأداء"; "partners" -> "الشركاء والجمعيات"
    "tk" -> "الدعم والبلاغات"; "tkd" -> "تفاصيل البلاغ"; "dm" -> "محادثة"; "fb" -> "تقييم الخريج"; "ud" -> "بيانات المستخدم"; "ge" -> "تعديل بيانات الخريج"
    "announce" -> "إعلانات المعهد"; "approvals" -> "اعتماد الشركات"; "basic" -> "البيانات الأساسية"; "edit" -> "تعديل البيانات"; "pw" -> "تغيير كلمة المرور"; "perks" -> "دورات ومكتبة رقمية"; "myrep" -> "تقريري"; "inbox" -> "المحادثات"; "about" -> "عن البوابة"; "privacy" -> "الخصوصية والأمان"; else -> s
}

@Composable fun Shell(me: User) {
    val tabs = when (me.role) {
        Role.GRADUATE -> listOf("الرئيسية", "الوظائف", "طلباتي", "الإشعارات", "حسابي")
        Role.COMPANY -> listOf("الرئيسية", "وظائفي", "الطلبات", "الإشعارات", "حسابي")
        Role.INSTITUTE -> listOf("الرئيسية", "الخريجون", "التقارير", "الإشعارات", "حسابي")
        Role.ADMIN -> listOf("الرئيسية", "المستخدمون", "الدعم", "الإشعارات", "حسابي")
    }
    val sub = Repo.sub
    LaunchedEffect(sub, Repo.tab) { val k = if (sub != null) sub.substringBefore(':') else tabKey(me.role, Repo.tab); if (k in services(me).map { it.key }) Repo.track(k) }
    BackHandler(enabled = sub != null || Repo.tab != 0) { if (Repo.sub != null) Repo.sub = null else Repo.tab = 0 }
    val unread = Repo.notes.any { it.uid == me.id && !it.read }
    val selC = if (Repo.dark) Gold else Navy; val grey = Color(0xFF7B849C)
    Scaffold(
        topBar = { if (sub != null) Hd(subTitle(sub)) { Repo.sub = null } else if (Repo.tab == 0) HomeBanner(me) else Hd(tabs[Repo.tab]) { Repo.tab = 0 } },
        bottomBar = { NavigationBar(containerColor = MaterialTheme.colorScheme.surface) { tabs.forEachIndexed { i, l -> val sel = sub == null && Repo.tab == i
            NavigationBarItem(selected = sel, onClick = { Repo.go(i) }, icon = { NavIcon(i, if (sel) selC else grey, unread && i == 3) },
                label = { Text(l, fontSize = 12.sp, maxLines = 1, fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Normal) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent, selectedIconColor = selC, selectedTextColor = selC, unselectedIconColor = grey, unselectedTextColor = grey)) } } }
    ) { pad -> Box(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // كل شاشة تُرسم داخل مفتاح خاص بها وبلون محتوى صريح حتى لا تظهر أي صفحة فارغة
        key(sub ?: "tab${Repo.tab}") { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            if (sub != null) Sub(me, sub) else Tab(me, tabs[Repo.tab]) } } } }
}

@Composable fun Home(me: User) {
    val g = me.role == Role.GRADUATE; val c = me.role == Role.COMPANY
    val ids = Repo.jobs.filter { it.companyId == me.id }.map { it.id }
    val rs = when { g -> Repo.reqs.filter { it.userId == me.id }; c -> Repo.reqs.filter { it.jobId in ids }; else -> Repo.reqs.toList() }
    val stats = if (g || c) listOf((if (g) rs.size else ids.size) to (if (g) "كل الطلبات" else "وظائفي"), rs.count { it.status == "قيد المراجعة" } to "قيد المراجعة", rs.count { it.status == "مقبول" } to "مقبول")
    else if (me.role == Role.INSTITUTE) listOf(Repo.users.count { it.role == Role.GRADUATE } to "الخريجون", Repo.users.count { it.role == Role.COMPANY } to "الشركات", Repo.users.count { it.role == Role.COMPANY && !it.verified } to "بانتظار الاعتماد")
    else listOf(Repo.users.count { it.role == Role.GRADUATE } to "الخريجون", Repo.users.count { it.role == Role.COMPANY } to "الشركات", Repo.jobs.size to "الوظائف")
    var all by remember { mutableStateOf(false) }
    val svc = services(me); val top = svc.withIndex().sortedWith(compareByDescending<IndexedValue<Svc>> { Repo.usage[it.value.key] ?: 0 }.thenBy { it.index }).map { it.value }
    val shown = if (all) top else top.take(6)
    Page { if (!me.verified && c) C { Text("⏳ حسابك قيد اعتماد المعهد — لا يمكنك نشر وظائف قبل الاعتماد", fontWeight = FontWeight.Bold, color = Bad, fontSize = 13.sp) }
        Stats(stats)
        Repo.anns.firstOrNull { it.aud == "all" || it.aud == me.role.api || Repo.isStaff(me) }?.let { a -> if (g || c) C(click = { Repo.sub = "announce" }) { Text("📢 " + a.t, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp); Muted(if (a.b.length > 80) a.b.take(80).substringBeforeLast(" ") + "…" else a.b) } }
        H3("الخدمات الأكثر استخدامًا"); Grid(shown.map { x -> Tile(x.e, x.l) { x.go() } })
        TextButton({ all = !all }, Modifier.fillMaxWidth()) { Text(if (all) "عرض الأقل ▲" else "كل الخدمات ▼") }
        H3(if (g || c) "آخر الطلبات" else if (me.role == Role.INSTITUTE) "آخر المقترحات" else "آخر البلاغات")
        if (g) rs.takeLast(2).reversed().forEach { ReqRow(it) }
        else if (c) rs.takeLast(2).reversed().forEach { r -> Item("👤", Repo.userOf(r.userId).name, Repo.jobOf(r.jobId).title, trail = { Pill(r.status) }, click = { Repo.sub = "rq:${r.id}" }) }
        else if (me.role == Role.INSTITUTE) Repo.sugs.take(2).forEach { x -> C { Text(x.u, fontWeight = FontWeight.Bold); Muted(x.t) } }
        else Repo.tickets.take(2).forEach { k -> Item("🚩", k.type, k.t.take(50), trail = { Pill(k.status) }, click = { Repo.sub = "tkd:${k.id}" }) }
    }
}

// ---------- الخدمات (المفاتيح ثابتة وتُحسب لكل مستخدم) ----------
class Svc(val key: String, val e: String, val l: String, val go: () -> Unit)
fun tabKey(r: Role, t: Int): String = when (r) {
    Role.GRADUATE -> if (t == 1) "jobs" else if (t == 2) "reqs" else ""; Role.COMPANY -> if (t == 1) "myjobs" else if (t == 2) "creqs" else ""
    Role.INSTITUTE -> if (t == 1) "grads" else if (t == 2) "rep" else ""; Role.ADMIN -> if (t == 1) "users" else if (t == 2) "support" else "" }
fun services(me: User): List<Svc> {
    fun sv(k: String, e: String, l: String) = Svc(k, e, l) { Repo.sub = k }
    fun tb(k: String, e: String, l: String, i: Int) = Svc(k, e, l) { Repo.go(i) }
    val common = listOf(sv("init", "🤝", "المبادرات والفعاليات"), sv("partners", "🏢", "الشركاء والجمعيات"), sv("tk", "🚩", "الدعم والبلاغات"), sv("myrep", "📈", "تقريري"), sv("inbox", "💬", "المحادثات"), sv("about", "ℹ️", "عن البوابة"))
    return when (me.role) {
        Role.GRADUATE -> listOf(tb("jobs", "🔎", "الوظائف", 1), sv("rec", "⭐", "ترشيحات ذكية"), tb("reqs", "📄", "طلباتي", 2), sv("doc", "📑", "طلب وثيقة"), sv("announce", "📢", "إعلانات المعهد"), sv("perks", "🎓", "دورات ومكتبة"),
            sv("sug", "💡", "اقتراح"), sv("chat", "🤖", "المساعد")) + common.filter { it.key != "partners" || true } + sv("privacy", "🛡️", "الخصوصية والأمان")
        Role.COMPANY -> listOf(sv("post", "➕", "نشر وظيفة"), tb("myjobs", "💼", "وظائفي", 1), tb("creqs", "📄", "الطلبات", 2), sv("chat", "🤖", "المساعد"), sv("announce", "📢", "إعلانات المعهد")) + common
        Role.INSTITUTE -> listOf(tb("grads", "👥", "الخريجون", 1), sv("approvals", "✅", "اعتماد الشركات"), sv("announce", "📢", "إعلانات المعهد"), sv("docs", "📑", "طلبات الوثائق"), tb("rep", "📊", "التقارير", 2),
            sv("perf", "📈", "أداء الخريجين"), sv("imp", "🌱", "تأثير المبادرات"), sv("sug", "💡", "المقترحات")) + common
        Role.ADMIN -> listOf(tb("users", "👥", "المستخدمون", 1), tb("support", "🎧", "الدعم", 2), sv("docs", "📑", "طلبات الوثائق"), sv("rep", "📊", "تقارير"), sv("perf", "📈", "أداء الخريجين"), sv("init", "🤝", "المبادرات والفعاليات"),
            sv("partners", "🏢", "الشركاء والجمعيات"), sv("announce", "📢", "إعلانات المعهد"), sv("tk", "🚩", "الدعم والبلاغات"), sv("inbox", "💬", "المحادثات"), sv("myrep", "📈", "تقريري"), sv("about", "ℹ️", "عن البوابة"))
    }.distinctBy { it.key }
}
