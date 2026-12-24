package com.sitr.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private val Canvas = Color(0xFF0D0F12)
private val Surface = Color(0xFF171A21)
private val Border = Color(0xFF262B36)
private val PrimaryText = Color(0xFFF3F4F6)
private val SecondaryText = Color(0xFF9CA3AF)
private val Safe = Color(0xFF34D399)
private val Pause = Color(0xFFFBBF24)
private val Stop = Color(0xFFF87171)
private const val REMINDER_WORK_NAME = "sitr-one-hour-reminder"

private val contentTypes = listOf(
    "news" to "خبر",
    "image" to "صورة",
    "opinion" to "رأي",
    "general" to "عام"
)

private data class SharePayload(
    val type: String = "general",
    val text: String = "",
    val uris: List<Uri> = emptyList(),
    val mimeType: String = "text/plain"
) {
    val hasContent: Boolean get() = text.isNotBlank() || uris.isNotEmpty()
}

private data class Question(val title: String, val options: List<Pair<String, String>>)
private data class Entry(
    val type: String,
    val status: String,
    val action: String,
    val time: Long,
    val preview: String,
    val note: String,
    val verified: String,
    val privacy: String,
    val impact: String
)

class MainActivity : ComponentActivity() {
    private var incomingShareHandler: ((SharePayload) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(13, 15, 18)
        window.navigationBarColor = android.graphics.Color.rgb(13, 15, 18)
        setContent {
            SitrApp(readSharePayload(intent)) { handler ->
                incomingShareHandler = handler
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingShareHandler?.invoke(readSharePayload(intent))
    }
}

private fun readSharePayload(intent: Intent?): SharePayload {
    if (intent == null) return SharePayload()
    val action = intent.action
    if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return SharePayload()

    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
    val mime = intent.type.orEmpty().ifBlank { "text/plain" }
    val streams = mutableListOf<Uri>()

    if (action == Intent.ACTION_SEND_MULTIPLE) {
        @Suppress("DEPRECATION")
        val many = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        }
        if (many != null) streams.addAll(many)
    } else {
        @Suppress("DEPRECATION")
        val one = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        }
        if (one != null) streams.add(one)
    }

