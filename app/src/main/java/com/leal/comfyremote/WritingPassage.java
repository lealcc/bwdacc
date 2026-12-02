package com.leal.comfyremote;

import android.text.TextUtils;
import android.view.Gravity;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Resolve an author's request against the exact text on this chapter's page. */
final class WritingPassage {
    private static final String DRAFT = "draft/";
    private static final Pattern EDIT = Pattern.compile("\\b(reescrev\\w*|revis\\w*|edit\\w*|mud[ae]\\w*|alter\\w*|troqu\\w*|troc[ae]\\w*|substitu\\w*|corr[ij]\\w*|ajust\\w*|encurt\\w*|ampli\\w*|expand\\w*|rewrite|replace|change|revise|shorten|correct)\\b");
    private static final Pattern CONTINUE = Pattern.compile("^(?:por favor[, ]+|please[, ]+)?(?:(?:continue|continua|continuar)(?:[.!… ]*$| (?:a historia|o roteiro|a cena|de onde parou|the story|the script|the scene)\\b)|(?:escreva|gere|crie|write|generate) (?:a proxima cena|uma nova cena|the next scene|a new scene)\\b|(?:proxima cena|next scene)\\b)");
    private static final Pattern QUOTE = Pattern.compile("[“\"«‘]([^”\"»’\\n]+)[”\"»’]|'([^'\\n]+)'");
    private static final String ORDER="(primeir[oa]|segund[oa]|terceir[oa]|quart[oa]|ultim[oa]|first|second|third|fourth|last|[0-9]{1,6})(?:[ºª°]|st|nd|rd|th)?";
    private static final Pattern SCENE=location("cena|scene"), PARA=location("paragrafo|paragraph"), CHAPTER=location("capitulo|chapter");
    private static final Pattern PARAGRAPHS=Pattern.compile("[^\\r\\n]+");

