#include <jni.h>
#include <android/log.h>
#include <chrono>
#include <string>
#include <vector>
#include <algorithm>
#include "llama.h"
#define TAG "GGUFChat"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR,TAG,__VA_ARGS__)
static void llama_android_log(enum ggml_log_level level,const char* text,void*){
 int priority=ANDROID_LOG_INFO;
 if(level==GGML_LOG_LEVEL_ERROR)priority=ANDROID_LOG_ERROR;
 else if(level==GGML_LOG_LEVEL_WARN)priority=ANDROID_LOG_WARN;
 else if(level==GGML_LOG_LEVEL_DEBUG)priority=ANDROID_LOG_DEBUG;
 __android_log_write(priority,TAG,text);
}
static llama_model*g_model=nullptr;
static llama_context*g_ctx=nullptr;
static std::vector<llama_token>g_cache;
static int g_n_ctx=4096;
static int g_n_batch=64;
static int g_context_used=0;
static float g_tps=0.f;
static std::string bytes_to_string(JNIEnv*env,jbyteArray a){jsize n=env->GetArrayLength(a);std::string s((size_t)n,char(0));if(n>0)env->GetByteArrayRegion(a,0,n,reinterpret_cast<jbyte*>(&s[0]));return s;}
static void release_all(){if(g_ctx){llama_free(g_ctx);g_ctx=nullptr;}if(g_model){llama_model_free(g_model);g_model=nullptr;}g_cache.clear();g_context_used=0;g_tps=0.f;}
extern "C" JNIEXPORT jboolean JNICALL Java_com_example_ggufchat_LlamaBridge_nativeLoad(JNIEnv*env,jobject,jstring jpath,jint n_ctx,jint n_threads,jint n_batch,jint ram_budget_mb){
 static bool inited=false;if(!inited){llama_log_set(llama_android_log,nullptr);ggml_log_set(llama_android_log,nullptr);llama_backend_init();inited=true;}release_all();
 const char*path=env->GetStringUTFChars(jpath,nullptr);llama_model_params mp=llama_model_default_params();mp.load_mtp=false;mp.use_mmap=false;LOGE("Loading GGUF weights into RAM; configured model RAM target=%d MB",(int)ram_budget_mb);g_model=llama_model_load_from_file(path,mp);env->ReleaseStringUTFChars(jpath,path);if(!g_model)return JNI_FALSE;
 g_n_ctx=n_ctx;g_n_batch=std::max(32,std::min({n_ctx,n_batch,256}));g_context_used=0;llama_context_params cp=llama_context_default_params();cp.n_ctx=n_ctx;cp.n_batch=g_n_batch;cp.n_ubatch=std::min(g_n_batch,32);cp.n_threads=n_threads;cp.n_threads_batch=n_threads;
 g_ctx=llama_init_from_model(g_model,cp);if(!g_ctx){LOGE("context creation failed (out of memory?)");release_all();return JNI_FALSE;}return JNI_TRUE;
}
extern "C" JNIEXPORT void JNICALL Java_com_example_ggufchat_LlamaBridge_nativeFree(JNIEnv*,jobject){release_all();}
extern "C" JNIEXPORT jfloat JNICALL Java_com_example_ggufchat_LlamaBridge_nativeSpeed(JNIEnv*,jobject){return g_tps;}
extern "C" JNIEXPORT jint JNICALL Java_com_example_ggufchat_LlamaBridge_nativeContextUsed(JNIEnv*,jobject){return g_context_used;}
extern "C" JNIEXPORT jint JNICALL Java_com_example_ggufchat_LlamaBridge_nativeContextCapacity(JNIEnv*,jobject){return g_ctx?g_n_ctx:0;}
extern "C" JNIEXPORT jint JNICALL Java_com_example_ggufchat_LlamaBridge_nativeGenerate(JNIEnv*env,jobject,jobjectArray jroles,jobjectArray jcontents,jfloat temp,jint max_tokens,jobject cb){
 if(!g_model||!g_ctx)return -2;g_tps=0.f;const jsize n=env->GetArrayLength(jroles);std::vector<std::string>roles(n),contents(n);
 for(jsize i=0;i<n;i++){jstring jr=(jstring)env->GetObjectArrayElement(jroles,i);const char*r=env->GetStringUTFChars(jr,nullptr);roles[i]=r;env->ReleaseStringUTFChars(jr,r);env->DeleteLocalRef(jr);jbyteArray jc=(jbyteArray)env->GetObjectArrayElement(jcontents,i);contents[i]=bytes_to_string(env,jc);env->DeleteLocalRef(jc);}
 std::vector<llama_chat_message>msgs(n);for(jsize i=0;i<n;i++)msgs[i]={roles[i].c_str(),contents[i].c_str()};
 const char*tmpl=llama_model_chat_template(g_model,nullptr);std::vector<char>buf(8192);
 int len=tmpl?llama_chat_apply_template(tmpl,msgs.data(),msgs.size(),true,buf.data(),(int)buf.size()):-1;
 if(len<0){tmpl="chatml";len=llama_chat_apply_template(tmpl,msgs.data(),msgs.size(),true,buf.data(),(int)buf.size());}
 if(len>(int)buf.size()){buf.resize(len);len=llama_chat_apply_template(tmpl,msgs.data(),msgs.size(),true,buf.data(),(int)buf.size());}
 if(len<0)return -2;std::string prompt(buf.data(),(size_t)len);const llama_vocab*vocab=llama_model_get_vocab(g_model);
 int nt=-llama_tokenize(vocab,prompt.c_str(),(int)prompt.size(),nullptr,0,true,true);if(nt<=0)return -2;std::vector<llama_token>toks(nt);
 if(llama_tokenize(vocab,prompt.c_str(),(int)prompt.size(),toks.data(),(int)toks.size(),true,true)<0)return -2;
 if(toks.size()>1&&toks[0]==llama_vocab_bos(vocab)&&toks[1]==toks[0])toks.erase(toks.begin());g_context_used=(int)toks.size();if((int)toks.size()>=g_n_ctx-8)return -1;
 size_t keep=0;while(keep<g_cache.size()&&keep<toks.size()&&g_cache[keep]==toks[keep])keep++;if(keep>=toks.size())keep=toks.size()-1;
 if(!llama_memory_seq_rm(llama_get_memory(g_ctx),0,(llama_pos)keep,-1)){LOGE("model memory cannot roll back a partial prompt; clearing cache and rebuilding prompt");llama_memory_clear(llama_get_memory(g_ctx),true);g_cache.clear();keep=0;}else{g_cache.resize(keep);}
 llama_sampler*smpl=llama_sampler_chain_init(llama_sampler_chain_default_params());
 if(temp<=0.01f)llama_sampler_chain_add(smpl,llama_sampler_init_greedy());else{llama_sampler_chain_add(smpl,llama_sampler_init_top_k(40));llama_sampler_chain_add(smpl,llama_sampler_init_top_p(0.95f,1));llama_sampler_chain_add(smpl,llama_sampler_init_temp(temp));llama_sampler_chain_add(smpl,llama_sampler_init_dist(LLAMA_DEFAULT_SEED));}
 jclass cls=env->GetObjectClass(cb);jmethodID mid=env->GetMethodID(cls,"onToken","([B)Z");std::string pending;
 auto emit=[&](bool flush)->bool{size_t i=0,sz=pending.size();std::string out;while(i<sz){unsigned char c=(unsigned char)pending[i];size_t l=c<0x80?1:(c>>5)==6?2:(c>>4)==14?3:(c>>3)==30?4:0;if(l==0){i++;continue;}if(i+l>sz){if(flush)i=sz;break;}bool ok=true;for(size_t k=1;k<l;k++)if(((unsigned char)pending[i+k]>>6)!=2)ok=false;if(ok){out.append(pending,i,l);i+=l;}else i++;}pending.erase(0,i);if(out.empty())return true;jbyteArray ja=env->NewByteArray((jsize)out.size());env->SetByteArrayRegion(ja,0,(jsize)out.size(),reinterpret_cast<const jbyte*>(out.data()));jboolean cont=env->CallBooleanMethod(cb,mid,ja);env->DeleteLocalRef(ja);return cont;};
 int status=0;bool stopped=false;llama_token id=0;int n_cur=(int)keep;int n_gen=0;
 // Prefill in bounded chunks. Allocating a batch as large as the entire context
 // wastes substantial RAM on phones, especially with 3 GB Qwen3.5 GGUF files.
 for(size_t off=keep;off<toks.size();off+=(size_t)g_n_batch){
  const int count=(int)std::min((size_t)g_n_batch,toks.size()-off);
  llama_batch pb=llama_batch_init(count,0,1);
  if(!pb.token||!pb.pos||!pb.n_seq_id||!pb.seq_id||!pb.logits){
   llama_batch_free(pb);status=-2;LOGE("prompt batch allocation failed");break;
  }
  for(int i=0;i<count;i++){
   pb.token[i]=toks[off+(size_t)i];pb.pos[i]=(llama_pos)(off+(size_t)i);
   pb.n_seq_id[i]=1;pb.seq_id[i][0]=0;pb.logits[i]=(i==count-1)?1:0;
  }
  pb.n_tokens=count;
  const int rc=llama_decode(g_ctx,pb);llama_batch_free(pb);
  if(rc!=0){status=-2;LOGE("prompt decode failed: rc=%d, offset=%zu, count=%d",rc,off,count);llama_memory_clear(llama_get_memory(g_ctx),true);g_cache.clear();g_context_used=0;break;}
  n_cur+=(count);
 }
 if(status==0){
  g_cache=toks;g_context_used=(int)g_cache.size();
  auto t0=std::chrono::steady_clock::now();
  for(int gen=0;gen<max_tokens&&n_cur<g_n_ctx;gen++){
   id=llama_sampler_sample(smpl,g_ctx,-1);
   if(llama_vocab_is_eog(vocab,id))break;
   // Decode each generated token immediately so the KV cache and token counter
   // always describe the same state, including when generation is stopped.
   llama_batch gb=llama_batch_init(1,0,1);
   if(!gb.token||!gb.pos||!gb.n_seq_id||!gb.seq_id||!gb.logits){
    llama_batch_free(gb);status=-2;LOGE("generation batch allocation failed");break;
   }
   gb.token[0]=id;gb.pos[0]=(llama_pos)n_cur;gb.n_seq_id[0]=1;gb.seq_id[0][0]=0;gb.logits[0]=1;gb.n_tokens=1;
   const int rc=llama_decode(g_ctx,gb);llama_batch_free(gb);
   if(rc!=0){status=-2;LOGE("generated-token decode failed: rc=%d",rc);llama_memory_clear(llama_get_memory(g_ctx),true);g_cache.clear();g_context_used=0;break;}
   g_cache.push_back(id);n_cur++;g_context_used=(int)g_cache.size();n_gen++;
   char piece[256];int pl=llama_token_to_piece(vocab,id,piece,sizeof(piece),0,true);
   if(pl>0){pending.append(piece,(size_t)pl);if(!emit(false)){stopped=true;break;}}
  }
  if(!stopped)emit(true);
  double secs=std::chrono::duration<double>(std::chrono::steady_clock::now()-t0).count();
  if(n_gen>1&&secs>0)g_tps=(float)(n_gen/secs);
 }
 llama_sampler_free(smpl);return status;
}