    val image = mime.startsWith("image/") || streams.isNotEmpty()
    val type = when {
        image -> "image"
        Regex("https?://", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "news"
        else -> "general"
    }
    return SharePayload(type, text, streams, mime)
}

@Composable
private fun SitrApp(
    initialShare: SharePayload,
    registerShareHandler: (((SharePayload) -> Unit) -> Unit)
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("sitr_local", Context.MODE_PRIVATE) }
    var page by remember { mutableStateOf(if (initialShare.hasContent) "check" else "home") }
    var payload by remember { mutableStateOf(initialShare) }
    var incoming by remember { mutableStateOf(initialShare.text) }
    var contentType by remember { mutableStateOf(initialShare.type) }
    var step by remember { mutableIntStateOf(0) }
    var verified by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf("") }
    var impact by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf(loadEntries(prefs)) }
    var showClear by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("green") }
    var historySearch by remember { mutableStateOf("") }
    var historyFilter by remember { mutableStateOf("all") }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { selected ->
        if (!selected.isNullOrEmpty()) {
            payload = SharePayload("image", "", selected, "image/*")
            incoming = ""
            contentType = "image"
            step = 0
            verified = ""
            privacy = ""
            impact = ""
            note = ""
            page = "check"
        }
    }

    SideEffect {
        registerShareHandler { newPayload ->
            payload = newPayload
            incoming = newPayload.text
            contentType = newPayload.type
            step = 0
            verified = ""
            privacy = ""
            impact = ""
            note = ""
            page = "check"
        }
    }

    val questions = listOf(
        Question("هل هو موثّق؟", listOf(
            "yes" to "نعم، مصدر معروف",
            "unsure" to "غير متأكد",
            "rumor" to "شائعة أو مجتزأ"
        )),
        Question("هل فيه إحراج أو تتبّع لعورات الناس؟", listOf(
            "no" to "لا، يراعي الخصوصية",
            "sensitive" to "فيه تلميح أو حساسية",
            "harm" to "نعم، يمسّ شخصاً أو عائلة"
        )),
        Question("هل ينفع أم يضر؟", listOf(
            "benefit" to "نفع واضح",
            "debate" to "جدل لا يضيف",
            "hurt" to "يؤذي أو يشعل فتنة"
        ))
    )

    fun resetCheck() {
        step = 0
        verified = ""
        privacy = ""
        impact = ""
        note = ""
    }

    fun calculate(): String = when {
        privacy == "harm" || impact == "hurt" || verified == "rumor" -> "red"
        verified == "unsure" || privacy == "sensitive" || impact == "debate" -> "yellow"
        else -> "green"
    }

    fun save(action: String) {
        val item = JSONObject().apply {
            put("type", contentType)
            put("status", status)
            put("action", action)
            put("time", System.currentTimeMillis())
            put("preview", if (payload.uris.isNotEmpty()) "محتوى بصري وارد للفحص" else incoming.take(160))
            put("note", note.take(240))
            put("verified", verified)
            put("privacy", privacy)
            put("impact", impact)
        }
        val arr = JSONArray(prefs.getString("entries", "[]"))
        arr.put(item)
        while (arr.length() > 300) arr.remove(0)
        prefs.edit().putString("entries", arr.toString()).apply()
        entries = loadEntries(prefs)
    }

    fun startCheck(type: String = "general") {
        payload = SharePayload(type = type, mimeType = if (type == "image") "image/*" else "text/plain")
        incoming = ""
        contentType = type
        resetCheck()
        page = "check"
    }

    fun cancelReminder() {
        WorkManager.getInstance(context).cancelUniqueWork(REMINDER_WORK_NAME)
    }

    fun snoozeOneHour() {
        save("snoozed_1h")
        scheduleSitrReminder(context)
        page = "home"
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Canvas,
            surface = Surface,
            primary = Safe,
            onPrimary = Canvas,
            onBackground = PrimaryText,
            onSurface = PrimaryText,
            secondary = SecondaryText
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = Canvas) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(Modifier.fillMaxSize().padding(horizontal = 17.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp).background(Surface, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("✓", color = Safe, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("سِــتْــر", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = PrimaryText)
                            Text("تريّث قبل أن تنشر", color = SecondaryText, fontSize = 11.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        Text("1.1", color = SecondaryText, fontSize = 11.sp)
                    }

                    Spacer(Modifier.height(14.dp))

                    when (page) {
                        "check" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("فحص المشاركة", color = PrimaryText, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                Text((step + 1).toString() + " / 3", color = SecondaryText)
                            }
                            Spacer(Modifier.height(9.dp))
                            LinearProgressIndicator(
                                progress = { (step + 1) / 3f },
                                modifier = Modifier.fillMaxWidth(),
                                color = Safe,
                                trackColor = Border
                            )
                            Spacer(Modifier.height(12.dp))
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                Text("نوع المحتوى", color = SecondaryText, fontSize = 12.sp)
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    contentTypes.forEach { (key, label) ->
                                        FilterChip(
                                            selected = contentType == key,
                                            onClick = { contentType = key },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                                if (step == 0) {
                                    if (payload.uris.isNotEmpty()) {
                                        CardBlock {
                                            Text("تم استلام " + payload.uris.size + " صورة", fontWeight = FontWeight.SemiBold)
                                            Spacer(Modifier.height(4.dp))
                                            Text("لا يحفظ سِتر نسخة من الصور؛ يجري التقييم على نوع المحتوى وإجاباتك فقط.", color = SecondaryText, fontSize = 12.sp, lineHeight = 20.sp)
                                        }
                                        Spacer(Modifier.height(10.dp))
                                    }
                                    OutlinedTextField(
                                        value = incoming,
                                        onValueChange = { incoming = it },
                                        label = { Text("النص أو الرابط المراد فحصه") },
                                        placeholder = { Text("الصق النص هنا (اختياري)") },
                                        modifier = Modifier.fillMaxWidth(),
                                        minLines = 2,
                                        maxLines = 4
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { imagePicker.launch("image/*") },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("اختيار صورة من الجهاز") }
                                    Spacer(Modifier.height(12.dp))
                                }
                                CardBlock {
                                    Text(questions[step].title, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(14.dp))
                                    questions[step].options.forEach { (value, label) ->
                                        val selected = when (step) {
                                            0 -> verified == value
                                            1 -> privacy == value
                                            else -> impact == value
                                        }
                                        OptionRow(label, selected) {
                                            when (step) {
                                                0 -> verified = value
                                                1 -> privacy = value
                                                else -> impact = value
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(9.dp))
                            OutlinedButton(
                                onClick = { page = "home"; resetCheck() },
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) { Text("إغلاق دون تسجيل") }
                            Spacer(Modifier.height(7.dp))
                            val answerReady = when (step) {
                                0 -> verified.isNotBlank()
                                1 -> privacy.isNotBlank()
                                else -> impact.isNotBlank()
                            }
                            Button(
                                onClick = {
                                    if (answerReady) {
                                        if (step < 2) step++ else {
                                            status = calculate()
                                            page = "decision"
                                        }
                                    }
                                },
                                enabled = answerReady,
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Safe, contentColor = Canvas)
                            ) {
                                Text(if (step == 2) "اعرض القرار" else "التالي", fontWeight = FontWeight.Bold)
                            }
                        }

                        "decision" -> {
                            val resultColor = when (status) {
                                "red" -> Stop
                                "yellow" -> Pause
                                else -> Safe
                            }
                            val resultTitle = when (status) {
                                "red" -> "الأولى الكفّ"
                                "yellow" -> "يحتاج تروّياً"
                                else -> "يمكن المتابعة بحذر"
                            }
                            val resultBody = when (status) {
                                "red" -> "السكوت هنا يحفظ خصوصية الناس وسمعتهم. لا تُعد نشر ما قد يؤذي شخصاً."
                                "yellow" -> "هناك نقص في التوثيق أو احتمال جدل غير مثمر. خذ وقتك وابحث عن مصدر أوضح."
                                else -> "لم تظهر إجابة تستدعي التوقف. راجع المصدر والسياق قبل أي مشاركة."
                            }
                            val reasons = listOfNotNull(
                                if (verified == "rumor") "المحتوى شائعة أو مجتزأ" else if (verified == "unsure") "التوثيق غير مكتمل" else null,
                                if (privacy == "harm") "يمسّ خصوصية شخص" else if (privacy == "sensitive") "يتضمن جانباً حساساً" else null,
                                if (impact == "hurt") "قد يسبب أذى" else if (impact == "debate") "قد يفتح جدلاً غير نافع" else null
                            )
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                Spacer(Modifier.height(8.dp))
                                CardBlock {
                                    Text(
                                        when (status) { "red" -> "توقّف"; "yellow" -> "تمهّل"; else -> "إشارة مراجعة" },
                                        color = resultColor,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(resultTitle, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(9.dp))
                                    Text(resultBody, color = SecondaryText, lineHeight = 24.sp)
                                    if (reasons.isNotEmpty()) {
                                        Spacer(Modifier.height(12.dp))
                                        Text("سبب القرار", color = PrimaryText, fontWeight = FontWeight.SemiBold)
                                        reasons.forEach { reason ->
                                            Text("• " + reason, color = SecondaryText, fontSize = 13.sp)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = note,
                                    onValueChange = { note = it },
                                    label = { Text("ملاحظة خاصة (اختيارية)") },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                    maxLines = 3
                                )
                                Spacer(Modifier.height(8.dp))
                                Text("الملاحظة تبقى على جهازك ولا تُرسل مع المحتوى.", color = SecondaryText, fontSize = 11.sp)
                            }
                            Spacer(Modifier.height(8.dp))
                            when (status) {
                                "green" -> {
                                    ActionButton("متابعة المشاركة", Safe) {
                                        save("shared")
                                        cancelReminder()
                                        sharePayload(context, payload.copy(type = contentType, text = incoming))
                                        page = "home"
                                    }
                                    Spacer(Modifier.height(7.dp))
                                    SecondaryButton("تأجيل ساعة") { snoozeOneHour() }
                                    if (!payload.hasContent && incoming.isBlank()) {
                                        TextButton(
                                            onClick = { save("reviewed"); page = "home" },
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text("حفظ نتيجة الفحص فقط", color = SecondaryText) }
                                    }
                                }
                                "yellow" -> {
                                    ActionButton("تأجيل ساعة", Pause) { snoozeOneHour() }
                                    Spacer(Modifier.height(7.dp))
                                    SecondaryButton("صمتُّ الآن") {
                                        save("silenced")
                                        cancelReminder()
                                        page = "home"
                                    }
                                    if (payload.hasContent || incoming.isNotBlank()) {
                                        TextButton(
                                            onClick = {
                                                save("shared")
                                                cancelReminder()
                                                sharePayload(context, payload.copy(type = contentType, text = incoming))
                                                page = "home"
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text("مشاركة رغم ذلك", color = SecondaryText) }
                                    }
                                }
                                else -> {
                                    ActionButton("صمتُّ الآن", Stop) {
                                        save("silenced")
                                        cancelReminder()
                                        page = "home"
                                    }
                                    Spacer(Modifier.height(7.dp))
                                    SecondaryButton("نسخ رد بديل") {
                                        copyText(context, "نفضّل عدم نشر صور أو تفاصيل تخص الأشخاص.")
                                        save("drafted")
                                        page = "templates"
                                    }
                                    TextButton(
                                        onClick = { save("drafted"); page = "home" },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("حفظ كمسودة خاصة", color = SecondaryText) }
                                }
                            }
                        }

                        "history" -> {
                            Text("متى تصمت", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(5.dp))
                            val weekCount = entries.count {
                                System.currentTimeMillis() - it.time < 7L * 24 * 60 * 60 * 1000 &&
                                    it.action != "shared" && it.action != "reviewed"
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SummaryTile("قرارات", entries.size.toString(), Modifier.weight(1f))
                                SummaryTile("تروٍّ هذا الأسبوع", weekCount.toString(), Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = historySearch,
                                onValueChange = { historySearch = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("ابحث في السجل") }
                            )
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                (listOf("all" to "الكل") + contentTypes).forEach { (key, label) ->
                                    FilterChip(
                                        selected = historyFilter == key,
                                        onClick = { historyFilter = key },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            val filteredEntries = entries.filter { entry ->
                                (historyFilter == "all" || entry.type == historyFilter) &&
                                    (historySearch.isBlank() ||
                                        entry.preview.contains(historySearch, ignoreCase = true) ||
                                        entry.note.contains(historySearch, ignoreCase = true))
                            }.sortedByDescending { it.time }

                            if (filteredEntries.isEmpty()) {
                                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Text(
                                        if (entries.isEmpty()) "لا توجد قرارات مسجّلة بعد. كل مرة تتريث فيها ستظهر هنا."
                                        else "لا توجد نتائج مطابقة للبحث.",
                                        color = SecondaryText,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 24.sp
                                    )
                                }
                            } else {
                                LazyColumn(
                                    Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(filteredEntries) { entry ->
                                        CardBlock {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                val dotColor = when (entry.status) {
                                                    "red" -> Stop
                                                    "yellow" -> Pause
                                                    else -> Safe
                                                }
                                                Text("●", color = dotColor)
                                                Spacer(Modifier.width(8.dp))
                                                Text(typeLabel(entry.type), fontWeight = FontWeight.SemiBold)
                                                Spacer(Modifier.weight(1f))
                                                Text(actionLabel(entry.action), color = SecondaryText, fontSize = 11.sp)
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(formatDate(entry.time), color = SecondaryText, fontSize = 11.sp)
                                            if (entry.preview.isNotBlank()) {
                                                Spacer(Modifier.height(5.dp))
                                                Text(entry.preview, color = PrimaryText, maxLines = 3, lineHeight = 20.sp)
                                            }
                                            if (entry.note.isNotBlank()) {
                                                Spacer(Modifier.height(5.dp))
                                                Text("ملاحظتك: " + entry.note, color = SecondaryText, fontSize = 12.sp, lineHeight = 19.sp)
                                            }
                                            val answerSummary = listOf(
                                                verificationLabel(entry.verified),
                                                privacyLabel(entry.privacy),
                                                impactLabel(entry.impact)
                                            ).filter { it.isNotBlank() }.joinToString(" • ")
                                            if (answerSummary.isNotBlank()) {
                                                Spacer(Modifier.height(5.dp))
                                                Text(answerSummary, color = SecondaryText, fontSize = 10.sp, lineHeight = 17.sp)
                                            }
                                        }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                OutlinedButton(
                                    onClick = { shareText(context, exportEntries(entries)) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("تصدير السجل") }
                                OutlinedButton(
                                    onClick = { showClear = true },
                                    modifier = Modifier.weight(1f)
                                ) { Text("مسح السجل", color = Stop) }
                            }
                        }

                        "templates" -> {
                            Text("الرد الهادئ", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(5.dp))
                            Text("عبارات قصيرة تحفظ الاحترام وتقلّل التصعيد.", color = SecondaryText, fontSize = 13.sp)
                            Spacer(Modifier.height(12.dp))
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                val templates = listOf(
                                    "بانتظار مصدر رسمي قبل التداول.",
                                    "نفضّل عدم نشر صور أو تفاصيل تخص الأشخاص.",
                                    "الموضوع حساس، الأفضل نقاشه على انفراد أو تركه.",
                                    "قد يكون الخبر غير مكتمل؛ لن نتداوله قبل التحقق.",
                                    "أحترم اختلاف الرأي، لكن لا أريد تحويل النقاش إلى إساءة."
                                )
                                templates.forEach { template ->
                                    CardBlock {
                                        Text(template, lineHeight = 24.sp)
                                        Spacer(Modifier.height(8.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Button(
                                                onClick = { copyText(context, template) },
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.buttonColors(containerColor = Safe, contentColor = Canvas)
                                            ) { Text("نسخ الرد") }
                                            OutlinedButton(
                                                onClick = { shareText(context, template) },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("مشاركة") }
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                }
                            }
                        }

                        else -> {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                CardBlock {
                                    Text("قبل أن تشارك...", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "ثلاثة أسئلة قصيرة قد تحمي خصوصية الناس وتجنّبك نقل ما لا ينفع.",
                                        color = SecondaryText,
                                        lineHeight = 24.sp
                                    )
                                    Spacer(Modifier.height(15.dp))
                                    ActionButton("افحص نصاً أو رابطاً", Safe) { startCheck("general") }
                                    Spacer(Modifier.height(8.dp))
                                    SecondaryButton("اختيار صورة للفحص") { imagePicker.launch("image/*") }
                                }
                                Spacer(Modifier.height(12.dp))
                                CardBlock {
                                    Text("مشاركة من التطبيقات", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "من أي تطبيق اختر مشاركة ثم سِتر. يستقبل النصوص والروابط والصور المتاحة للمشاركة.",
                                        color = SecondaryText,
                                        fontSize = 13.sp,
                                        lineHeight = 21.sp
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                CardBlock {
                                    Text("كيف يصدر القرار؟", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(8.dp))
                                    Text("أحمر: يمسّ الخصوصية أو يؤذي أو ينقل شائعة.", color = Stop, lineHeight = 22.sp)
                                    Text("أصفر: التوثيق ناقص أو المحتوى حساس أو جدلي.", color = Pause, lineHeight = 22.sp)
                                    Text("أخضر: لا تظهر إشارة توقف ضمن إجاباتك؛ تحقّق من السياق دائماً.", color = Safe, lineHeight = 22.sp)
                                }
                                Spacer(Modifier.height(12.dp))
                                CardBlock {
                                    Text("خصوصيتك أولاً", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(8.dp))
                                    Text("• يعمل التطبيق دون إنترنت ولا يملك صلاحية الإنترنت.", color = SecondaryText, lineHeight = 22.sp)
                                    Text("• سجلّك وملاحظاتك محفوظة محلياً على الجهاز.", color = SecondaryText, lineHeight = 22.sp)
                                    Text("• لا تُحفظ الصور؛ تُستخدم المشاركة لفتح الفحص فقط.", color = SecondaryText, lineHeight = 22.sp)
                                    Text("• التصدير لا يحدث إلا عندما تضغط زر تصدير السجل.", color = SecondaryText, lineHeight = 22.sp)
                                }
                                Spacer(Modifier.height(12.dp))
                                OutlinedButton(
                                    onClick = {
                                        val settings = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        }
                                        runCatching { context.startActivity(settings) }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("إعدادات إشعارات سِتر") }
                            }
                        }
                    }

                    if (page != "check" && page != "decision") {
                        Spacer(Modifier.height(9.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NavButton("الرئيسية", page == "home", Modifier.weight(1f)) { page = "home" }
                            NavButton("السجل", page == "history", Modifier.weight(1f)) {
                                entries = loadEntries(prefs)
                                page = "history"
                            }
                            NavButton("الردود", page == "templates", Modifier.weight(1f)) { page = "templates" }
                            NavButton("الدليل", page == "guide", Modifier.weight(1f)) { page = "guide" }
                        }
                    }
                }
            }

            if (showClear) {
                AlertDialog(
                    onDismissRequest = { showClear = false },
                    title = { Text("مسح السجل؟") },
                    text = { Text("سيُحذف سجل القرارات والملاحظات المحفوظ على هذا الجهاز نهائياً.") },
                    confirmButton = {
                        TextButton(onClick = {
                            prefs.edit().remove("entries").apply()
                            entries = emptyList()
                            showClear = false
                        }) { Text("مسح", color = Stop) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showClear = false }) { Text("إلغاء") }
                    }
                )
            }
        }
    }
}

@Composable
private fun CardBlock(content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Surface),
        border = BorderStroke(1.dp, Border),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(15.dp), content = content)
    }
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .defaultMinSize(minHeight = 54.dp)
            .background(if (selected) Safe.copy(alpha = .12f) else Canvas, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = PrimaryText, modifier = Modifier.weight(1f), lineHeight = 21.sp)
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(selectedColor = Safe, unselectedColor = SecondaryText)
        )
    }
}

@Composable
private fun ActionButton(label: String, color: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Canvas)
    ) { Text(label, fontWeight = FontWeight.Bold) }
}

@Composable
private fun SecondaryButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Border)
    ) { Text(label, color = PrimaryText) }
}

@Composable
private fun NavButton(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = modifier.height(43.dp)
            .background(if (selected) Safe.copy(alpha = .13f) else Surface, RoundedCornerShape(11.dp))
    ) {
        Text(
            label,
            color = if (selected) Safe else SecondaryText,
            textAlign = TextAlign.Center,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun SummaryTile(label: String, value: String, modifier: Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Surface),
        border = BorderStroke(1.dp, Border),
        shape = RoundedCornerShape(13.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(value, color = Safe, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(label, color = SecondaryText, fontSize = 10.sp)
        }
    }
}

private fun loadEntries(prefs: android.content.SharedPreferences): List<Entry> {
    val arr = runCatching { JSONArray(prefs.getString("entries", "[]")) }.getOrDefault(JSONArray())
    return (0 until arr.length()).mapNotNull { i ->
        runCatching {
            val obj = arr.getJSONObject(i)
            Entry(
                obj.optString("type", "general"),
                obj.optString("status", "yellow"),
                obj.optString("action", "silenced"),
                obj.optLong("time"),
                obj.optString("preview"),
                obj.optString("note"),
                obj.optString("verified"),
                obj.optString("privacy"),
                obj.optString("impact")
            )
        }.getOrNull()
    }
}

private fun typeLabel(type: String) = when (type) {
    "image" -> "صور"
    "opinion" -> "آراء"
    "news" -> "أخبار"
    else -> "محتوى عام"
}

private fun actionLabel(action: String) = when (action) {
    "shared" -> "تمت المشاركة"
    "snoozed_1h" -> "تذكير بعد ساعة"
    "silenced" -> "صمتُّ الآن"
    "reviewed" -> "فحص فقط"
    else -> "مسودة خاصة"
}

private fun verificationLabel(value: String) = when (value) {
    "yes" -> "موثّق"
    "unsure" -> "غير متأكد"
    "rumor" -> "شائعة"
    else -> ""
}

private fun privacyLabel(value: String) = when (value) {
    "no" -> "يراعي الخصوصية"
    "sensitive" -> "محتوى حساس"
    "harm" -> "يمسّ الخصوصية"
    else -> ""
}

private fun impactLabel(value: String) = when (value) {
    "benefit" -> "نفع واضح"
    "debate" -> "جدل"
    "hurt" -> "قد يؤذي"
    else -> ""
}

private fun formatDate(time: Long): String =
    SimpleDateFormat("yyyy/MM/dd - hh:mm a", Locale("ar")).format(Date(time))

private fun exportEntries(entries: List<Entry>): String = buildString {
    appendLine("سجل تطبيق سِتر")
    appendLine("تصدير محلي بطلب المستخدم")
    appendLine("--------------------------------")
    entries.sortedByDescending { it.time }.forEach { entry ->
        appendLine(formatDate(entry.time))
        appendLine("النوع: " + typeLabel(entry.type))
        appendLine("القرار: " + statusLabel(entry.status))
        appendLine("الإجراء: " + actionLabel(entry.action))
        if (entry.preview.isNotBlank()) appendLine("المحتوى: " + entry.preview)
        if (entry.note.isNotBlank()) appendLine("الملاحظة: " + entry.note)
        appendLine(
            "الإجابات: " + verificationLabel(entry.verified) + " / " +
                privacyLabel(entry.privacy) + " / " + impactLabel(entry.impact)
        )
        appendLine("--------------------------------")
    }
}

private fun statusLabel(status: String) = when (status) {
    "red" -> "توقّف"
    "yellow" -> "تمهّل"
    else -> "مراجعة"
}

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("سِتر", text))
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "مشاركة من سِتر"))
}

private fun sharePayload(context: Context, payload: SharePayload) {
    if (payload.uris.isEmpty()) {
        if (payload.text.isNotBlank()) shareText(context, payload.text)
        return
    }

    val shareIntent = if (payload.uris.size > 1) {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = if (payload.mimeType.startsWith("image/")) payload.mimeType else "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(payload.uris))
            if (payload.text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, payload.text)
        }
    } else {
        Intent(Intent.ACTION_SEND).apply {
            type = if (payload.mimeType.startsWith("image/")) payload.mimeType else "image/*"
            putExtra(Intent.EXTRA_STREAM, payload.uris.first())
            if (payload.text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, payload.text)
        }
    }
    shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val clip = ClipData.newUri(context.contentResolver, "محتوى من سِتر", payload.uris.first())
    payload.uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
    shareIntent.clipData = clip
    context.startActivity(Intent.createChooser(shareIntent, "متابعة المشاركة"))
}

private fun scheduleSitrReminder(context: Context) {
    val request = OneTimeWorkRequestBuilder<ReminderWorker>()
        .setInitialDelay(1, TimeUnit.HOURS)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        REMINDER_WORK_NAME,
        ExistingWorkPolicy.REPLACE,
        request
    )
}
