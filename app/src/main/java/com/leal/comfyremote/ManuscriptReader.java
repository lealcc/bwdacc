package com.leal.comfyremote;

import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Read accepted prose and review suggestions in the same chapter. */
final class ManuscriptReader {
    static final int SUGGESTION = 0xFFCFB9FF;
    private final TextStudio ui;
    private final Bundle selected = new Bundle();
    private final Set<String> originals = new HashSet<>();

    ManuscriptReader(TextStudio ui){this.ui=ui;}
    void reset(){selected.clear();originals.clear();}
    void focus(String scene,String turn){
        if(scene.isEmpty())return;
        if(turn.isEmpty()) originals.add(scene);
        else {originals.remove(scene);selected.putString(scene,turn);}
    }
    void save(Bundle out){
        out.putBundle("writingEditChoices",new Bundle(selected));
        out.putStringArrayList("writingOriginals",new ArrayList<>(originals));
    }
    void restore(Bundle in){
        reset();
        Bundle choices=in.getBundle("writingEditChoices");
        if(choices!=null)selected.putAll(choices);
        List<String> ids=in.getStringArrayList("writingOriginals");
        if(ids!=null)originals.addAll(ids);
    }
    void draw(JSONObject doc) throws JSONException {
        String chapter=doc.getString("chapter");
        JSONArray scenes=doc.getJSONArray("scenes"),turns=doc.getJSONArray("turns");
        Map<String,List<JSONObject>> edits=new HashMap<>();
        List<JSONObject> tail=new ArrayList<>();
        for(int i=0;i<scenes.length();i++){
            JSONObject scene=scenes.getJSONObject(i);
            if(chapter.equals(scene.optString("chapter")))edits.put(scene.getString("id"),new ArrayList<>());
        }
        Map<String,JSONObject> draftPages=new HashMap<>();
        for(int i=0;i<turns.length();i++){
            JSONObject t=turns.getJSONObject(i);
            if(!chapter.equals(t.optString("chapter")))continue;
            JSONObject page=WritingPassage.draft(t);
            if(page!=null){draftPages.put(t.getString("id"),page);edits.put(page.getString("id"),new ArrayList<>());}
        }
        for(int i=0;i<turns.length();i++){
            JSONObject turn=turns.getJSONObject(i);
            if(!chapter.equals(turn.optString("chapter"))||turn.optBoolean("accepted")||
                    "memory".equals(turn.optString("task"))||"discarded".equals(turn.optString("decision")))continue;
            List<JSONObject> target=edits.get(turn.optString("target_scene"));
            if(target==null)tail.add(turn);else target.add(turn);
        }
        int count=0;
        for(int i=0;i<scenes.length();i++){
            JSONObject scene=scenes.getJSONObject(i);
            if(chapter.equals(scene.optString("chapter")))scene(scene,++count,edits.get(scene.getString("id")));
        }
        for(JSONObject turn:tail){
            LinearLayout block=section("turn/"+turn.optString("id"));
            boolean orphan=!turn.optString("target_scene").isEmpty();
            block.addView(caption(orphan?"Sugestão de edição":"Sugestão de cena"));
            JSONObject page=draftPages.get(turn.optString("id"));
            if(page!=null){
                List<JSONObject> revisions=edits.get(page.getString("id"));
                if(!revisions.isEmpty()){revisions(block,page,revisions);continue;}
                TextView passage=editableProse(page.getString("text"),page);
                passage.setTextColor(SUGGESTION);block.addView(passage);
            }
            proposal(block,turn,page!=null,!orphan);
        }
        if(count==0&&tail.isEmpty()){
            ui.body.addView(ui.label("Seu manuscrito começa aqui",25,true));
        }else if(count>0&&tail.isEmpty()){
            Button next=ui.button("Continuar",()->{ui.rewrite=null;ui.fill(ui.t("Continue de onde parou, sem repetir o texto anterior."));});
            FlowDesign.labelIcon(next,"arrow");
            ui.body.addView(next,new LinearLayout.LayoutParams(-1,ui.dp(48)));
        }
    }
    private LinearLayout section(String tag){
        LinearLayout block=ui.column();
        block.setPadding(ui.dp(8),ui.dp(2),ui.dp(8),ui.dp(16));
        block.setTag(tag);ui.body.addView(block);
        return block;
    }
    private TextView caption(String key){
        TextView view=ui.label(key,12,true);
        view.setTextColor(SUGGESTION);
        view.setPadding(0,ui.dp(4),0,ui.dp(6));
        return view;
    }
    private TextView prose(CharSequence value){
        TextView view=ui.label("",17,true);
        view.setTypeface(Branding.body(ui.activity,400));
        view.setLineSpacing(ui.dp(6),1);
        view.setTextIsSelectable(true);
        view.setText(value);
        return view;
    }
    private void scene(JSONObject scene,int number,List<JSONObject> versions) throws JSONException {
        String id=scene.getString("id"),original=scene.getString("text");
        LinearLayout block=section("scene/"+id);
        LinearLayout header=ui.row();
        header.addView(ui.label(ui.t("Cena")+" "+number,12,false),new LinearLayout.LayoutParams(0,-2,1));
        Button menu=ui.icon("more","Opções da cena",()->{});
        menu.setOnClickListener(v->ui.sceneMenu(scene,v));
        header.addView(menu,ui.size(44,44));block.addView(header);
        if(versions.isEmpty()){block.addView(editableProse(original,scene));return;}

        revisions(block,scene,versions);
    }
    private void revisions(LinearLayout block,JSONObject scene,List<JSONObject> versions)throws JSONException{
        String id=scene.getString("id"),original=scene.getString("text");
        int index=versions.size()-1;
        for(int i=0;i<versions.size();i++)if(versions.get(i).optString("id").equals(selected.getString(id)))index=i;
        JSONObject turn=versions.get(index);
        boolean ready="done".equals(turn.optString("state"))&&!turn.optString("answer").trim().isEmpty();
        boolean applicable=StoryDocument.matchesSelection(scene,turn);
        LinearLayout reviewHeader=ui.row();reviewHeader.setTag("turn/"+turn.optString("id"));block.addView(reviewHeader);
        reviewHeader.addView(caption("Sugestão de edição"),new LinearLayout.LayoutParams(0,-2,1));
        if(versions.size()>1){
            Button version=ui.button(ui.t("Versão")+" "+(index+1)+"/"+versions.size(),()->{});
            version.setOnClickListener(v->chooseVersion(v,id,versions));
            reviewHeader.addView(version,new LinearLayout.LayoutParams(-2,ui.dp(44)));
        }
        boolean compare=originals.contains(id);
        if(ready&&applicable){
            Button toggle=ui.button(compare?"Ver sugestão":"Ver original",()->{
                if(compare)originals.remove(id);else originals.add(id);
                ui.render();
            });
            reviewHeader.addView(toggle,new LinearLayout.LayoutParams(-2,ui.dp(44)));
        }
        if(ready&&applicable&&!compare){
            int start=turn.optInt("selection_start",0),end=turn.optInt("selection_end",original.length());
            String answer=turn.getString("answer");
            SpannableStringBuilder preview=new SpannableStringBuilder(original);
            preview.replace(start,end,answer);
            preview.setSpan(new ForegroundColorSpan(SUGGESTION),start,start+answer.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            block.addView(editableProse(preview,scene,start,end,start+answer.length()));
        }else block.addView(editableProse(original,scene));
        proposal(block,turn,ready&&applicable,applicable);
    }
    private TextView editableProse(String text,JSONObject scene){
        return editableProse(text,scene,-1,0,0);
    }
    private TextView editableProse(CharSequence text,JSONObject scene,int replacedStart,int originalEnd,int previewEnd){
        TextView view=prose(text);
        view.setCustomSelectionActionModeCallback(new ActionMode.Callback(){
            private boolean canRewrite(){
                int start=Math.min(view.getSelectionStart(),view.getSelectionEnd());
                int end=Math.max(view.getSelectionStart(),view.getSelectionEnd());
                return start>=0 && end>start && (replacedStart<0 || end<=replacedStart || start>=previewEnd);
            }
            public boolean onCreateActionMode(ActionMode mode,Menu menu){
                menu.add(0,7101,0,ui.t("Reescrever"));menu.add(0,7102,1,ui.t("Encurtar"));menu.add(0,7103,2,ui.t("Expandir"));onPrepareActionMode(mode,menu);return true;
            }
            public boolean onPrepareActionMode(ActionMode mode,Menu menu){
                boolean available=canRewrite();
                for(int id=7101;id<=7103;id++){MenuItem item=menu.findItem(id);if(item!=null)item.setVisible(available);}
                return false;
            }
            public void onDestroyActionMode(ActionMode mode){}
            public boolean onActionItemClicked(ActionMode mode,MenuItem item){
                int action=item.getItemId();
                if(action<7101||action>7103)return false;
                int start=Math.min(view.getSelectionStart(),view.getSelectionEnd()),end=Math.max(view.getSelectionStart(),view.getSelectionEnd());
                if(!canRewrite())return false;
                if(replacedStart>=0 && start>=previewEnd){
                    start+=originalEnd-previewEnd;end+=originalEnd-previewEnd;
                }
                ui.review(scene,start,end,ui.t(action==7102?"Encurte o trecho preservando os fatos.":action==7103?"Expanda o trecho com ações e detalhes concretos.":"Reescreva o trecho: "));
                mode.finish();return true;
            }
        });
        return view;
    }
    private void chooseVersion(View anchor,String scene,List<JSONObject> versions){
        String[] labels=new String[versions.size()];Runnable[] actions=new Runnable[versions.size()];
        for(int i=0;i<versions.size();i++){
            String id=versions.get(i).optString("id");
            labels[i]=ui.t("Versão")+" "+(i+1);
            actions[i]=()->{focus(scene,id);ui.render();};
        }
        ui.actionMenu(anchor,labels,actions);
    }
    private void proposal(LinearLayout block,JSONObject turn,boolean inline,boolean applicable){
        String state=turn.optString("state"),answer=turn.optString("answer");
        if(TextStore.pending(turn)){
            block.addView(ui.label("Na fila ou escrevendo no PC…",14,false));return;
        }
        boolean done="done".equals(state)&&!answer.trim().isEmpty();
        if(!applicable)block.addView(ui.label("A cena mudou. Gere uma revisão a partir da versão atual.",13,false));
        if(done&&!inline){
            TextView passage=prose(answer);passage.setTextColor(SUGGESTION);block.addView(passage);
        }
        if(!done)block.addView(ui.label(turn.optString("error",ui.t("Texto não concluído.")),14,false));
        JSONObject meta=turn.optJSONObject("result");
        if(meta!=null&&(meta.optBoolean("partial")||meta.optInt("omitted_scenes")>0)){
            block.addView(ui.label(meta.optBoolean("partial")?TextGeneration.failure(meta.optString("finish_reason")):"Contexto reduzido: parte das cenas antigas ficou de fora.",12,false));
        }
        LinearLayout actions=ui.row();actions.setPadding(0,ui.dp(10),0,0);block.addView(actions);
        if(applicable){
            Button primary=ui.button(done?"Aceitar":"Reutilizar pedido",()->{if(done)ui.accept(turn.optString("id"));else ui.retry(turn);});
            actions.addView(primary,new LinearLayout.LayoutParams(-2,ui.dp(44)));
        }
        Button discard=ui.button("Descartar",()->ui.discard(turn));
        discard.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        actions.addView(discard,new LinearLayout.LayoutParams(-2,ui.dp(44)));
        actions.addView(new View(ui.activity),new LinearLayout.LayoutParams(0,1,1));
        Button more=ui.icon("more","Opções do texto",()->{});
        more.setOnClickListener(v->{
            List<String> labels=new ArrayList<>();List<Runnable> commands=new ArrayList<>();
            labels.add("Ver pedido");commands.add(()->new WritingPanel.Builder(ui).setTitle(ui.t("Ver pedido"))
                .setMessage(turn.optString("request")).setPositiveButton(ui.t("Fechar"),null).show());
            if(done){
                labels.add("Copiar texto");commands.add(()->ui.copy(answer));
                labels.add("Editar rascunho");commands.add(()->ui.editDraft(turn));
                if(applicable){labels.add("Tentar outra versão");commands.add(()->ui.retry(turn));}
            }
            ui.actionMenu(v,labels.toArray(new String[0]),commands.toArray(new Runnable[0]));
        });
        actions.addView(more,ui.size(44,44));
    }
}
