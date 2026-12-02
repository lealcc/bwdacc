package com.leal.comfyremote;

import org.json.*;
import java.util.*;

/** Canon and version boundaries. Generated proposals never silently become manuscript. */
final class StoryDocument {
    static String id(){return UUID.randomUUID().toString();}
    static JSONObject prepare(JSONObject doc)throws JSONException{
        if(!doc.has("chapters")){String chapter=id();doc.put("chapters",new JSONArray().put(new JSONObject().put("id",chapter).put("title","Capítulo 1")));doc.put("chapter",chapter);}
        if(!doc.has("scenes"))doc.put("scenes",new JSONArray());
        if(!doc.has("bible"))doc.put("bible","");
        if(!doc.has("voice"))doc.put("voice","");
        JSONArray turns=doc.optJSONArray("turns");if(turns!=null)for(int i=0;i<turns.length();i++)if(!turns.getJSONObject(i).has("chapter"))turns.getJSONObject(i).put("chapter",doc.getString("chapter"));
        return doc;
    }
    static JSONObject scene(JSONObject doc,String id)throws JSONException{JSONArray list=doc.getJSONArray("scenes");for(int i=0;i<list.length();i++)if(id.equals(list.getJSONObject(i).optString("id")))return list.getJSONObject(i);return null;}
    static JSONObject turn(JSONObject doc,String id)throws JSONException{JSONArray list=doc.getJSONArray("turns");for(int i=0;i<list.length();i++)if(id.equals(list.getJSONObject(i).optString("id")))return list.getJSONObject(i);return null;}
    static void revise(JSONObject scene,String text)throws JSONException{
        if(text.trim().isEmpty())throw new IllegalArgumentException("Texto vazio.");
        JSONArray revisions=scene.optJSONArray("revisions");if(revisions==null)revisions=new JSONArray();
        revisions.put(new JSONObject().put("text",scene.getString("text")).put("revision",scene.getString("revision")));
        scene.put("revisions",revisions).put("text",text).put("revision",id()).remove("summary");scene.remove("summary_revision");scene.remove("summary_proposal");
    }
    static boolean matchesSelection(JSONObject scene,JSONObject change) {
        if (scene==null || !scene.optString("id").equals(change.optString("target_scene"))) return false;
        String revision=scene.optString("revision");
        if (revision.isEmpty() || !revision.equals(change.optString("base_revision"))) return false;
        String original=scene.optString("text");
        int start=change.optInt("selection_start",0),end=change.optInt("selection_end",original.length());
        return start>=0 && end<=original.length() && start<end && original.substring(start,end).equals(change.optString("selection"));
    }
    static JSONObject accept(JSONObject doc,String turnId)throws JSONException{
        prepare(doc);JSONObject proposal=turn(doc,turnId);if(proposal==null||!"done".equals(proposal.optString("state"))||"discarded".equals(proposal.optString("decision")))throw new IllegalStateException("Texto não concluído.");
        if(proposal.optBoolean("accepted"))return scene(doc,proposal.optString("scene"));
        if("memory".equals(proposal.optString("task")))throw new IllegalArgumentException("Invalid manuscript proposal");
        String text=proposal.getString("answer");if(text.trim().isEmpty())throw new IllegalArgumentException("Texto vazio.");
        JSONObject target;
        if(!proposal.optString("target_scene").isEmpty()){
            String sourceId=proposal.getString("target_scene");
            target=WritingPassage.source(doc,sourceId);
            if(!matchesSelection(target,proposal))throw new IllegalStateException("A cena mudou. Gere uma revisão a partir da versão atual.");
            String before=target.getString("text");int start=proposal.optInt("selection_start",0),end=proposal.optInt("selection_end",before.length());
            if (WritingPassage.isDraft(sourceId)) {
                JSONObject base=turn(doc,sourceId.substring("draft/".length()));
                target=accept(doc,base.getString("id"));
            }
            revise(target,before.substring(0,start)+text+before.substring(end));
        }else{
            target=new JSONObject().put("id",id()).put("chapter",proposal.getString("chapter")).put("revision",id()).put("text",text).put("revisions",new JSONArray());doc.getJSONArray("scenes").put(target);
        }
        proposal.put("accepted",true).put("scene",target.getString("id")).put("decision","accepted");return target;
    }
    static boolean remember(JSONObject doc,JSONObject job,String summary)throws JSONException{
        JSONObject target=scene(doc,job.optString("target_scene"));if(target==null||!target.optString("revision").equals(job.optString("base_revision")))return false;
        target.put("summary_proposal",summary);return true;
    }
    static JSONObject payload(JSONObject doc,JSONObject job,String language)throws JSONException{
        prepare(doc);String kind=WritingModes.valid(job.optString("kind",doc.optString("kind")));String target=WritingModes.target(job.optString("prompt_target",doc.optString("prompt_target")));
        JSONObject out=new JSONObject().put("task",job.optString("task","write")).put("request",WritingModes.request(job.optString("request"),kind,target)).put("kind",kind).put("language",language).put("bible",doc.optString("bible")).put("voice",doc.optString("voice")).put("selection",job.optString("selection"));
        if("memory".equals(job.optString("task"))){out.put("source",job.optString("source"));return out;}
        String sourceId=job.optString("target_scene");
        if(!sourceId.isEmpty()){
            JSONObject source=WritingPassage.source(doc,sourceId);
            if(!matchesSelection(source,job))throw new IllegalStateException("A cena mudou. Gere uma revisão a partir da versão atual.");
            String prose=source.getString("text");
            int start=job.optInt("selection_start",0),end=job.optInt("selection_end",prose.length());
            String previous=prose.substring(Math.max(0,start-320),start);
            String following=prose.substring(end,Math.min(prose.length(),end+320));
            String directions="IN-PLACE REVISION. Return only the replacement prose for the selection field, in the passage's language unless requested otherwise. "
                +"Apply the author's change inside that passage. Do not continue the story, add a new scene, repeat surrounding text, or explain the edit.";
            JSONObject context=new JSONObject().put("immediately_before",previous).put("immediately_after",following);
            out.put("task","rewrite").put("request",directions+"\nSurrounding text for context only: "+context+"\nAuthor's edit request: "+job.optString("request"));
        }
        out.put("bible",job.optString("writing_facts",doc.optString("bible")));
        WritingStyle persona = WritingStyle.from(job.optString("writing_style",doc.optString("writing_style")));
        if (!persona.instruction.isEmpty()) {
            String voice = doc.optString("voice").trim();
            out.put("voice",persona.instruction+(voice.isEmpty()?"":"\n"+voice));
        }
        if(!WritingModes.narrative(kind)){
            // Plain writing is a revision thread. It does not require accepting a scene.
            JSONArray turns=doc.getJSONArray("turns"),context=new JSONArray();java.util.List<JSONObject> recent=new java.util.ArrayList<>();
            int end=turns.length();for(int i=0;i<turns.length();i++)if(job.optString("id").equals(turns.getJSONObject(i).optString("id"))){end=i;break;}
            for(int i=end-1;i>=0&&recent.size()<8;i--){JSONObject turn=turns.getJSONObject(i);if(!"done".equals(turn.optString("state"))||"memory".equals(turn.optString("task"))||"discarded".equals(turn.optString("decision"))||!kind.equals(turn.optString("kind",kind)))continue;String text=turn.optString("answer");if(!text.trim().isEmpty())recent.add(new JSONObject().put("id",turn.optString("id")).put("text",text).put("chapter","Previous draft"));}
            java.util.Collections.reverse(recent);for(JSONObject turn:recent)context.put(turn);return out.put("scenes",context);
        }
        Set<String> earlier=new HashSet<>();JSONArray chapters=doc.getJSONArray("chapters");for(int i=0;i<chapters.length();i++){String id=chapters.getJSONObject(i).getString("id");earlier.add(id);if(id.equals(job.getString("chapter"))){out.put("scene_plan",chapters.getJSONObject(i).optString("scene_plan"));break;}}
        JSONArray accepted=new JSONArray(),scenes=doc.getJSONArray("scenes");
        for(int c=0;c<chapters.length();c++){String chapter=chapters.getJSONObject(c).getString("id");if(!earlier.contains(chapter))continue;
            for(int i=0;i<scenes.length();i++){JSONObject s=scenes.getJSONObject(i);if(!chapter.equals(s.optString("chapter")))continue;
                JSONObject entry=new JSONObject().put("id",s.getString("id")).put("chapter",chapters.getJSONObject(c).getString("title")).put("text",s.getString("text"));
                if(s.optString("revision").equals(s.optString("summary_revision"))&&!s.optString("summary").isEmpty())entry.put("summary",s.getString("summary"));accepted.put(entry);
                // Rewriting past scenes must not import later events, including later scenes in the chapter.
                if(s.optString("id").equals(job.optString("target_scene"))){out.put("scenes",accepted);return out;}
            }
        }
        return out.put("scenes",accepted);
    }
}
