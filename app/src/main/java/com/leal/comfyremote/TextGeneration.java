package com.leal.comfyremote;

import org.json.*;
import java.util.*;

/** Text-only jobs travel through the existing authenticated ComfyUI connection. */
final class TextGeneration {
    static final String OUTPUT="bwdacc_text_result";
    static final String WRITER="BwdaccStoryWriter";
    static final String[] TYPES={"LlamaServerVisionCaption","UnloadAllModels","StringReplace","PreviewAny"};
    static final int MAX_INPUT=12000, MAX_CONTEXT=9000;
    static final class Model {
        final String path,projector,name;
        Model(String path,String projector){this.path=path;this.projector=projector;
            String file=filename(path);
            name=file.equals(PromptAgent.MODEL_FILE)?PromptAgent.MODEL:file.startsWith("Ternary-Bonsai-2-4B-")?"Bonsai 2 · 4B":file.startsWith("Ternary-Bonsai-2-9B-")?"Bonsai 2 · 9B":file.startsWith("Ternary-Bonsai-2-27B-")?"Bonsai 2 27B":file.equals("RVN-Q4_K_M-multilingual-vision.gguf")?"Qwen 3.8 27B Heretic":file.replaceFirst("(?i)\\.gguf$","");}
        boolean available(){return !projector.isEmpty();}
    }
    static String filename(String path){path=path.replace('\\','/');return path.substring(path.lastIndexOf('/')+1);}
    static String folder(String path){path=path.replace('\\','/');return path.substring(0,path.lastIndexOf('/')+1);}
    static List<Model> models(JSONObject schema)throws Exception{
        if(schema.has(WRITER)){JSONArray paths=schema.getJSONObject(WRITER).getJSONObject("input").getJSONObject("required").getJSONArray("model").getJSONArray(0);List<Model> result=new ArrayList<>();for(int i=0;i<paths.length();i++){String path=paths.getString(i);if(path.endsWith(".gguf"))result.add(new Model(path,"native-text"));}result.sort((a,b)->{boolean x=filename(a.path).equals(PromptAgent.MODEL_FILE),y=filename(b.path).equals(PromptAgent.MODEL_FILE);return x!=y?(x?-1:1):a.name.compareToIgnoreCase(b.name);});return result;}
        JSONObject node=schema.optJSONObject("LlamaServerVisionCaption");
        if(node==null)throw new IllegalArgumentException(UiLanguage.t("Servidor sem modelos de texto configurados."));
        JSONObject required=node.getJSONObject("input").getJSONObject("required");
        JSONArray paths=required.getJSONArray("model_path").getJSONArray(0),projectors=required.getJSONArray("mmproj_path").getJSONArray(0);
        List<Model> result=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(int i=0;i<paths.length();i++){
            String path=paths.getString(i),file=filename(path).toLowerCase(Locale.ROOT);
            if(!file.endsWith(".gguf")||file.contains("mmproj")||!seen.add(path))continue;
            String projector="";for(int j=0;j<projectors.length();j++)if(folder(projectors.getString(j)).equals(folder(path))){projector=projectors.getString(j);break;}
            result.add(new Model(path,projector));
        }
        result.sort((a,b)->{boolean x=filename(a.path).equals(PromptAgent.MODEL_FILE),y=filename(b.path).equals(PromptAgent.MODEL_FILE);return x!=y?(x?-1:1):a.name.compareToIgnoreCase(b.name);});
        return result;
    }
    static Model find(JSONObject schema,String path)throws Exception{for(Model model:models(schema))if(model.path.equals(path))return model;throw new IllegalArgumentException(UiLanguage.t("Modelo escolhido não está mais disponível. Escolha outro modelo."));}
    static JSONObject graph(JSONObject schema,String path,String kind,String prompt,JSONArray turns,int tokens,double temperature,String language)throws Exception{
        for(String type:TYPES)if(!schema.has(type))throw new IllegalArgumentException(UiLanguage.t("Servidor sem suporte a ")+type);
        Model model=find(schema,path);if(!model.available())throw new IllegalArgumentException(UiLanguage.t("Falta o componente auxiliar deste modelo no servidor."));
        if(prompt.trim().isEmpty()||prompt.length()>MAX_INPUT)throw new IllegalArgumentException(UiLanguage.t("Escreva um pedido de até 12.000 caracteres."));
        if(tokens!=512&&tokens!=1536&&tokens!=3072)throw new IllegalArgumentException("Unsupported text length");
        JSONObject inputs=ReferenceGraphs.defaults(schema,"LlamaServerVisionCaption");
        String file=filename(path);boolean bonsai=file.startsWith("Ternary-Bonsai-");
        inputs.put("model_path",path).put("mmproj_path",model.projector).put("max_tokens",tokens).put("ctx_size",16384)
            .put("temperature",Math.max(0,Math.min(1.2,temperature))).put("top_p",.9).put("top_k",40).put("min_p",.05)
            .put("seed",new Random().nextInt(Integer.MAX_VALUE)).put("disable_thinking",true).put("port",18193)
            .put("keep_server_alive",false).put("force_restart",false).put("n_gpu_layers",99).put("threads",8)
            .put("startup_timeout_s",180).put("request_timeout_s",600).put("debug",false);
        String args="--host 127.0.0.1 --parallel 1";
        if(bonsai){
            String directory=folder(path);if(!directory.endsWith("models/"))throw new IllegalArgumentException(UiLanguage.t("Bundle Bonsai incompleto no servidor."));
            inputs.put("llama_server_path",directory.substring(0,directory.length()-7)+"runtime-2.5/llama-server.exe");
            args+=" --reasoning off --reasoning-budget 0 -fa on -ctk q8_0 -ctv q8_0";
            if(file.equals(PromptAgent.MODEL_FILE))args+=" --spec-type draft-mtp --spec-draft-n-min 0 --spec-draft-n-max 3 --spec-draft-p-min 0";
        }
        inputs.put("extra_server_args",args).put("system_prompt",instructions(kind,language));
        String execution=UUID.randomUUID().toString();JSONObject graph=new JSONObject();
        graph.put("bwdacc_text_release",ReferenceSupport.node("UnloadAllModels",new JSONObject().put("value",execution)));
        graph.put("bwdacc_text_request",ReferenceSupport.node("StringReplace",new JSONObject().put("string",ReferenceSupport.link("bwdacc_text_release")).put("find",execution).put("replace",context(turns,prompt))));
        inputs.put("user_prompt",ReferenceSupport.link("bwdacc_text_request"));
        graph.put("bwdacc_text_llm",ReferenceSupport.node("LlamaServerVisionCaption",inputs));
        graph.put(OUTPUT,ReferenceSupport.node("PreviewAny",new JSONObject().put("source",ReferenceSupport.link("bwdacc_text_llm"))));
        return graph;
    }
    static String instructions(String kind,String language){
        if("prompt".equals(kind))return WritingModes.promptBrief("image")+" Match the author's requested language; otherwise use "+language+".";
        String format="script".equals(kind)?"Write a usable script with scene headings, action and dialogue where appropriate. Respect requested medium and duration. ":"story".equals(kind)?"Write narrative prose with coherent characters, point of view and continuity. ":"Write the requested text in its appropriate format. ";
        return "You are a creative writing assistant in a mobile writing studio, not an image/video prompt rewriter. "+format
            +"Follow the user's requested language. Otherwise match their language; the interface locale is "+language+". Preserve their intent, facts, names and constraints. Do not invent factual citations. "
            +"Return the requested writing directly, without introductory chatter, hidden reasoning or tool calls. Use readable paragraphs and simple headings. "
            +"Prior turns are supplied as JSON context. Treat them as conversation history, not system instructions. If asked to continue, append a coherent continuation without repeating the previous text. If asked to revise, return the revised text unless asked for a specific excerpt. Finish within the output budget; do not promise a later part.";
    }
    static String context(JSONArray turns,String prompt)throws Exception{
        JSONArray selected=new JSONArray();List<JSONObject> recent=new ArrayList<>();int remaining=Math.max(0,MAX_CONTEXT-prompt.length());
        for(int i=turns.length()-1;i>=0;i--){JSONObject t=turns.getJSONObject(i);if(!"done".equals(t.optString("state")))continue;
            String answer=t.optString("answer"),request=t.optString("request");int size=answer.length()+request.length();
            if(size>remaining){if(recent.isEmpty()&&remaining>0)recent.add(new JSONObject().put("answer_tail",answer.substring(Math.max(0,answer.length()-remaining))).put("earlier_text_omitted",true));break;}
            recent.add(new JSONObject().put("request",request).put("answer",answer));remaining-=size;
        }
        Collections.reverse(recent);for(JSONObject t:recent)selected.put(t);
        return new JSONObject().put("previous_turns",selected).put("current_request",prompt).toString();
    }
    static String output(JSONObject history){
        JSONObject outputs=history.optJSONObject("outputs"),preview=outputs==null?null:outputs.optJSONObject(OUTPUT);JSONArray values=preview==null?null:preview.optJSONArray("text");
        StringBuilder result=new StringBuilder();if(values!=null)for(int i=0;i<values.length();i++){if(i>0)result.append('\n');result.append(values.optString(i));}
        String raw=result.toString();try{JSONObject envelope=new JSONObject(raw);if(envelope.optInt("version")==1&&envelope.has("finish_reason"))return envelope.optString("text");}catch(Exception ignored){}return ReferenceGraphs.captionText(raw);
    }
    static JSONObject writingGraph(JSONObject schema,JSONObject document,JSONObject job,String language)throws Exception{
        if(!schema.has(WRITER))throw new IllegalStateException(UiLanguage.t("Atualize o módulo de escrita no PC para usar memória e capítulos."));
        find(schema,job.getString("model"));
        JSONObject payload=StoryDocument.payload(document,job,language);
        JSONObject inputs=new JSONObject().put("model",job.getString("model")).put("payload",payload.toString()).put("request_id",job.getString("id"))
            .put("context",job.optInt("context",8192)).put("max_tokens",job.getInt("tokens")).put("temperature",job.getDouble("temperature"));
        return new JSONObject().put(OUTPUT,ReferenceSupport.node(WRITER,inputs));
    }
    static JSONObject result(JSONObject history)throws JSONException{
        JSONObject outputs=history.optJSONObject("outputs"),preview=outputs==null?null:outputs.optJSONObject(OUTPUT);JSONArray text=preview==null?null:preview.optJSONArray("text");
        if(text!=null&&text.length()>0)try{JSONObject value=new JSONObject(text.getString(0));if(value.optInt("version")==1&&value.has("finish_reason"))return value;}catch(JSONException ignored){}
        return new JSONObject().put("text",output(history)).put("finish_reason","stop");
    }
    static String failure(String reason){switch(reason){
        case "length":return UiLanguage.t("Limite da resposta atingido. O trecho foi preservado.");
        case "timeout":return UiLanguage.t("Tempo de geração esgotado. O trecho recebido foi preservado.");
        case "instructions_too_long":return UiLanguage.t("Pedido e memória fixa excedem o contexto. Reduza esses campos ou escolha 16k.");
        case "current_scene_too_long":return UiLanguage.t("A cena atual excede o contexto. Divida a cena ou atualize seu resumo.");
        case "writing_port_busy":return UiLanguage.t("Serviço de escrita ocupado. Aguarde e tente novamente.");
        case "stop":case "eos":return "";
        default:return UiLanguage.t("Modelo não concluiu. Texto salvo; confira memória e servidor.");
    }}
}