    static boolean isDraft(String id){return id.startsWith(DRAFT);}
    static JSONObject draft(JSONObject turn) throws JSONException {
        if(turn==null || !"done".equals(turn.optString("state")) || turn.optBoolean("accepted") ||
                "discarded".equals(turn.optString("decision")) || "memory".equals(turn.optString("task")) ||
                !turn.optString("target_scene").isEmpty() || turn.optString("id").isEmpty())return null;
        String text=turn.optString("answer");
        if(text.trim().isEmpty())return null;
        return new JSONObject().put("id",DRAFT+turn.getString("id")).put("chapter",turn.optString("chapter"))
                .put("text",text).put("revision",UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8)).toString());
    }
    static JSONObject source(JSONObject doc,String id)throws JSONException{
        return isDraft(id)?draft(StoryDocument.turn(doc,id.substring(DRAFT.length()))):StoryDocument.scene(doc,id);
    }
    static List<JSONObject> sources(JSONObject doc)throws JSONException{
        return sources(doc,doc.getString("chapter"));
    }
    static List<JSONObject> sources(JSONObject doc,String chapter)throws JSONException{
        List<JSONObject> pages=new ArrayList<>();
        JSONArray scenes=doc.getJSONArray("scenes"),turns=doc.getJSONArray("turns");
        for(int i=0;i<scenes.length();i++){
            JSONObject s=scenes.getJSONObject(i);
            if(chapter.equals(s.optString("chapter"))&&!s.optString("text").trim().isEmpty())pages.add(s);
        }
        for(int i=0;i<turns.length();i++){
            JSONObject t=turns.getJSONObject(i);
            if(!chapter.equals(t.optString("chapter")))continue;
            JSONObject s=draft(t);if(s!=null)pages.add(s);
        }
        return pages;
    }
    static String requestedChapter(JSONObject doc,String request)throws JSONException{
        String text=fold(QUOTE.matcher(request).replaceAll(" "));
        if(!EDIT.matcher(text).find())return doc.getString("chapter");
        int number=ordinal(CHAPTER,text);
        JSONArray chapters=doc.getJSONArray("chapters");
        if(number==-1)number=chapters.length();
        if(number==0)return doc.getString("chapter");
        return number>0&&number<=chapters.length()?chapters.getJSONObject(number-1).getString("id"):"";
    }
    static boolean asksForEdit(String request){return EDIT.matcher(fold(QUOTE.matcher(request).replaceAll(" "))).find();}
    static JSONObject select(JSONObject source,int start,int end)throws JSONException{
        return new JSONObject().put("target_scene",source.getString("id")).put("base_revision",source.getString("revision"))
                .put("selection_start",start).put("selection_end",end).put("selection",source.getString("text").substring(start,end));
    }
    private static String fold(String text){
        return Normalizer.normalize(text.trim().toLowerCase(Locale.ROOT),Normalizer.Form.NFD).replaceAll("\\p{M}+","");
    }
    static boolean continuation(String request){
        String text=fold(request);
        return CONTINUE.matcher(text).find()&&!EDIT.matcher(text).find();
    }
    private static Pattern location(String noun){
        return Pattern.compile("\\b(?:"+ORDER+"\\s+(?:"+noun+")|(?:"+noun+")\\s+(?:n[º°.]?\\s*)?"+ORDER+")\\b");
    }
    // Zero means unspecified, -1 means last, -2 means invalid or ambiguous.
    private static int ordinal(Pattern pattern,String text){
        Matcher m=pattern.matcher(text);if(!m.find())return 0;
        String word=m.group(1)!=null?m.group(1):m.group(2);if(m.find())return -2;
        if(word.startsWith("primeir")||word.equals("first"))return 1;
        if(word.startsWith("segund")||word.equals("second"))return 2;
        if(word.startsWith("terceir")||word.equals("third"))return 3;
        if(word.startsWith("quart")||word.equals("fourth"))return 4;
        if(word.startsWith("ultim")||word.equals("last"))return -1;
        int n=Integer.parseInt(word);return n==0?-2:n;
    }
    private static List<int[]> paragraphs(String text){
        List<int[]> spans=new ArrayList<>();Matcher m=PARAGRAPHS.matcher(text);
        while(m.find())if(!m.group().trim().isEmpty())spans.add(new int[]{m.start(),m.end()});
        return spans;
    }
    static JSONObject resolve(List<JSONObject> pages,String request)throws JSONException{
        Matcher quote=QUOTE.matcher(request);
        String literal=quote.find()?(quote.group(1)!=null?quote.group(1):quote.group(2)):null;
        String text=fold(QUOTE.matcher(request).replaceAll(" "));
        if(!EDIT.matcher(text).find())return null;
        // Quoted replacement wording is not necessarily the passage to edit.
        if(literal!=null&&fold(request.substring(0,quote.start())).matches("(?s).*\\b(?:por|para|with|to|como|as)\\s*$"))literal=null;
        int scene=ordinal(SCENE,text),para=ordinal(PARA,text);
        if(scene==-1)scene=pages.size();
        if(scene<0||scene>pages.size()||para==-2)return null;
        if(scene==0 && para!=0 && literal==null){
            int index=para;
            if(para==-1){
                for(int i=pages.size()-1;i>=0;i--){
                    JSONObject page=pages.get(i);List<int[]> spans=paragraphs(page.getString("text"));
                    if(!spans.isEmpty()){int[] r=spans.get(spans.size()-1);return select(page,r[0],r[1]);}
                }
            }else for(JSONObject page:pages){
                List<int[]> spans=paragraphs(page.getString("text"));
                if(index<=spans.size()){int[] r=spans.get(index-1);return select(page,r[0],r[1]);}
                index-=spans.size();
            }
            return null;
        }
        JSONObject found=null;
        for(int i=0;i<pages.size();i++){
            if(scene>0&&scene!=i+1)continue;
            JSONObject page=pages.get(i);String prose=page.getString("text");
            int start=0,end=prose.length();
            if(para!=0){
                List<int[]> spans=paragraphs(prose);int index=para==-1?spans.size()-1:para-1;
                if(index<0||index>=spans.size())continue;
                start=spans.get(index)[0];end=spans.get(index)[1];
            }
            if(literal!=null){
                Matcher m=Pattern.compile(Pattern.quote(literal),Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE).matcher(prose).region(start,end);
                if(!m.find())continue;start=m.start();end=m.end();if(m.find())return null;
            }else if(para==0&&scene==0)return null;
            if(found!=null)return null;
            found=select(page,start,end);
        }
        return found;
    }

    /** Pick on ambiguity; choosing a destination never changes the typed request. */
    static void choose(TextStudio ui,List<JSONObject> pages,boolean send){
        choose(ui,pages,send,true);
    }
    static void choose(TextStudio ui,List<JSONObject> pages,boolean send,boolean allowNew){
        LinearLayout menu=ui.column();
        if(send&&allowNew)option(ui,menu,ui.t("Nova cena"),()->{ui.activePanel.dismiss();ui.submitWriting(true);});
        for(int i=0;i<pages.size();i++){
            JSONObject page=pages.get(i);String text=page.optString("text");
            String title=(isDraft(page.optString("id"))?ui.t("Rascunho"):ui.t("Cena"))+" "+(i+1);
            option(ui,menu,title+" · "+clip(text),()->chooseRange(ui,page,title,send));
        }
        new WritingPanel.Builder(ui).setTitle(ui.t(send?"Onde aplicar o pedido?":"Editar trecho")).setView(menu).show();
    }
    private static String clip(String text){return text.substring(0,Math.min(95,text.length())).replace('\n',' ').trim();}
    private static void option(TextStudio ui,LinearLayout menu,String title,Runnable action){
        Button b=ui.button("",action);b.setText(title);b.setMaxLines(2);b.setEllipsize(TextUtils.TruncateAt.END);
        b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=ui.dp(5);b.setMinHeight(ui.dp(48));menu.addView(b,lp);
    }
    private static void chooseRange(TextStudio ui,JSONObject page,String title,boolean send){
        LinearLayout menu=ui.column();String text=page.optString("text");
        option(ui,menu,ui.t("Cena inteira"),()->apply(ui,page,0,text.length(),send));
        List<int[]> ranges=paragraphs(text);
        if(ranges.size()>1)for(int[] r:ranges)option(ui,menu,clip(text.substring(r[0],r[1])),()->apply(ui,page,r[0],r[1],send));
        new WritingPanel.Builder(ui).setTitle(title).setView(menu).show();
    }
    private static void apply(TextStudio ui,JSONObject source,int start,int end,boolean send){
        try{
            JSONObject target=select(source,start,end);
            JSONObject doc=ui.current();
            if(doc==null||!StoryDocument.matchesSelection(source(doc,source.getString("id")),target)){
                ui.error(ui.t("A cena mudou. Gere uma revisão a partir da versão atual."));return;
            }
            if(!doc.getString("chapter").equals(source.getString("chapter"))){
                doc.put("chapter",source.getString("chapter"));ui.store.put(doc);
            }
            ui.activePanel.dismiss();ui.rewrite=target;
            ui.compact(false);ui.persistDraft();ui.render();
            if(send)ui.generate();else ui.input.requestFocus();
        }catch(Exception e){ui.error(TextStudio.shortError(e));}
    }
}
