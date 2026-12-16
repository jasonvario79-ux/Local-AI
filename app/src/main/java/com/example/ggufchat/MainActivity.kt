package com.example.ggufchat
import android.os.Bundle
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

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); enableEdgeToEdge(); setContent { App(vm) } }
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
        var showTools by remember { mutableStateOf(false) }; var showSearch by remember { mutableStateOf(false) }
        var exportChat by remember { mutableStateOf<Chat?>(null) }
        val context = LocalContext.current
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
            val safeTitle = request.title.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48).ifBlank { "GeoMind_document" }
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
        ModalNavigationDrawer(drawerState=drawer,drawerContent={ ModalDrawerSheet(drawerContainerColor=pal.side) { Sidebar(vm,pal) { scope.launch { drawer.close() } } } }) {
            Column(Modifier.fillMaxSize().background(pal.bg).safeDrawingPadding()) {
                TopBar(vm,pal,{scope.launch{drawer.open()}},{showModel=true},{showSet=true},{showTools=true})
                Box(Modifier.weight(1f).fillMaxWidth()) { if(chat==null||chat.msgs.isEmpty()) Empty(vm,pal) else Messages(chat,vm,pal) }
                if(vm.status.isNotBlank()) Text(vm.status,color=pal.mute,fontSize=13.sp,textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp))
                Composer(vm,pal)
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
    }
}
@Composable
fun TopBar(vm:ChatViewModel,pal:Pal,onMenu:()->Unit,onModel:()->Unit,onSettings:()->Unit,onTools:()->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        TextButton(onMenu){Text("☰",color=pal.ink,fontSize=20.sp)}
        Text(vm.modelName?:"No model — tap to import",color=pal.ink,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
            modifier=Modifier.weight(1f,fill=false).clip(RoundedCornerShape(20.dp)).background(pal.card).border(1.dp,pal.line,RoundedCornerShape(20.dp)).clickable(onClick=onModel).padding(horizontal=14.dp,vertical=6.dp))
        Spacer(Modifier.weight(1f)); TextButton(onTools){Text("Tools",color=pal.ink)}; TextButton(onSettings){Text("Settings",color=pal.ink)}
    }
}
@Composable
fun Sidebar(vm:ChatViewModel,pal:Pal,close:()->Unit) {
    Column(Modifier.fillMaxHeight().padding(12.dp)) {
        Text("GeoMind AI",fontFamily=FontFamily.Serif,fontSize=22.sp,color=pal.ink,modifier=Modifier.padding(8.dp))
        Button(onClick={vm.newChat();close()},modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=pal.acc,contentColor=Color.White)){Text("+ New chat")}
        Spacer(Modifier.height(12.dp))
        LazyColumn { items(vm.chats.reversed(),key={it.id}){c-> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if(c.id==vm.curId)pal.line else Color.Transparent).clickable{vm.open(c.id);close()}.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
            Text(c.title,Modifier.weight(1f),color=pal.ink,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text("✕",color=pal.mute,modifier=Modifier.clickable{vm.delete(c.id)}.padding(4.dp))
        }}}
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
fun Messages(chat:Chat,vm:ChatViewModel,pal:Pal) {
    val list=chat.msgs
    LazyColumn(Modifier.fillMaxSize(),reverseLayout=true,contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp)) {
        items(list.size){k->val i=list.size-1-k; Bubble(list[i],i==list.size-1,vm,pal)}
    }
}
@Composable
fun Bubble(m:Msg,isLast:Boolean,vm:ChatViewModel,pal:Pal) {
    val clip=LocalClipboardManager.current
    if(m.role=="user") Box(Modifier.fillMaxWidth().padding(start=48.dp,top=8.dp,bottom=8.dp),Alignment.CenterEnd) {
        Text(m.content,color=pal.ink,fontSize=16.sp,modifier=Modifier.clip(RoundedCornerShape(16.dp)).background(pal.user).padding(horizontal=14.dp,vertical=9.dp))
    } else Column(Modifier.fillMaxWidth().padding(vertical=8.dp)) {
        if(m.content.isEmpty()) Text("●",color=pal.acc) else Markdown(m.content,pal)
        if(m.content.isNotEmpty()&&!(vm.busy&&isLast)) Row {
            TextButton({clip.setText(AnnotatedString(m.content))}){Text("Copy",color=pal.mute,fontSize=13.sp)}
            if(isLast) TextButton({vm.retry()}){Text("Retry",color=pal.mute,fontSize=13.sp)}
        }
    }
}
@Composable
fun Composer(vm:ChatViewModel,pal:Pal) {
    var text by remember{mutableStateOf("")}; val shape=RoundedCornerShape(22.dp)
    Row(Modifier.padding(12.dp).fillMaxWidth().clip(shape).background(pal.card).border(1.dp,pal.line,shape).padding(start=16.dp,end=8.dp,top=8.dp,bottom=8.dp),verticalAlignment=Alignment.Bottom) {
        Box(Modifier.weight(1f).padding(vertical=8.dp)) {
            if(text.isEmpty()) Text("Message your local model",color=pal.mute,fontSize=16.sp)
            BasicTextField(text,{text=it},modifier=Modifier.fillMaxWidth(),maxLines=6,textStyle=TextStyle(color=pal.ink,fontSize=16.sp),cursorBrush=SolidColor(pal.acc))
        }
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(pal.acc).clickable{if(vm.busy)vm.stop() else if(text.isNotBlank()){vm.send(text.trim());text=""}},Alignment.Center){Text(if(vm.busy)"■" else "↑",color=Color.White,fontSize=18.sp)}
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
    val num=KeyboardOptions(keyboardType=KeyboardType.Number)
    AlertDialog(onDismissRequest=onClose,containerColor=pal.bg,title={Text("Settings",fontFamily=FontFamily.Serif,color=pal.ink)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(sys,{sys=it},label={Text("System prompt")},minLines=3,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(temp,{temp=it},label={Text("Temperature")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
            OutlinedTextField(maxT,{maxT=it},label={Text("Max tokens per reply")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(ctx,{ctx=it},label={Text("Context size")},singleLine=true,keyboardOptions=num,modifier=Modifier.fillMaxWidth())
            Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(checked=autoWeb,onCheckedChange={autoWeb=it})
                Column(Modifier.weight(1f)) {
                    Text("Automatic web search",color=pal.ink)
                    Text("Search automatically for current or changing information.",color=pal.mute,fontSize=12.sp)
                }
            }
            Text("Context size applies the next time a model is loaded.",color=pal.mute,fontSize=12.sp)
        }
    },confirmButton={TextButton({vm.saveSettings(Settings(sys,temp.toFloatOrNull()?:0.7f,maxT.toIntOrNull()?:1024,(ctx.toIntOrNull()?:4096).coerceIn(512,32768),autoWeb));onClose()}){Text("Save",color=pal.acc)}},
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
