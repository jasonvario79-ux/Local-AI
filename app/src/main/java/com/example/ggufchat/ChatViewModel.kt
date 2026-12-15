package com.example.ggufchat
import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Msg(val role:String,val content:String)
data class Chat(val id:String,val title:String,val msgs:List<Msg>)
data class Settings(val system:String="",val temp:Float=0.7f,val maxTokens:Int=1024,val nCtx:Int=4096)

class ChatViewModel(app:Application):AndroidViewModel(app) {
    private val bridge=LlamaBridge()
    private val prefs=app.getSharedPreferences("gguf_chat",0)
    private val modelDir=File(app.filesDir,"models").apply{mkdirs()}
    private val chatFile=File(app.filesDir,"chats.json")
    private val threads=(Runtime.getRuntime().availableProcessors()-2).coerceIn(2,6)
    @Volatile private var stopFlag=false
    var chats by mutableStateOf(listOf<Chat>());private set
    var curId by mutableStateOf<String?>(null);private set
    var modelName by mutableStateOf<String?>(null);private set
    var models by mutableStateOf(listOf<String>());private set
    var status by mutableStateOf("");private set
    var busy by mutableStateOf(false);private set
    var settings by mutableStateOf(Settings(prefs.getString("sys","")?: "",prefs.getFloat("temp",0.7f),prefs.getInt("max",1024),prefs.getInt("ctx",4096)));private set
    init {loadChats();refreshModels();prefs.getString("last",null)?.let{if(File(modelDir,it).exists())loadModel(it)}}
    fun newChat(){curId=null}
    fun open(id:String){curId=id}
    fun delete(id:String){if(busy)return;chats=chats.filter{it.id!=id};if(curId==id)curId=null;saveChats()}
    private fun update(id:String,f:(Chat)->Chat){chats=chats.map{if(it.id==id)f(it) else it}}
    fun send(text:String){
        if(busy||text.isBlank())return
        if(modelName==null){status="Import and load a GGUF model first.";return}
        status="";var id=curId
        if(id==null){id=UUID.randomUUID().toString();chats=chats+Chat(id,text.take(40),emptyList());curId=id}
        update(id){it.copy(msgs=it.msgs+Msg("user",text))};generate(id)
    }
    fun retry(){val id=curId?:return;if(busy)return;update(id){it.copy(msgs=it.msgs.dropLastWhile{m->m.role=="assistant"})};generate(id)}
    fun stop(){stopFlag=true}
    private fun generate(id:String){
        val history=chats.first{it.id==id}.msgs
        update(id){it.copy(msgs=it.msgs+Msg("assistant",""))};busy=true;stopFlag=false;val s=settings
        viewModelScope.launch(Dispatchers.Default){
            val roles=ArrayList<String>();val contents=ArrayList<ByteArray>()
            if(s.system.isNotBlank()){roles+="system";contents+=s.system.toByteArray()}
            history.forEach{roles+=it.role;contents+=it.content.toByteArray()}
            val sb=StringBuilder()
            val code=try{bridge.nativeGenerate(roles.toTypedArray(),contents.toTypedArray(),s.temp,s.maxTokens){b->
                sb.append(String(b,Charsets.UTF_8));val snap=sb.toString();update(id){c->c.copy(msgs=c.msgs.dropLast(1)+Msg("assistant",snap))};!stopFlag
            }}catch(e:Throwable){-2}
            var text=sb.toString();val sep=if(text.isEmpty())"" else "\n\n"
            if(code == -1)text+=sep+"This conversation no longer fits in the context window. Start a new chat, or raise the context size in Settings and reload the model."
            if(code == -2)text+=sep+"Generation failed. Try reloading the model."
            update(id){c->c.copy(msgs=c.msgs.dropLast(1)+if(text.isBlank())emptyList() else listOf(Msg("assistant",text)))}
            val tps=bridge.nativeSpeed();status=if(tps>0f)"%.1f tokens/sec".format(tps) else "";busy=false;saveChats()
        }
    }
    fun refreshModels(){models=modelDir.listFiles{f->f.name.endsWith(".gguf",true)}?.map{it.name}?.sorted()?:emptyList()}
    private fun doLoad(name:String){
        status="Loading $name…";modelName=null
        val ok=bridge.nativeLoad(File(modelDir,name).absolutePath,settings.nCtx,threads)
        modelName=if(ok)name else null
        status=if(ok)"" else "Could not load $name. The file may be unsupported, damaged, or too big for this phone's memory."
        if(ok)prefs.edit().putString("last",name).apply()
    }
    fun loadModel(name:String){if(busy)return;busy=true;viewModelScope.launch(Dispatchers.Default){try{doLoad(name)}finally{busy=false}}}
    fun deleteModel(name:String){if(busy)return;if(modelName==name){bridge.nativeFree();modelName=null};File(modelDir,name).delete();refreshModels()}
    fun importModel(uri:Uri){
        if(busy)return;busy=true
        viewModelScope.launch(Dispatchers.IO){
            try{
                val cr=getApplication<Application>().contentResolver;var name="model.gguf";var size=-1L
                cr.query(uri,null,null,null,null)?.use{c->if(c.moveToFirst()){
                    val ni=c.getColumnIndex(OpenableColumns.DISPLAY_NAME);val si=c.getColumnIndex(OpenableColumns.SIZE)
                    if(ni>=0)name=c.getString(ni);if(si>=0&&!c.isNull(si))size=c.getLong(si)
                }}
                name=name.replace(Regex("[^A-Za-z0-9._-]"),"_")
                if(!name.lowercase().endsWith(".gguf")){status="Please choose a .gguf file.";return@launch}
                if(modelName==name){bridge.nativeFree();modelName=null}
                val out=File(modelDir,name)
                cr.openInputStream(uri)!!.use{input->out.outputStream().use{o->
                    val buf=ByteArray(1 shl 20);var done=0L;var last=-1
                    while(true){val n=input.read(buf);if(n<0)break;o.write(buf,0,n);done+=n
                        if(size>0){val p=(done*100/size).toInt();if(p!=last){last=p;status="Importing $name… $p%"}}
                    }
                }}
                refreshModels();doLoad(name)
            }catch(e:Exception){status="Import failed: \${e.message}"}finally{busy=false}
        }
    }
    fun saveSettings(s:Settings){settings=s;prefs.edit().putString("sys",s.system).putFloat("temp",s.temp).putInt("max",s.maxTokens).putInt("ctx",s.nCtx).apply()}
    private fun saveChats(){
        val arr=JSONArray()
        chats.forEach{c->val ms=JSONArray();c.msgs.forEach{m->ms.put(JSONObject().put("r",m.role).put("c",m.content))}
            arr.put(JSONObject().put("id",c.id).put("title",c.title).put("msgs",ms))}
        chatFile.writeText(arr.toString())
    }
    private fun loadChats(){
        try{if(!chatFile.exists())return;val arr=JSONArray(chatFile.readText())
            chats=(0 until arr.length()).map{i->val o=arr.getJSONObject(i);val ms=o.getJSONArray("msgs")
                Chat(o.getString("id"),o.getString("title"),(0 until ms.length()).map{Msg(ms.getJSONObject(it).getString("r"),ms.getJSONObject(it).getString("c"))})}
        }catch(_:Exception){}
    }
}