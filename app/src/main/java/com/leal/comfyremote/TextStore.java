package com.leal.comfyremote;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Atomic, authenticated text history. Never writes prompt or prose to plaintext files. */
final class TextStore {
    private static TextStore shared;
    static synchronized TextStore open(File root)throws Exception{File file=new File(root,"text-studio.json").getCanonicalFile();if(shared==null||!shared.file.getCanonicalFile().equals(file))shared=new TextStore(root);return shared;}
    final File file;
    private JSONObject data;
    TextStore(File root)throws Exception{file=new File(root,"text-studio.json");data=file.exists()?new JSONObject(new String(VaultFiles.read(file,24_000_000),StandardCharsets.UTF_8)):new JSONObject().put("version",1).put("documents",new JSONArray());if(data.optInt("version")!=1||data.optJSONArray("documents")==null)throw new IllegalStateException("Invalid text library");}
    private void commit(JSONObject next)throws Exception{byte[] bytes=next.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>24_000_000)throw new IllegalStateException(UiLanguage.t("Histórico de textos cheio. Apague textos antigos para continuar."));VaultFiles.write(file,bytes);data=next;}
    static JSONObject copy(JSONObject value)throws JSONException{return new JSONObject(value.toString());}
    synchronized List<JSONObject> all()throws Exception{List<JSONObject> out=new ArrayList<>();JSONArray list=data.getJSONArray("documents");for(int i=0;i<list.length();i++)out.add(copy(list.getJSONObject(i)));out.sort((a,b)->Long.compare(b.optLong("updated"),a.optLong("updated")));return out;}
    synchronized List<VaultTextHistory.Entry> vaultHistory() throws JSONException {
        List<VaultTextHistory.Entry> entries = new ArrayList<>();
        JSONArray docs = data.getJSONArray("documents");
        for (int i = 0; i < docs.length(); i++) {
            VaultTextHistory.collect(docs.getJSONObject(i),entries);
        }
        entries.sort((a,b) -> Long.compare(b.time,a.time));
        return entries;
    }
    static final class HistoryItem {
        final String id, title, preview;
        final long updated;
        final boolean draftOnly;
        HistoryItem(JSONObject doc) throws JSONException {
            id = doc.optString("id");
            title = doc.optString("title");
            updated = doc.optLong("updated",doc.optLong("created"));
            String excerpt = doc.optString("draft").trim();
            JSONArray turns = doc.optJSONArray("turns");
            draftOnly = turns == null || turns.length() == 0;
            for (int i = turns == null ? -1 : turns.length()-1; excerpt.isEmpty() && i >= 0; i--) {
                JSONObject turn = turns.optJSONObject(i);
                if (turn == null || "memory".equals(turn.optString("task")) || "discarded".equals(turn.optString("decision"))) continue;
                if (turn.optBoolean("accepted") && WritingModes.narrative(doc.optString("kind"))) {
                    JSONObject scene = StoryDocument.scene(doc,turn.optString("scene"));
                    if (scene == null) continue;
                    excerpt = scene.optString("text").trim();
                } else excerpt = turn.optString("answer").trim();
                if (excerpt.isEmpty()) excerpt = turn.optString("request").trim();
            }
            preview = excerpt.substring(0,Math.min(220,excerpt.length())).replace('\n',' ').trim();
        }
    }
    synchronized List<HistoryItem> history(String kind) throws JSONException {
        List<HistoryItem> items = new ArrayList<>();
        JSONArray docs = data.getJSONArray("documents");
        for (int i = 0; i < docs.length(); i++) {
            JSONObject doc = docs.getJSONObject(i);
            if (kind.equals(WritingModes.valid(doc.optString("kind")))) items.add(new HistoryItem(doc));
        }
        items.sort((a,b) -> Long.compare(b.updated,a.updated));
        return items;
    }
    synchronized JSONObject get(String id)throws JSONException {
        if (id.isEmpty()) return null;
        JSONArray docs=data.getJSONArray("documents");
        for(int i=0;i<docs.length();i++){
            JSONObject doc=docs.getJSONObject(i);
            if(id.equals(doc.optString("id")))return copy(doc);
        }
        return null;
    }
    synchronized void put(JSONObject doc)throws Exception{JSONObject next=copy(data);JSONArray list=next.getJSONArray("documents");boolean found=false;for(int i=0;i<list.length();i++)if(doc.getString("id").equals(list.getJSONObject(i).getString("id"))){list.put(i,copy(doc));found=true;break;}if(!found)list.put(copy(doc));commit(next);}
    synchronized void delete(String id)throws Exception{JSONObject next=copy(data);JSONArray list=next.getJSONArray("documents");for(int i=list.length()-1;i>=0;i--)if(id.equals(list.getJSONObject(i).optString("id")))list.remove(i);commit(next);}
    synchronized void clear()throws Exception{commit(new JSONObject().put("version",1).put("documents",new JSONArray()));}
    synchronized boolean turn(String docId,String turnId,JSONObject patch)throws Exception{
        JSONObject doc=get(docId);if(doc==null)return false;JSONArray turns=doc.getJSONArray("turns");
        for(int i=0;i<turns.length();i++){JSONObject turn=turns.getJSONObject(i);if(turnId.equals(turn.optString("id"))){for(Iterator<String> keys=patch.keys();keys.hasNext();){String key=keys.next();turn.put(key,patch.get(key));}doc.put("updated",System.currentTimeMillis());put(doc);return true;}}return false;
    }
    static boolean pending(JSONObject turn){return Arrays.asList("preparing","submitting","queued").contains(turn.optString("state"));}
    static boolean pendingDocument(JSONObject doc){if(doc==null)return false;JSONArray turns=doc.optJSONArray("turns");if(turns!=null)for(int i=0;i<turns.length();i++)if(pending(turns.optJSONObject(i)))return true;return false;}
    synchronized JSONObject accept(String docId,String turnId)throws Exception{JSONObject doc=get(docId);if(doc==null)return null;JSONObject scene=StoryDocument.accept(doc,turnId);put(doc);return scene==null?null:copy(scene);}
    synchronized void editScene(String docId,String sceneId,String revision,String text)throws Exception{JSONObject doc=get(docId);if(doc==null)return;JSONObject scene=StoryDocument.scene(doc,sceneId);if(scene==null||!revision.equals(scene.optString("revision")))throw new IllegalStateException("A cena mudou. Gere uma revisão a partir da versão atual.");StoryDocument.revise(scene,text);put(doc);}
    synchronized void complete(String docId,String turnId,JSONObject result)throws Exception{
        JSONObject doc=get(docId);if(doc==null)return;JSONObject turn=StoryDocument.turn(doc,turnId);if(turn==null)return;
        String answer=result.optString("text"),reason=result.optString("finish_reason","stop");turn.put("result",result).put("answer",answer).put("state",answer.isEmpty()?"error":"done").put("error",TextGeneration.failure(answer.isEmpty()&&reason.equals("stop")?"empty":reason));
        turn.put("elapsed",System.currentTimeMillis()-turn.optLong("created"));
        if("memory".equals(turn.optString("task"))&&!answer.isEmpty()&&!result.optBoolean("partial"))StoryDocument.remember(doc,turn,answer);
        doc.put("updated",System.currentTimeMillis());put(doc);
    }
}
