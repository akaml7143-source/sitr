package com.sitr.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Canvas = Color(0xFF0D0F12)
private val Surface = Color(0xFF171A21)
private val Border = Color(0xFF262B36)
private val PrimaryText = Color(0xFFF3F4F6)
private val SecondaryText = Color(0xFF9CA3AF)
private val Safe = Color(0xFF34D399)
private val Pause = Color(0xFFFBBF24)
private val Stop = Color(0xFFF87171)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incoming = if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        } else ""
        setContent { SitrApp(incoming) }
    }
}

private data class Question(val title: String, val options: List<Pair<String, String>>)
private data class Entry(val type: String, val status: String, val action: String, val time: Long, val preview: String)

@Composable
private fun SitrApp(sharedText: String) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("sitr_local", Context.MODE_PRIVATE) }
    var page by remember { mutableStateOf(if (sharedText.isNotBlank()) "check" else "home") }
    var incoming by remember { mutableStateOf(sharedText) }
    var step by remember { mutableIntStateOf(0) }
    var verified by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf("") }
    var impact by remember { mutableStateOf("") }
    var contentType by remember { mutableStateOf("unknown") }
    var note by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf(loadEntries(prefs)) }
    var showClear by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("green") }

    val questions = listOf(
        Question("هل هو موثّق؟", listOf("yes" to "نعم، مصدر معروف", "unsure" to "غير متأكد", "rumor" to "شائعة أو مجتزأ")),
        Question("هل فيه إحراج أو تتبّع لعورات الناس؟", listOf("no" to "لا، يراعي الخصوصية", "sensitive" to "فيه تلميح أو حساسية", "harm" to "نعم، يمسّ شخصاً أو عائلة")),
        Question("هل ينفع أم يضر؟", listOf("benefit" to "نفع واضح", "debate" to "جدل لا يضيف", "hurt" to "يؤذي أو يشعل فتنة"))
    )

    fun resetCheck() {
        step = 0; verified = ""; privacy = ""; impact = ""; note = ""
    }
    fun calculate(): String = when {
        privacy == "harm" || impact == "hurt" || verified == "rumor" -> "red"
        verified == "unsure" || privacy == "sensitive" || impact == "debate" -> "yellow"
        else -> "green"
    }
    fun save(action: String) {
        val item = JSONObject().apply {
            put("type", contentType); put("status", status); put("action", action)
            put("time", System.currentTimeMillis()); put("preview", incoming.take(120)); put("note", note.take(100))
        }
        val arr = JSONArray(prefs.getString("entries", "[]"))
        arr.put(item)
        prefs.edit().putString("entries", arr.toString()).apply()
        entries = loadEntries(prefs)
    }
    fun startCheck(text: String = "") {
        incoming = text; contentType = if (text.isBlank()) "unknown" else "news"
        resetCheck(); page = "check"
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Canvas, surface = Surface, primary = Safe, onBackground = PrimaryText,
        onSurface = PrimaryText, secondary = SecondaryText
    )) {
        Surface(Modifier.fillMaxSize(), color = Canvas) {
            CompositionLocalProvider(LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
                Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("سِــتْــر", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = PrimaryText)
                        Spacer(Modifier.weight(1f))
                        Text("تريّث قبل أن تنشر", color = SecondaryText, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(18.dp))
                    when (page) {
                        "check" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("فحص المشاركة", color = PrimaryText, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                Text("${step + 1} / 3", color = SecondaryText)
                            }
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(progress = { (step + 1) / 3f }, modifier = Modifier.fillMaxWidth(), color = Safe, trackColor = Border)
                            Spacer(Modifier.height(22.dp))
                            CardBlock {
                                Text(questions[step].title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(18.dp))
                                questions[step].options.forEach { (value, label) ->
                                    OptionRow(label, selected = when(step) { 0 -> verified == value; 1 -> privacy == value; else -> impact == value }) {
                                        when(step) { 0 -> verified = value; 1 -> privacy = value; else -> impact = value }
                                    }
                                    Spacer(Modifier.height(9.dp))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            OutlinedButton(onClick = { page = "home"; resetCheck() }, modifier = Modifier.fillMaxWidth()) { Text("إغلاق دون تسجيل") }
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    if (when(step) { 0 -> verified.isNotBlank(); 1 -> privacy.isNotBlank(); else -> impact.isNotBlank() }) {
                                        if (step < 2) step++ else { status = calculate(); page = "decision" }
                                    }
                                },
                                enabled = when(step) { 0 -> verified.isNotBlank(); 1 -> privacy.isNotBlank(); else -> impact.isNotBlank() },
                                modifier = Modifier.fillMaxWidth().height(54.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Safe, contentColor = Canvas)
                            ) { Text(if (step == 2) "اعرض القرار" else "التالي", fontWeight = FontWeight.Bold) }
                        }
                        "decision" -> {
                            val color = when(status) { "red" -> Stop; "yellow" -> Pause; else -> Safe }
                            val title = when(status) { "red" -> "الأولى الكفّ"; "yellow" -> "يحتاج تروّياً"; else -> "جاهز للمشاركة" }
                            val body = when(status) { "red" -> "السكوت هنا يحفظ ودّاً أو سمعة؛ هل نُقفلها بصمت؟"; "yellow" -> "هناك نقص في التوثيق أو احتمال جدل غير مثمر."; else -> "يبدو المحتوى موثّقاً وآمناً وله نفع واضح." }
                            Spacer(Modifier.height(28.dp))
                            CardBlock {
                                Text(if(status=="red") "توقّف" else if(status=="yellow") "تمهّل" else "يمكن المتابعة", color=color, fontWeight=FontWeight.Bold)
                                Spacer(Modifier.height(14.dp))
                                Text(title, fontSize=25.sp, fontWeight=FontWeight.Bold)
                                Spacer(Modifier.height(10.dp))
                                Text(body, color=SecondaryText, lineHeight=25.sp)
                            }
                            Spacer(Modifier.height(14.dp))
                            OutlinedTextField(value=note,onValueChange={note=it},label={Text("ملاحظة خاصة (اختيارية)")},modifier=Modifier.fillMaxWidth(),maxLines=2)
                            Spacer(Modifier.weight(1f))
                            when(status) {
                                "green" -> {
                                    ActionButton("متابعة النشر", Safe) { save("shared"); shareText(context, incoming); page="home" }
                                    Spacer(Modifier.height(8.dp))
                                    SecondaryButton("تأجيل ساعة") { save("snoozed_1h"); page="home" }
                                }
                                "yellow" -> {
                                    ActionButton("تأجيل ساعة", Pause) { save("snoozed_1h"); page="home" }
                                    Spacer(Modifier.height(8.dp))
                                    SecondaryButton("صمتُّ الآن") { save("silenced"); page="home" }
                                    TextButton(onClick={ save("shared"); shareText(context,incoming); page="home" }, modifier=Modifier.fillMaxWidth()) { Text("مشاركة رغم ذلك", color=SecondaryText) }
                                }
                                else -> {
                                    ActionButton("صمتُّ الآن", Stop) { save("silenced"); page="home" }
                                    Spacer(Modifier.height(8.dp))
                                    SecondaryButton("نسخ رد بديل") { copyText(context,"نفضّل عدم نشر صور أو تفاصيل تخص الأشخاص."); save("drafted"); page="templates" }
                                    TextButton(onClick={ save("drafted"); page="home" }, modifier=Modifier.fillMaxWidth()) { Text("حفظ كمسودة خاصة", color=SecondaryText) }
                                }
                            }
                        }
                        "history" -> {
                            Text("متى تصمت", fontSize=23.sp, fontWeight=FontWeight.Bold)
                            Spacer(Modifier.height(14.dp))
                            val weekCount = entries.count { System.currentTimeMillis() - it.time < 7L*24*60*60*1000 && it.action != "shared" }
                            CardBlock {
                                Text(if(weekCount==0) "بداية هادئة هذا الأسبوع" else "توقّفت عن إعادة التوجيه $weekCount مرة هذا الأسبوع", fontWeight=FontWeight.SemiBold)
                                Spacer(Modifier.height(8.dp))
                                Text("إجمالي القرارات المسجّلة: ${entries.size}", color=SecondaryText)
                            }
                            Spacer(Modifier.height(12.dp))
                            if(entries.isEmpty()) Text("لا توجد قرارات مسجّلة بعد. كل مرة تتريث فيها قبل النشر ستظهر هنا لتعرف نمطك.", color=SecondaryText, lineHeight=24.sp)
                            else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                items(entries.reversed()) { e ->
                                    CardBlock {
                                        Row(verticalAlignment=Alignment.CenterVertically) {
                                            val c=when(e.status){"red"->Stop;"yellow"->Pause;else->Safe}
                                            Text("●",color=c)
                                            Spacer(Modifier.width(8.dp))
                                            Text(typeLabel(e.type),fontWeight=FontWeight.SemiBold)
                                            Spacer(Modifier.weight(1f))
                                            Text(actionLabel(e.action),color=SecondaryText,fontSize=12.sp)
                                        }
                                        Text(relativeTime(e.time),color=SecondaryText,fontSize=12.sp)
                                        if(e.preview.isNotBlank()) Text(e.preview,color=SecondaryText,maxLines=2)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick={showClear=true},modifier=Modifier.fillMaxWidth()) { Text("مسح السجل بالكامل",color=Stop) }
                        }
                        "templates" -> {
                            Text("الرد الهادئ",fontSize=23.sp,fontWeight=FontWeight.Bold)
                            Spacer(Modifier.height(12.dp))
                            listOf("بانتظار مصدر رسمي قبل التداول.","نفضّل عدم نشر صور أو تفاصيل تخص الأشخاص.","الموضوع حساس، الأفضل نقاشه على انفراد أو تركه.").forEach { t ->
                                CardBlock {
                                    Text(t,lineHeight=24.sp)
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(onClick={copyText(context,t)},modifier=Modifier.fillMaxWidth()) { Text("نسخ الرد") }
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                        else -> {
                            Spacer(Modifier.height(18.dp))
                            CardBlock {
                                Text("قبل أن تشارك...",fontSize=22.sp,fontWeight=FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                Text("ثلاثة أسئلة قصيرة قد تحمي خصوصية الناس وتجنّبك نقل ما لا ينفع.",color=SecondaryText,lineHeight=24.sp)
                                Spacer(Modifier.height(16.dp))
                                ActionButton("افحص قبل النشر",Safe) { startCheck() }
                            }
                            Spacer(Modifier.height(14.dp))
                            CardBlock {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text("مشاركة محتوى للفحص",fontWeight=FontWeight.SemiBold)
                                    Spacer(Modifier.weight(1f))
                                    Text("↗",color=Safe,fontSize=22.sp)
                                }
                                Text("يمكنك إرسال نص أو رابط إلى سِتر من قائمة المشاركة في التطبيقات الأخرى.",color=SecondaryText,fontSize=13.sp,lineHeight=21.sp)
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick={shareText(context,"")},modifier=Modifier.fillMaxWidth()) { Text("فتح نافذة المشاركة") }
                            }
                            Spacer(Modifier.weight(1f))
                            Text("بياناتك تبقى على هذا الجهاز",color=SecondaryText,fontSize=12.sp,modifier=Modifier.align(Alignment.CenterHorizontally))
                        }
                    }
                    if(page!="check" && page!="decision") {
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            NavButton("الرئيسية",page=="home",Modifier.weight(1f)){page="home"}
                            NavButton("السجل",page=="history",Modifier.weight(1f)){entries=loadEntries(prefs);page="history"}
                            NavButton("الردود",page=="templates",Modifier.weight(1f)){page="templates"}
                        }
                    }
                }
            }
            if(showClear) AlertDialog(
                onDismissRequest={showClear=false},
                title={Text("مسح السجل؟")},
                text={Text("سيُحذف سجل القرارات المحفوظ على هذا الجهاز نهائياً.")},
                confirmButton={TextButton(onClick={prefs.edit().remove("entries").apply();entries=emptyList();showClear=false}){Text("مسح",color=Stop)}},
                dismissButton={TextButton(onClick={showClear=false}){Text("إلغاء")}}
            )
        }
    }
}

