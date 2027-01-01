package com.example.ggufchat
import android.os.Bundle
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Pal(val bg: Color, val side: Color, val ink: Color, val mute: Color, val line: Color, val card: Color, val user: Color, val acc: Color)
val Light = Pal(Color(0xFFFAF9F5), Color(0xFFF0EEE6), Color(0xFF29261B), Color(0xFF73705F), Color(0xFFE3E0D3), Color.White, Color(0xFFEFECE1), Color(0xFFC96442))
val Dark = Pal(Color(0xFF262624), Color(0xFF1F1E1D), Color(0xFFECEBE4), Color(0xFFA09D90), Color(0xFF3A3935), Color(0xFF30302E), Color(0xFF3A3935), Color(0xFFD97757))

internal object CrashLogStore {
    private const val FILE_NAME = "last-crash.log"
    private const val LAST_EXIT_FILE = "last-captured-exit.txt"
    private const val MAX_LOG_CHARS = 64000

    @Synchronized fun read(context: android.content.Context): String = runCatching {
        File(context.filesDir, FILE_NAME).takeIf { it.isFile }?.readText(Charsets.UTF_8).orEmpty()
    }.getOrDefault("")

    @Synchronized fun clear(context: android.content.Context) { runCatching { File(context.filesDir, FILE_NAME).delete() } }

    @Synchronized private fun append(context: android.content.Context, message: String) {
        runCatching {
            val file = File(context.filesDir, FILE_NAME)
            val old = if (file.isFile) file.readText(Charsets.UTF_8) else ""
            file.writeText((old + "\n\n" + message).takeLast(MAX_LOG_CHARS), Charsets.UTF_8)
        }
    }

    fun breadcrumb(context: android.content.Context, event: String) {
        val runtime = Runtime.getRuntime()
        val used = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val max = runtime.maxMemory() / (1024L * 1024L)
        append(context, "[EVENT] " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date()) + " | " + event.take(300) + " | heap=" + used + "/" + max + "MB")
    }

    fun recordException(context: android.content.Context, tag: String, error: Throwable) {
        val trace = java.io.StringWriter()
        error.printStackTrace(java.io.PrintWriter(trace))
        append(context, buildString {
            appendLine("JAVA / KOTLIN ERROR: " + tag)
            appendLine("Time: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date()))
            appendLine("Exception: " + error.javaClass.name)
            appendLine("Message: " + (error.localizedMessage ?: "No message"))
            appendLine("Thread: " + Thread.currentThread().name)
            appendLine()
            append(trace.toString())
        })
    }

    fun install(context: android.content.Context) {
        val app = context.applicationContext
        breadcrumb(app, "Crash diagnostics installed")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val trace = java.io.StringWriter()
            error.printStackTrace(java.io.PrintWriter(trace))
            append(app, buildString {
                appendLine("JAVA / KOTLIN FATAL CRASH")
                appendLine("Time: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date()))
                appendLine("Thread: " + thread.name)
                appendLine("Exception: " + error.javaClass.name)
                appendLine("Message: " + (error.localizedMessage ?: "No message"))
                appendLine()
                append(trace.toString())
            })
            previous?.uncaughtException(thread, error)
        }
    }

    fun capturePreviousProcessExit(context: android.content.Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return
            val marker = File(context.filesDir, LAST_EXIT_FILE)
            val last = marker.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: 0L
            val exit = manager.getHistoricalProcessExitReasons(context.packageName, 0, 10).firstOrNull { info ->
                info.timestamp > last && (info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || info.reason == ApplicationExitInfo.REASON_CRASH || info.reason == ApplicationExitInfo.REASON_ANR)
            } ?: return
            val report = buildString {
                appendLine(when (exit.reason) {
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE CRASH"
                    ApplicationExitInfo.REASON_CRASH -> "JAVA / APP CRASH"
                    ApplicationExitInfo.REASON_ANR -> "APP NOT RESPONDING (ANR)"
                    else -> "PROCESS EXIT"
                })
                appendLine("Time: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(exit.timestamp)))
                appendLine("Process: " + exit.processName)
                appendLine("Reason code: " + exit.reason)
                appendLine("Description: " + (exit.description ?: "Not provided by Android"))
                appendLine("Status: " + exit.status)
                appendLine("Importance: " + exit.importance)
                appendLine("PSS: " + exit.pss + " bytes")
                appendLine("RSS: " + exit.rss + " bytes")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    appendLine()
                    appendLine("Android-provided trace:")
                    val traceText = runCatching { exit.traceInputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "Android did not provide a trace for this exit." }.getOrDefault("Unable to read Android-provided trace.")
                    append(traceText)
                } else appendLine("Native trace requires Android 12 or newer.")
            }
            append(context.applicationContext, report)
            runCatching { marker.writeText(exit.timestamp.toString()) }
        }
    }
}

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLogStore.install(applicationContext)
        CrashLogStore.capturePreviousProcessExit(applicationContext)
        enableEdgeToEdge()
        setContent { App(vm) }
    }
}

