package com.leal.comfyremote;

import android.os.Handler;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

/** Durable queued text requests; uncertain submissions are never automatically duplicated. */
final class TextJobs {
    interface Server{JSONObject json(String method,String url,JSONObject body)throws Exception;}
    final TextStore store;final Server server;final Handler handler=new Handler();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Set<String> launching=Collections.synchronizedSet(new HashSet<>());
    private final Map<String,Integer> missing=new HashMap<>();
    volatile boolean closed;boolean checking;
    Runnable changed=()->{};java.util.function.Consumer<String> failure=message->{};
    TextJobs(TextStore store,Server server){this.store=store;this.server=server;handler.post(this::tick);}
    static JSONObject schema(Server server,String base)throws Exception{JSONObject out=new JSONObject();JSONObject nativeNode=server.json("GET",base+"/object_info/"+TextGeneration.WRITER,null);if(nativeNode.has(TextGeneration.WRITER))return nativeNode;for(String type:TextGeneration.TYPES){JSONObject item=server.json("GET",base+"/object_info/"+type,null);if(item.has(type))out.put(type,item.get(type));}return out;}
    void notifyChanged(){handler.post(()->{if(!closed)changed.run();});}
    void update(String document,String turn,JSONObject patch)throws Exception{store.turn(document,turn,patch);notifyChanged();}
    void failed(String document,String turn,String message){try{update(document,turn,new JSONObject().put("state","error").put("error",message));}catch(Exception e){handler.post(()->{if(!closed)failure.accept(UiLanguage.t("Não foi possível salvar o texto. Arquivos preservados."));});}}
    void submit(JSONObject document,JSONObject turn,String language)throws Exception{
        final String docId=document.getString("id"),turnId=turn.getString("id"),base=turn.getString("server");
        JSONObject snapshot=TextStore.copy(document),job=TextStore.copy(turn);launching.add(turnId);
        worker.execute(()->{boolean posting=false;try{
            JSONObject schema=schema(server,base);
            JSONObject graph=job.optBoolean("story_v2")?TextGeneration.writingGraph(schema,snapshot,job,language):TextGeneration.graph(schema,job.getString("model"),snapshot.getString("kind"),job.getString("request"),snapshot.getJSONArray("turns"),job.getInt("tokens"),job.getDouble("temperature"),language);
            synchronized(store){if(store.get(docId)==null)return;update(docId,turnId,new JSONObject().put("state","submitting"));}
            posting=true;
            JSONObject response=server.json("POST",base+"/prompt",new JSONObject().put("prompt",graph).put("client_id",turnId).put("extra_data",new JSONObject().put("bwdacc_text",turnId)));
            String id=response.optString("prompt_id");if(id.isEmpty())throw new IllegalStateException(UiLanguage.t("Servidor não retornou ID."));
            update(docId,turnId,new JSONObject().put("state","queued").put("job",id));
        }catch(Exception e){failed(docId,turnId,posting?UiLanguage.t("Envio não confirmado. Confira a fila antes de tentar novamente."):shortError(e));}
        finally{launching.remove(turnId);notifyChanged();}});
    }
    static String shortError(Exception e){String message=e.getMessage();return message==null?e.getClass().getSimpleName():message.substring(0,Math.min(500,message.length()));}
    void tick(){if(closed)return;if(!checking){checking=true;worker.execute(()->{try{
        for(JSONObject doc:store.all())for(int i=0;i<doc.getJSONArray("turns").length();i++)check(doc,doc.getJSONArray("turns").getJSONObject(i));
    }catch(Exception e){handler.post(()->{if(!closed)failure.accept(UiLanguage.t("Não foi possível ler o histórico de textos."));});}
    finally{handler.post(()->{checking=false;if(!closed)handler.postDelayed(this::tick,3000);});}});}}
    void check(JSONObject doc,JSONObject turn){
        String state=turn.optString("state"),turnId=turn.optString("id"),docId=doc.optString("id");
        if((state.equals("preparing")||state.equals("submitting"))&&!launching.contains(turnId)&&System.currentTimeMillis()-turn.optLong("created")>120_000){failed(docId,turnId,UiLanguage.t("Operação interrompida. Confira a fila antes de tentar novamente."));return;}
        if(!state.equals("queued"))return;
        try{
            String base=turn.getString("server"),id=turn.getString("job");JSONObject history=server.json("GET",base+"/history/"+id,null).optJSONObject(id);
            if(history==null){
                if(System.currentTimeMillis()-turn.optLong("created")<30_000)return;
                JSONObject queue=server.json("GET",base+"/queue",null);boolean found=false;
                for(String key:new String[]{"queue_running","queue_pending"}){JSONArray jobs=queue.optJSONArray(key);if(jobs==null)return;for(int i=0;i<jobs.length();i++)if(id.equals(jobs.getJSONArray(i).optString(1)))found=true;}
                if(found){missing.remove(id);return;}
                int attempts=missing.containsKey(id)?missing.get(id)+1:1;missing.put(id,attempts);if(attempts>=3){failed(docId,turnId,UiLanguage.t("Trabalho não encontrado no servidor. Tente novamente."));missing.remove(id);}return;
            }
            missing.remove(id);JSONObject status=history.optJSONObject("status");if(status==null)return;
            if("error".equals(status.optString("status_str"))){failed(docId,turnId,UiLanguage.t("ComfyUI não concluiu. Verifique modelos e memória do servidor; tente novamente."));return;}
            if(!status.optBoolean("completed"))return;
            store.complete(docId,turnId,TextGeneration.result(history));notifyChanged();
        }catch(JSONException e){failed(docId,turnId,UiLanguage.t("Resposta de texto inválida recebida do servidor."));}
        catch(Exception e){/* Keep the persisted job and retry after the private connection returns. */}
    }
    void close(){closed=true;handler.removeCallbacksAndMessages(null);worker.shutdown();}
}