@Composable private fun CardBlock(content: @Composable ColumnScope.() -> Unit) {
    Card(colors=CardDefaults.cardColors(containerColor=Surface),border=BorderStroke(1.dp,Border),shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(17.dp),content=content)
    }
}
@Composable private fun OptionRow(label:String,selected:Boolean,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().background(if(selected) Safe.copy(alpha=.12f) else Canvas,RoundedCornerShape(12.dp)).clickable{onClick()}.padding(15.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,color=PrimaryText,modifier=Modifier.weight(1f))
        RadioButton(selected=selected,onClick=onClick,colors=RadioButtonDefaults.colors(selectedColor=Safe,unselectedColor=SecondaryText))
    }
}
@Composable private fun ActionButton(label:String,color:Color,onClick:()->Unit) {
    Button(onClick=onClick,modifier=Modifier.fillMaxWidth().height(53.dp),shape=RoundedCornerShape(12.dp),colors=ButtonDefaults.buttonColors(containerColor=color,contentColor=Canvas)){Text(label,fontWeight=FontWeight.Bold)}
}
@Composable private fun SecondaryButton(label:String,onClick:()->Unit) {
    OutlinedButton(onClick=onClick,modifier=Modifier.fillMaxWidth().height(51.dp),shape=RoundedCornerShape(12.dp),border=BorderStroke(1.dp,Border)){Text(label,color=PrimaryText)}
}
@Composable private fun NavButton(label:String,selected:Boolean,modifier:Modifier,onClick:()->Unit) {
    TextButton(onClick=onClick,modifier=modifier.background(if(selected) Safe.copy(alpha=.13f) else Surface,RoundedCornerShape(12.dp))) { Text(label,color=if(selected) Safe else SecondaryText,textAlign=TextAlign.Center) }
}
private fun loadEntries(prefs:android.content.SharedPreferences):List<Entry> {
    val arr=runCatching{JSONArray(prefs.getString("entries","[]"))}.getOrDefault(JSONArray())
    return (0 until arr.length()).mapNotNull { i -> runCatching {
        val o=arr.getJSONObject(i); Entry(o.optString("type"),o.optString("status"),o.optString("action"),o.optLong("time"),o.optString("preview"))
    }.getOrNull() }
}
private fun typeLabel(type:String)=when(type){"image"->"صور أشخاص";"opinion"->"آراء";"news"->"أخبار";else->"محتوى عام"}
private fun actionLabel(action:String)=when(action){"shared"->"تمت المشاركة";"snoozed_1h"->"تأجيل ساعة";"silenced"->"صمتُّ الآن";else->"مسودة"}
private fun relativeTime(time:Long):String {
    val mins=((System.currentTimeMillis()-time)/60000).coerceAtLeast(0)
    return when { mins<1->"الآن"; mins<60->"قبل $mins دقيقة"; mins<1440->"قبل ${mins/60} ساعة"; else->SimpleDateFormat("yyyy/MM/dd",Locale("ar")).format(Date(time)) }
}
private fun copyText(context:Context,text:String) {
    val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("سِتر",text))
}
private fun shareText(context:Context,text:String) {
    val intent=Intent(Intent.ACTION_SEND).apply { type="text/plain"; putExtra(Intent.EXTRA_TEXT,text) }
    context.startActivity(Intent.createChooser(intent,"متابعة المشاركة"))
}