@Composable
fun App(vm: ChatViewModel) {
    val dark = isSystemInDarkTheme()
    val pal = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(primary=pal.acc,onPrimary=Color.White,background=pal.bg,surface=pal.bg,onSurface=pal.ink,onSurfaceVariant=pal.mute,outline=pal.line,outlineVariant=pal.line)
        else lightColorScheme(primary=pal.acc,onPrimary=Color.White,background=pal.bg,surface=pal.bg,onSurface=pal.ink,onSurfaceVariant=pal.mute,outline=pal.line,outlineVariant=pal.line)
    MaterialTheme(colorScheme=scheme) {
        val drawer=rememberDrawerState(DrawerValue.Closed); val scope=rememberCoroutineScope()
        var showModel by remember { mutableStateOf(false) }; var showSet by remember { mutableStateOf(false) }
        var showTools by remember { mutableStateOf(false) }; var showSearch by remember { mutableStateOf(false) }; var showCrashLog by remember { mutableStateOf(false) }
        var exportChat by remember { mutableStateOf<Chat?>(null) }
        var composerText by remember { mutableStateOf("") }
        var isEditing by remember { mutableStateOf(false) }
        val context = LocalContext.current
        var crashLog by remember { mutableStateOf(CrashLogStore.read(context)) }
        LaunchedEffect(Unit) { if (crashLog.isNotBlank()) showCrashLog = true }
        fun saveAutomaticDocument(uri: android.net.Uri?, request: PendingDocument?) {
            if (request == null) return
            if (uri == null) { vm.clearPendingDocument(); return }
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri)
                            ?: error("Could not open the selected file.")
                        output.use { DocumentExporter.writeDocument(it, request) }
                    }
                }
                val message = if (result.isSuccess) {
                    request.format.uppercase() + " document saved."
                } else {
                    "Document creation failed: " + (result.exceptionOrNull()?.localizedMessage ?: "unknown error")
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                vm.clearPendingDocument()
            }
        }
        val automaticPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            saveAutomaticDocument(uri, vm.pendingDocument)
        }
        val automaticDocxPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) { uri ->
            saveAutomaticDocument(uri, vm.pendingDocument)
        }
        val automaticXlsxPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
            saveAutomaticDocument(uri, vm.pendingDocument)
        }
        LaunchedEffect(vm.pendingDocument?.id) {
            val request = vm.pendingDocument ?: return@LaunchedEffect
            val safeTitle = request.title.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48).ifBlank { "document" }
            when (request.format.lowercase()) {
                "pdf" -> automaticPdfPicker.launch("$safeTitle.pdf")
                "docx" -> automaticDocxPicker.launch("$safeTitle.docx")
                "xlsx" -> automaticXlsxPicker.launch("$safeTitle.xlsx")
            }
        }
        val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if(uri!=null) vm.importModel(uri) }
        fun saveExport(uri: android.net.Uri?, format: String) {
            val data = exportChat ?: return
            if (uri == null) return
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri) ?: error("Cannot open the selected file.")
                        output.use { stream ->
                            when (format) {
                                "pdf" -> DocumentExporter.writePdf(stream, data)
                                "docx" -> DocumentExporter.writeDocx(stream, data)
                                "xlsx" -> DocumentExporter.writeXlsx(stream, data)
                            }
                        }
                    }
                }
                Toast.makeText(context, if (result.isSuccess) "${format.uppercase()} saved." else "Export failed: ${result.exceptionOrNull()?.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
        val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> saveExport(uri, "pdf") }
        val docxPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) { uri -> saveExport(uri, "docx") }
        val xlsxPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri -> saveExport(uri, "xlsx") }
        val chat = vm.chats.firstOrNull { it.id == vm.curId }
        ModalNavigationDrawer(drawerState=drawer,drawerContent={ ModalDrawerSheet(drawerContainerColor=pal.side) { Sidebar(vm,pal,onSettings={showSet=true}) { scope.launch { drawer.close() } } } }) {
            Column(Modifier.fillMaxSize().background(pal.bg).safeDrawingPadding()) {
                TopBar(vm,pal,{scope.launch{drawer.open()}},{showModel=true},{showTools=true},{crashLog=CrashLogStore.read(context);showCrashLog=true})
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if(chat==null||chat.msgs.isEmpty()) Empty(vm,pal)
                    else Messages(chat,vm,pal,onEdit={edited->composerText=edited;isEditing=true})
                }
                if(vm.busy) {
                    LinearProgressIndicator(
                        modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp).height(3.dp),
                        color=pal.acc,
                        trackColor=pal.line
                    )
                }
                if(vm.status.isNotBlank()) Text(vm.status,color=pal.mute,fontSize=13.sp,textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp, vertical=3.dp))
                ContextUsage(vm,pal)
                Composer(vm,pal,composerText,{composerText=it},isEditing,{
                    vm.cancelEdit();isEditing=false
                },onSend={isEditing=false})
            }
        }
        if(showModel) ModelDialog(vm,pal,{picker.launch(arrayOf("*/*"))}){showModel=false}
        if(showSet) SettingsDialog(vm,pal){showSet=false}
        if(showTools) ToolsDialog(
            pal = pal,
            hasChat = chat != null,
            onPdf = { chat?.let { exportChat=it; pdfPicker.launch(exportFileName(it,"pdf")); showTools=false } },
            onDocx = { chat?.let { exportChat=it; docxPicker.launch(exportFileName(it,"docx")); showTools=false } },
            onXlsx = { chat?.let { exportChat=it; xlsxPicker.launch(exportFileName(it,"xlsx")); showTools=false } },
            onSearch = { showTools=false; showSearch=true },
            onClose = { showTools=false }
        )
        if(showSearch) WebSearchDialog(pal) { showSearch=false }
        if(showCrashLog) CrashLogDialog(pal,crashLog,onClear={CrashLogStore.clear(context);crashLog=""},onClose={showCrashLog=false})
    }
}
@Composable
fun TopBar(vm:ChatViewModel,pal:Pal,onMenu:()->Unit,onModel:()->Unit,onTools:()->Unit,onCrashLog:()->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        TextButton(onMenu){Text("☰",color=pal.ink,fontSize=20.sp)}
        Text(vm.modelName?:"No model — tap to import",color=pal.ink,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
            modifier=Modifier.weight(1f,fill=false).clip(RoundedCornerShape(20.dp)).background(pal.card).border(1.dp,pal.line,RoundedCornerShape(20.dp)).clickable(onClick=onModel).padding(horizontal=14.dp,vertical=6.dp))
        Spacer(Modifier.weight(1f)); TextButton(onCrashLog){Text("Logs",color=pal.ink)}; TextButton(onTools){Text("Tools",color=pal.ink)}
    }
}
@Composable
fun Sidebar(vm:ChatViewModel,pal:Pal,onSettings:()->Unit,close:()->Unit) {
    Column(Modifier.fillMaxHeight().padding(12.dp)) {
        Text("PocketGenie",fontFamily=FontFamily.Serif,fontSize=22.sp,color=pal.ink,modifier=Modifier.padding(8.dp))
        Button(onClick={vm.newChat();close()},modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=pal.acc,contentColor=Color.White)){Text("+ New chat")}
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(vm.chats.reversed(),key={it.id}){c-> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if(c.id==vm.curId)pal.line else Color.Transparent).clickable{vm.open(c.id);close()}.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                Text(c.title,Modifier.weight(1f),color=pal.ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text("✕",color=pal.mute,modifier=Modifier.clickable{vm.delete(c.id)}.padding(4.dp))
            }}
        }
        Divider(color=pal.line,modifier=Modifier.padding(vertical=8.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable{onSettings();close()}.padding(horizontal=12.dp,vertical=14.dp),
            verticalAlignment=Alignment.CenterVertically
        ) {
            Text("⚙",color=pal.ink,fontSize=19.sp)
            Text("Settings",color=pal.ink,fontSize=15.sp,modifier=Modifier.padding(start=12.dp))
        }
    }
}
@Composable
fun Empty(vm:ChatViewModel,pal:Pal) {
    Column(Modifier.fillMaxSize().padding(32.dp),Arrangement.Center,Alignment.CenterHorizontally) {
        Text("What's on your mind?",fontFamily=FontFamily.Serif,fontSize=30.sp,color=pal.ink,textAlign=TextAlign.Center); Spacer(Modifier.height(8.dp))
        Text(if(vm.modelName!=null) "Chatting with \${vm.modelName}" else "Tap the model button above to import a GGUF file.",color=pal.mute,textAlign=TextAlign.Center)
    }
}
@Composable
fun Messages(chat:Chat,vm:ChatViewModel,pal:Pal,onEdit:(String)->Unit) {
    val list=chat.msgs
    LazyColumn(Modifier.fillMaxSize(),reverseLayout=true,contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp)) {
        items(list.size){k->
            val i=list.size-1-k
            Bubble(chat,list[i],i,i==list.size-1,vm,pal,onEdit)
        }
    }
}
@Composable
fun Bubble(chat:Chat,m:Msg,messageIndex:Int,isLast:Boolean,vm:ChatViewModel,pal:Pal,onEdit:(String)->Unit) {
    val clip=LocalClipboardManager.current
    if(m.role=="user") Box(Modifier.fillMaxWidth().padding(start=48.dp,top=8.dp,bottom=8.dp),Alignment.CenterEnd) {
        Text(m.content,color=pal.ink,fontSize=16.sp,modifier=Modifier.clip(RoundedCornerShape(16.dp)).background(pal.user).padding(horizontal=14.dp,vertical=9.dp))
    } else Column(Modifier.fillMaxWidth().padding(vertical=8.dp)) {
        if(m.content.isEmpty()) Text("●",color=pal.acc) else Markdown(m.content,pal)
        if(m.content.isNotEmpty() && m.responseTimeMs!=null) {
            val seconds=m.responseTimeMs/1000.0
            Text("Response time: "+(if(seconds<60) String.format(java.util.Locale.US,"%.2f s",seconds) else String.format(java.util.Locale.US,"%.1f min",seconds/60.0)),color=pal.mute,fontSize=11.sp,modifier=Modifier.padding(start=4.dp,top=4.dp))
        }
        if(m.content.isNotEmpty()&&!(vm.busy&&isLast)) Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={
                val edited=vm.beginEditForAssistant(messageIndex)
                if(edited!=null)onEdit(edited)
            },enabled=!vm.busy,modifier=Modifier.size(36.dp)) {
                Text("✎",color=pal.mute,fontSize=19.sp)
            }
            IconButton(onClick={vm.retryAtAssistant(messageIndex)},enabled=!vm.busy,modifier=Modifier.size(36.dp)) {
                Text("↻",color=pal.mute,fontSize=21.sp)
            }
            IconButton(onClick={clip.setText(AnnotatedString(m.content))},modifier=Modifier.size(36.dp)) {
                Text("⧉",color=pal.mute,fontSize=19.sp)
            }
        }
    }
}
@Composable
fun ContextUsage(vm:ChatViewModel,pal:Pal) {
    if(vm.modelName==null)return
    val capacity=vm.contextCapacity.coerceAtLeast(1)
    val used=vm.contextUsed.coerceAtLeast(0)
    val progress=(used.toFloat()/capacity.toFloat()).coerceIn(0f,1f)
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable{vm.toggleContextExpanded()}.padding(vertical=5.dp),
            verticalAlignment=Alignment.CenterVertically
        ) {
            Text("Context $used / $capacity",color=pal.mute,fontSize=12.sp,modifier=Modifier.weight(1f))
            Text(if(vm.contextExpanded)"⌃" else "⌄",color=pal.mute,fontSize=16.sp)
        }
        if(vm.contextExpanded) {
            Column(Modifier.fillMaxWidth().padding(bottom=7.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                LinearProgressIndicator(progress=progress,modifier=Modifier.fillMaxWidth().height(5.dp),color=pal.acc,trackColor=pal.line)
                Text("${(progress*100).toInt()}% of the active context window in use",color=pal.mute,fontSize=11.sp)
                Text("Counts prompt and generated tokens currently held by llama.cpp. Context capacity changes take effect after reloading the model.",color=pal.mute,fontSize=11.sp,lineHeight=15.sp)
            }
        }
    }
}
@Composable
fun Composer(
    vm:ChatViewModel,
    pal:Pal,
    text:String,
    onTextChange:(String)->Unit,
    isEditing:Boolean,
    onCancelEdit:()->Unit,
    onSend:()->Unit
) {
    var showThinkingLevels by remember{mutableStateOf(false)}
    val shape=RoundedCornerShape(22.dp)
    Column(Modifier.padding(12.dp).fillMaxWidth()) {
        if(isEditing) Row(Modifier.fillMaxWidth().padding(start=8.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("Editing message",color=pal.mute,fontSize=12.sp,modifier=Modifier.weight(1f))
            TextButton(onCancelEdit){Text("Cancel",color=pal.acc,fontSize=12.sp)}
        }
        Row(Modifier.fillMaxWidth().padding(start=4.dp,bottom=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Row(Modifier.clip(RoundedCornerShape(18.dp)).background(if(vm.settings.thinkingEnabled)pal.user else pal.card).border(1.dp,if(vm.settings.thinkingEnabled)pal.acc else pal.line,RoundedCornerShape(18.dp)).clickable{
                val enabled=!vm.settings.thinkingEnabled
                vm.saveSettings(vm.settings.copy(thinkingEnabled=enabled))
                showThinkingLevels=enabled
            }.padding(horizontal=10.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("🧠",fontSize=15.sp)
                Text(if(vm.settings.thinkingEnabled) "On" else "Off",color=pal.ink,fontSize=12.sp,modifier=Modifier.padding(start=5.dp))
                Text("⌄",color=pal.mute,fontSize=12.sp,modifier=Modifier.padding(start=3.dp))
            }
            Row(Modifier.clip(RoundedCornerShape(18.dp)).background(if(vm.settings.autoWebSearch)pal.user else pal.card).border(1.dp,if(vm.settings.autoWebSearch)pal.acc else pal.line,RoundedCornerShape(18.dp)).clickable{
                vm.saveSettings(vm.settings.copy(autoWebSearch=!vm.settings.autoWebSearch))
            }.padding(horizontal=10.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("🌐",fontSize=15.sp)
                Text(if(vm.settings.autoWebSearch) "On" else "Off",color=pal.ink,fontSize=12.sp,modifier=Modifier.padding(start=5.dp))
            }
            if(vm.settings.thinkingEnabled) Text("Level: "+vm.settings.thinkingLevel,color=pal.mute,fontSize=11.sp)
        }
        if(showThinkingLevels) {
            Row(Modifier.fillMaxWidth().padding(start=4.dp,bottom=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf("Low","Medium","High").forEach { level ->
                    FilterChip(selected=vm.settings.thinkingLevel==level,onClick={
                        vm.saveSettings(vm.settings.copy(thinkingLevel=level))
                        showThinkingLevels=false
                    },label={Text(level,fontSize=12.sp)})
                }
                TextButton(onClick={showThinkingLevels=false}){Text("Done",color=pal.mute,fontSize=12.sp)}
            }
        }
        Row(Modifier.fillMaxWidth().clip(shape).background(pal.card).border(1.dp,pal.line,shape).padding(start=16.dp,end=8.dp,top=8.dp,bottom=8.dp),verticalAlignment=Alignment.Bottom) {
            Box(Modifier.weight(1f).padding(vertical=8.dp)) {
                if(text.isEmpty()) Text("Message your local model",color=pal.mute,fontSize=16.sp)
                BasicTextField(text,onTextChange,modifier=Modifier.fillMaxWidth(),maxLines=6,textStyle=TextStyle(color=pal.ink,fontSize=16.sp),cursorBrush=SolidColor(pal.acc))
            }
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(pal.acc).clickable{
                if(vm.busy)vm.stop()
                else if(text.isNotBlank()){vm.send(text.trim());onTextChange("");onSend()}
            },Alignment.Center){Text(if(vm.busy)"■" else "↑",color=Color.White,fontSize=18.sp)}
        }
    }
}
@Composable
fun ModelDialog(vm:ChatViewModel,pal:Pal,onImport:()->Unit,onClose:()->Unit) {
    AlertDialog(onDismissRequest=onClose,containerColor=pal.bg,title={Text("Model",fontFamily=FontFamily.Serif,color=pal.ink)},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if(vm.models.isEmpty()) Text("No models yet. Import a .gguf file from your phone.",color=pal.mute)
            vm.models.forEach{n->val shape=RoundedCornerShape(8.dp);Row(Modifier.fillMaxWidth().padding(top=6.dp).clip(shape).border(1.dp,if(n==vm.modelName)pal.acc else pal.line,shape).clickable{vm.loadModel(n)}.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                Text(n,Modifier.weight(1f),color=pal.ink,fontSize=14.sp);Text("✕",color=pal.mute,modifier=Modifier.clickable{vm.deleteModel(n)}.padding(4.dp))
            }}
            Spacer(Modifier.height(14.dp));Button(onClick=onImport,enabled=!vm.busy,colors=ButtonDefaults.buttonColors(containerColor=pal.acc,contentColor=Color.White)){Text("Import .gguf file")}
            if(vm.status.isNotBlank()) Text(vm.status,color=pal.mute,fontSize=13.sp,modifier=Modifier.padding(top=10.dp))
        }
    },confirmButton={TextButton(onClose){Text("Close",color=pal.acc)}})
}
@Composable
fun SettingsDialog(vm:ChatViewModel,pal:Pal,onClose:()->Unit) {
    var sys by remember{mutableStateOf(vm.settings.system)}
    var temp by remember{mutableStateOf(vm.settings.temp.toString())}
    var maxT by remember{mutableStateOf(vm.settings.maxTokens.toString())}
    var ctx by remember{mutableStateOf(vm.settings.nCtx.toString())}
    var autoWeb by remember{mutableStateOf(vm.settings.autoWebSearch)}
    var thinkingEnabled by remember{mutableStateOf(vm.settings.thinkingEnabled)}
    var thinkingLevel by remember{mutableStateOf(vm.settings.thinkingLevel)}
    var webConnect by remember{mutableStateOf(vm.settings.webConnectTimeoutSec.toString())}
    var webRead by remember{mutableStateOf(vm.settings.webReadTimeoutSec.toString())}
    var webWait by remember{mutableStateOf(vm.settings.webMaxWaitSec.toString())}
    var webCache by remember{mutableStateOf(vm.settings.webCacheSec.toString())}
    var webResults by remember{mutableStateOf(vm.settings.webMaxResults.toString())}
    var webRetry by remember{mutableStateOf(vm.settings.webRetry)}
    var cpuThreads by remember{mutableStateOf(vm.settings.cpuThreads.toString())}
    var modelRam by remember{mutableStateOf(vm.settings.modelRamMb.toString())}
    var promptBatch by remember{mutableStateOf(vm.settings.promptBatchSize.toString())}
    val num=KeyboardOptions(keyboardType=KeyboardType.Number)
    AlertDialog(onDismissRequest=onClose,containerColor=pal.bg,title={Text("Settings",fontFamily=FontFamily.Serif,color=pal.ink)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(sys,{sys=it},label={Text("System prompt")},minLines=3,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(temp,{temp=it},label={Text("Temperature")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
            OutlinedTextField(maxT,{maxT=it},label={Text("Max tokens per reply")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(ctx,{ctx=it},label={Text("Context size")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            Text("Mobile-safe range: 512–8192 tokens. Larger contexts can cause memory pressure and app crashes.",color=pal.mute,fontSize=12.sp)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(checked=thinkingEnabled,onCheckedChange={thinkingEnabled=it})
                Column(Modifier.weight(1f)) {
                    Text("Thinking mode",color=pal.ink)
                    Text("Use additional reasoning guidance; higher levels may take longer.",color=pal.mute,fontSize=12.sp)
                }
            }
            if(thinkingEnabled) {
                Text("Thinking level",color=pal.ink,fontSize=13.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                    listOf("Low","Medium","High").forEach { level ->
                        FilterChip(selected=thinkingLevel==level,onClick={thinkingLevel=level},label={Text(level)})
                    }
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(checked=autoWeb,onCheckedChange={autoWeb=it})
                Column(Modifier.weight(1f)) {
                    Text("Automatic web search",color=pal.ink)
                    Text("Search automatically for current or changing information.",color=pal.mute,fontSize=12.sp)
                }
            }
            Divider(color=pal.line)
            Text("Performance & Memory",color=pal.ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            Text("CPU threads: 0 = automatic. More threads can improve speed but may increase heat and battery use.",color=pal.mute,fontSize=12.sp)
            OutlinedTextField(cpuThreads,{cpuThreads=it},label={Text("CPU threads (0 = Auto, 1–8)")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            Text("Model RAM allocation target. GGUF weights are loaded into native RAM (not memory-mapped); remaining budget determines the maximum context size. Android may still need additional memory, so this is a target rather than an OS-enforced hard cap.",color=pal.mute,fontSize=12.sp)
            OutlinedTextField(modelRam,{modelRam=it},label={Text("Model RAM allocation (MB; 1024–6144)")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            Text("Prompt batch size controls prompt-processing memory and speed. Lower values use less RAM; higher values may prefill faster.",color=pal.mute,fontSize=12.sp)
            OutlinedTextField(promptBatch,{promptBatch=it},label={Text("Prompt batch size (32–256)")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            Divider(color=pal.line)
            Text("Web Search settings",color=pal.ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            Text("These values apply to the next search immediately after saving.",color=pal.mute,fontSize=12.sp)
            OutlinedTextField(webConnect,{webConnect=it},label={Text("Connection timeout (seconds)")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(webRead,{webRead=it},label={Text("Response/read timeout (seconds)")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(webWait,{webWait=it},label={Text("Maximum total search wait (seconds)")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(webCache,{webCache=it},label={Text("Cache duration (seconds; 0 = off)")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(webResults,{webResults=it},label={Text("Maximum search results (1–10)")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(checked=webRetry,onCheckedChange={webRetry=it})
                Column(Modifier.weight(1f)) {
                    Text("Retry once if search fails",color=pal.ink)
                    Text("May improve reliability on unstable networks, but can increase waiting time.",color=pal.mute,fontSize=12.sp)
                }
            }
            Text("Context size applies the next time a model is loaded.",color=pal.mute,fontSize=12.sp)
        }
    },confirmButton={TextButton({vm.saveSettings(Settings(sys,temp.toFloatOrNull()?:0.7f,maxT.toIntOrNull()?:1024,(ctx.toIntOrNull()?:4096).coerceIn(512,8192),autoWeb,thinkingEnabled,thinkingLevel,(webConnect.toIntOrNull()?:5).coerceIn(1,15),(webRead.toIntOrNull()?:8).coerceIn(1,20),(webWait.toIntOrNull()?:13).coerceIn(5,60),(webCache.toIntOrNull()?:45).coerceIn(0,600),(webResults.toIntOrNull()?:5).coerceIn(1,10),webRetry,(cpuThreads.toIntOrNull()?:0).coerceIn(0,8),(modelRam.toIntOrNull()?:4096).coerceIn(1024,6144),(promptBatch.toIntOrNull()?:64).coerceIn(32,256)));onClose()}){Text("Save",color=pal.acc)}},
        dismissButton={TextButton(onClose){Text("Cancel",color=pal.mute)}})
}

private fun exportFileName(chat: Chat, extension: String): String {
    val safeTitle = chat.title.ifBlank { "conversation" }.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48)
    return "${safeTitle}.${extension}"
}

@Composable
fun ToolsDialog(
    pal: Pal,
    hasChat: Boolean,
    onPdf: () -> Unit,
    onDocx: () -> Unit,
    onXlsx: () -> Unit,
    onSearch: () -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = pal.bg,
        title = { Text("Tools & Export", fontFamily = FontFamily.Serif, color = pal.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Export the active conversation", color = pal.mute, fontSize = 13.sp)
                Button(onClick = onPdf, enabled = hasChat, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = pal.acc, contentColor = Color.White)) { Text("Save as PDF") }
                Button(onClick = onDocx, enabled = hasChat, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = pal.acc, contentColor = Color.White)) { Text("Save as DOCX") }
                Button(onClick = onXlsx, enabled = hasChat, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = pal.acc, contentColor = Color.White)) { Text("Save as XLSX") }
                Divider(color = pal.line)
                Button(onClick = onSearch, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = pal.user, contentColor = pal.ink)) { Text("Search the web") }
                Text("File export works offline. Web search needs an internet connection.", color = pal.mute, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClose) { Text("Close", color = pal.acc) } }
    )
}

@Composable
fun WebSearchDialog(pal: Pal, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<WebResult>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = pal.bg,
        title = { Text("Web search", fontFamily = FontFamily.Serif, color = pal.ink) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search the web") }
                )
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            error = ""
                            results = emptyList()
                            try {
                                results = WebSearch.search(query)
                                if (results.isEmpty()) error = "No results found. Try a different search."
                            } catch (e: Exception) {
                                error = e.localizedMessage ?: "Search failed. Check your internet connection."
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = query.isNotBlank() && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = pal.acc, contentColor = Color.White)
                ) { Text(if (busy) "Searching…" else "Search") }
                if (error.isNotBlank()) Text(error, color = pal.mute, fontSize = 13.sp)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    results.forEach { result ->
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                runCatching { uriHandler.openUri(result.url) }
                            }.padding(vertical = 8.dp)
                        ) {
                            Text(result.title, color = pal.acc, fontSize = 15.sp)
                            if (result.snippet.isNotBlank()) Text(result.snippet, color = pal.ink, fontSize = 13.sp)
                            Text(result.url, color = pal.mute, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Divider(color = pal.line)
                    }
                }
                Text("Search queries are sent to DuckDuckGo. Opened pages use your browser.", color = pal.mute, fontSize = 11.sp)
            }
        },
        confirmButton = { TextButton(onClose) { Text("Done", color = pal.acc) } }
    )
}


@Composable
fun CrashLogDialog(pal: Pal, log: String, onClear: () -> Unit, onClose: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = pal.bg,
        title = { Text("Last crash log", fontFamily = FontFamily.Serif, color = pal.ink) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                Text(
                    if (log.isBlank()) "No crash has been recorded yet. Java/Kotlin fatal exceptions and Android-reported native crashes will appear here after the app is reopened."
                    else log,
                    color = pal.ink,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                )
                if (log.isNotBlank()) {
                    Text("Stored locally on this device. The OS may restrict full native tombstone details.", color = pal.mute, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }, enabled = log.isNotBlank()) { Text("Copy", color = pal.acc) }
                TextButton(onClick = onClear, enabled = log.isNotBlank()) { Text("Clear", color = pal.acc) }
                TextButton(onClick = onClose) { Text("Close", color = pal.ink) }
            }
        }
    )
}
