package com.leal.comfyremote;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** A writing workspace with its own composer, model selection and encrypted documents. */
final class TextStudio {
    interface Host extends TextJobs.Server{String address()throws Exception;default List<ReferencePreset> fragments(){return Collections.emptyList();}}
    final Activity activity;final Host host;final SharedPreferences prefs;
    final LinearLayout view,body;final ScrollView scroll;final EditText input;final Button modelButton,send;
    final TextView title,status;final Handler handler=new Handler();
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    WritingPanel activePanel;
    final ManuscriptReader reader = new ManuscriptReader(this);
    final WritingOptions writingOptions = new WritingOptions(this);
    final FrameLayout workspace;final LinearLayout toolbar,navigation,optionsPanel;final ScrollView optionsScroll;
    android.window.OnBackInvokedCallback backCallback;boolean backRegistered;
    enum Page { FORMATS, LIBRARY, EDITOR }
    Page page = Page.FORMATS;
    final WritingLibrary library;
    final Button documentActions;
    Runnable returnToVault;
    Runnable historyChanged = () -> {};
    TextStore store;TextJobs jobs;JSONObject catalog;String catalogBase="",active="",model="",kind="free",promptTarget="image",catalogError="";
    int tokens=1536,contextLimit=8192;double temperature=.7;boolean closed,loading,visible,binding,loadFailed,compactMode;
    LinearLayout composer,controls;TextView compact,selectionLabel;Button chapterButton;JSONObject rewrite;
    private final Runnable saveDraft=()->persistDraft();
    TextStudio(Activity activity,Host host){
        this.activity=activity;this.host=host;prefs=VaultFiles.preferences();
        active=prefs.getString("text_active","");model=prefs.getString("text_model","");kind=WritingModes.valid(prefs.getString("text_kind","free"));promptTarget=WritingModes.target(prefs.getString("text_prompt_target","image"));
        tokens=prefs.getInt("text_tokens",1536);if(tokens!=512&&tokens!=1536&&tokens!=3072)tokens=1536;
        temperature=Math.max(0,Math.min(1.2,prefs.getFloat("text_temperature",.7f)));
        contextLimit=prefs.getInt("text_context",8192);if(contextLimit!=8192&&contextLimit!=16384)contextLimit=8192;
        view=column();view.setPadding(dp(12),0,dp(12),dp(8));
        toolbar=row();toolbar.setPadding(dp(4),dp(4),0,dp(4));toolbar.addView(icon("left","Voltar",this::back),size(48,48));
        title=label("Textos",20,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(dp(6),0,dp(6),0);toolbar.addView(title,new LinearLayout.LayoutParams(0,dp(48),1));
        documentActions=icon("more","Opções do texto",this::documentMenu);toolbar.addView(documentActions,size(48,48));view.addView(toolbar);
        navigation=row();
        chapterButton=button("Capítulos",this::chapters);
        chapterButton.setSingleLine(true);
        chapterButton.setEllipsize(TextUtils.TruncateAt.END);
        chapterButton.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        chapterButton.setPaddingRelative(dp(8),0,dp(9),0);
        chapterButton.setCompoundDrawablesRelative(FlowDesign.icon(activity,"book",18),null,
                FlowDesign.icon(activity,"down",16),null);
        chapterButton.setCompoundDrawablePadding(dp(8));
        navigation.addView(chapterButton,new LinearLayout.LayoutParams(0,dp(44),1));
        navigation.addView(icon("edit","Editar trecho",this::choosePassage),size(48,44));view.addView(navigation);
        scroll=new ScrollView(activity);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);body=column();body.setPadding(dp(4),dp(12),dp(4),dp(16));scroll.addView(body);workspace=new FrameLayout(activity);workspace.addView(scroll,new FrameLayout.LayoutParams(-1,-1));library=new WritingLibrary(this);workspace.addView(library.view,new FrameLayout.LayoutParams(-1,-1));view.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
        composer=column();FlowDesign.surface(composer);compact=label("Escrever…",14,false);compact.setCompoundDrawables(FlowDesign.icon(activity,"edit",18),null,FlowDesign.icon(activity,"up",16),null);compact.setCompoundDrawablePadding(dp(12));compact.setPadding(dp(8),0,dp(8),0);compact.setVisibility(View.GONE);compact.setOnClickListener(v->compact(false));composer.addView(compact,new LinearLayout.LayoutParams(-1,dp(40)));
        selectionLabel=label("",12,false);selectionLabel.setMaxLines(2);selectionLabel.setEllipsize(TextUtils.TruncateAt.END);selectionLabel.setPadding(dp(10),dp(4),dp(10),dp(8));selectionLabel.setVisibility(View.GONE);selectionLabel.setOnClickListener(v->{rewrite=null;persistDraft();render();});composer.addView(selectionLabel);
        input=new EditText(activity);FlowDesign.prompt(input);input.setHint(t("O que você quer escrever?"));input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(TextGeneration.MAX_INPUT)});composer.addView(input,new LinearLayout.LayoutParams(-1,-2));
        controls=row();controls.addView(icon("plus","Memória e fragmentos",this::resources),size(44,48));modelButton=button("Texto livre",this::options);modelButton.setTextSize(12);modelButton.setSingleLine(true);modelButton.setEllipsize(TextUtils.TruncateAt.MIDDLE);modelButton.setCompoundDrawables(FlowDesign.icon(activity,"text",17),null,FlowDesign.icon(activity,"down",14),null);modelButton.setCompoundDrawablePadding(dp(6));controls.addView(modelButton,new LinearLayout.LayoutParams(0,dp(48),1));
        send=icon("arrow","Gerar texto",this::generate);send.setBackground(FlowDesign.pill(activity,FlowDesign.CONTROL,20,true));controls.addView(send,size(48,48));composer.addView(controls);view.addView(composer);
        optionsPanel=column();optionsScroll=new ScrollView(activity){@Override protected void onMeasure(int width,int height){int limit=Math.min(dp(360),Math.max(dp(160),(int)(TextStudio.this.view.getHeight()*.56f)));if(MeasureSpec.getMode(height)==MeasureSpec.UNSPECIFIED||MeasureSpec.getSize(height)>limit)height=MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST);super.onMeasure(width,height);}};optionsScroll.setFillViewport(false);optionsScroll.setVerticalScrollBarEnabled(false);optionsScroll.addView(optionsPanel);optionsScroll.setVisibility(View.GONE);LinearLayout.LayoutParams optionsLayout=new LinearLayout.LayoutParams(-1,-2);optionsLayout.topMargin=dp(4);view.addView(optionsScroll,optionsLayout);
        status=label("",11,false);status.setGravity(Gravity.CENTER);status.setPadding(dp(6),dp(4),dp(6),0);view.addView(status,new LinearLayout.LayoutParams(-1,-2));
        input.setOnFocusChangeListener((v,focused)->{if(focused)setOptionsVisible(false);});
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{if(y-oldY>dp(10)&&!input.hasFocus())compact(true);});
        try{store=TextStore.open(activity.getFilesDir());migrateDraft();jobs=new TextJobs(store,host);jobs.changed=()->{render();historyChanged.run();};jobs.failure=this::error;if(!active.isEmpty()&&store.get(active)==null)active="";}
        catch(Exception e){loadFailed=true;error(t("Não foi possível ler o histórico de textos."));}
        bindDraft();input.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(!binding){handler.removeCallbacks(saveDraft);handler.postDelayed(saveDraft,350);updateSend();}}public void afterTextChanged(Editable value){}});
        render();
    }
    String t(String value){return UiLanguage.t(value);}int dp(int n){return FlowDesign.dp(activity,n);}
    LinearLayout column(){LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);return layout;}
    LinearLayout row(){LinearLayout layout=new LinearLayout(activity);layout.setGravity(Gravity.CENTER_VERTICAL);return layout;}
    LinearLayout.LayoutParams size(int w,int h){return new LinearLayout.LayoutParams(dp(w),dp(h));}
    TextView label(String value,int font,boolean strong){TextView label=new TextView(activity);label.setText(t(value));label.setTextColor(strong?FlowDesign.INK:FlowDesign.MUTED);label.setTextSize(font);label.setTypeface(strong?Branding.secondary(activity,600):Branding.body(activity,400));label.setGravity(Gravity.CENTER_VERTICAL);return label;}
    Button button(String value,Runnable action){Button button=new Button(activity);button.setAllCaps(false);button.setText(t(value));button.setTextColor(FlowDesign.INK);button.setTypeface(Branding.secondary(activity,500));button.setTextSize(13);button.setMinWidth(0);button.setMinimumWidth(0);button.setBackground(FlowDesign.pill(activity,FlowDesign.CONTROL,18,false));button.setPadding(dp(12),0,dp(12),0);button.setStateListAnimator(null);button.setOnClickListener(v->action.run());return button;}
    Button icon(String symbol,String description,Runnable action){Button button=new FlowDesign.IconButton(activity);button.setBackground(FlowDesign.pill(activity,Color.TRANSPARENT,18,false));FlowDesign.symbol(button,symbol,t(description));button.setOnClickListener(v->action.run());return button;}
    void error(String message){if(activePanel!=null)activePanel.keepOpen=true;if(!closed)Toast.makeText(activity,message,Toast.LENGTH_LONG).show();}
    JSONObject current()throws Exception{return store==null?null:store.get(active);}
    String kindName(String value){return t(WritingModes.title(value));}
    boolean narrative(){return WritingModes.narrative(kind);}
    void choosePromptTarget(String value){promptTarget=WritingModes.target(value);saveOptions();updateSend();try{JSONObject doc=current();if(doc!=null){doc.put("prompt_target",promptTarget);store.put(doc);}}catch(Exception e){error(shortError(e));}}
    void syncChrome(){
        if(activePanel!=null)return;
        boolean editor=page==Page.EDITOR;
        toolbar.setVisibility(page==Page.FORMATS?View.GONE:View.VISIBLE);
        documentActions.setVisibility(editor&&!active.isEmpty()?View.VISIBLE:View.GONE);
        scroll.setVisibility(page==Page.LIBRARY?View.GONE:View.VISIBLE);
        library.view.setVisibility(page==Page.LIBRARY?View.VISIBLE:View.GONE);
        composer.setVisibility(editor?View.VISIBLE:View.GONE);
        status.setVisibility(editor&&status.length()>0?View.VISIBLE:View.GONE);
        boolean chapters=false;
        if(editor&&narrative())try{JSONObject doc=current();chapters=doc!=null&&(doc.getJSONArray("turns").length()>0||doc.optJSONArray("scenes")!=null&&doc.optJSONArray("scenes").length()>0);}catch(Exception ignored){}
        navigation.setVisibility(chapters?View.VISIBLE:View.GONE);
        syncBack();
    }
    void openArea(String value){
        pause();
        hideKeyboard();
        setOptionsVisible(false);
        String next=WritingModes.valid(value);
        boolean switching=page!=Page.EDITOR||!kind.equals(next);
        page=Page.LIBRARY;kind=next;active="";rewrite=null;saveOptions();bindDraft();
        render();
        if(switching)library.list.setSelection(0);
        UiMotion.enter(library.view);
    }
    void showFormats(){
        pause();page=Page.FORMATS;active="";rewrite=null;saveOptions();bindDraft();render();
        scroll.scrollTo(0,0);UiMotion.enter(body);
    }
    void visible(boolean value){
        boolean leaving=visible&&!value;
        visible=value;
        if(value)render();
        else if(leaving){pause();if(activePanel!=null)activePanel.cancel();setOptionsVisible(false);page=Page.FORMATS;syncBack();}
    }
    void saveRoute(Bundle state){
        pause();state.putString("writingPage",page.name());state.putString("writingKind",kind);
        state.putString("writingDocument",active);reader.save(state);
    }
    void restoreRoute(Bundle state){
        String route=state.getString("writingPage","");
        if(route.isEmpty()||Page.FORMATS.name().equals(route))return;
        String mode=WritingModes.valid(state.getString("writingKind",kind));
        if(Page.LIBRARY.name().equals(route)){openArea(mode);return;}
        if(!Page.EDITOR.name().equals(route))return;
        String id=state.getString("writingDocument","");
        if(id.isEmpty()){kind=mode;newDocument();return;}
        open(id,false);
        if(page==Page.EDITOR){reader.restore(state);render();}
        else openArea(mode);
    }
    void pause(){handler.removeCallbacks(saveDraft);persistDraft();}
    private void migrateDraft() throws Exception {
        if(!prefs.contains("text_new_draft"))return;
        String draft=prefs.getString("text_new_draft","");
        if(!draft.trim().isEmpty() && store.get("legacy-writing-draft")==null){
            JSONObject doc=new JSONObject().put("id","legacy-writing-draft").put("kind",kind)
                .put("created",System.currentTimeMillis()).put("title",t(WritingModes.newTitle(kind)))
                .put("draft",draft).put("turns",new JSONArray()).put("prompt_target",promptTarget);
            StoryDocument.prepare(doc);store.put(doc);
        }
        prefs.edit().remove("text_new_draft").commit();
    }
    void persistDraft(){
        if(page!=Page.EDITOR||binding||loadFailed||closed)return;
        try{
            String draft=input.getText().toString();
            synchronized(store){
                JSONObject doc=current();
                if(doc==null){if(draft.trim().isEmpty())return;ensureDocument();documentActions.setVisibility(View.VISIBLE);return;}
                String selection=rewrite==null?"":rewrite.toString();
                if(draft.equals(doc.optString("draft"))&&selection.equals(doc.optString("rewrite")))return;
                doc.put("draft",draft).put("updated",System.currentTimeMillis());
                if(rewrite==null)doc.remove("rewrite");else doc.put("rewrite",rewrite);
                store.put(doc);
            }
        }catch(Exception e){error(t("Não foi possível salvar o texto. Arquivos preservados."));}
    }
    void bindDraft(){binding=true;try{JSONObject doc=current();input.setText(doc==null?"":doc.optString("draft"));rewrite=doc==null?null:doc.optJSONObject("rewrite");}catch(Exception e){error(t("Não foi possível ler o histórico de textos."));}finally{binding=false;}}
    void saveOptions(){prefs.edit().putString("text_model",model).putString("text_kind",kind).putString("text_prompt_target",promptTarget).putInt("text_tokens",tokens).putInt("text_context",contextLimit).putFloat("text_temperature",(float)temperature).putString("text_active",active).apply();}
    void compact(boolean value){compactMode=value;compact.setVisibility(value?View.VISIBLE:View.GONE);input.setVisibility(value?View.GONE:View.VISIBLE);controls.setVisibility(value?View.GONE:View.VISIBLE);selectionLabel.setVisibility(!value&&rewrite!=null?View.VISIBLE:View.GONE);if(!value)UiMotion.enter(composer);}
    void newDocument(){
        if(loadFailed)return;pause();page=Page.EDITOR;active="";reader.reset();
        saveOptions();bindDraft();compact(false);render();scroll.scrollTo(0,0);loadModels(false);UiMotion.enter(body);
    }
    void open(String id){open(id,true);}
    void open(String id,boolean scrollToEnd){
        if(loadFailed)return;pause();
        try{
            JSONObject doc=store.get(id);if(doc==null)return;
            page=Page.EDITOR;active=id;kind=WritingModes.valid(doc.optString("kind"));
            promptTarget=WritingModes.target(doc.optString("prompt_target",promptTarget));
            reader.reset();
            saveOptions();bindDraft();compact(false);render();loadModels(false);
            if(scrollToEnd)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
        }catch(Exception e){error(shortError(e));}
    }
    void openFromVault(VaultTextHistory.Entry entry) {
        open(entry.id,false);
        if (!entry.id.equals(active)) return;
        try {
            JSONObject doc = current();
            if (doc == null) return;
            String answer = entry.fullText(doc);
            if (answer.isEmpty()) return;
            boolean editingOtherChapter = doc.has("rewrite") && !entry.chapter.equals(doc.optString("chapter"));
            if (!editingOtherChapter && !entry.chapter.isEmpty() && !entry.chapter.equals(doc.optString("chapter"))) {
                doc.put("chapter",entry.chapter);
                store.put(doc);
            }
            if(entry.manuscript)reader.focus(entry.scene,"");
            else{
                JSONObject turn=StoryDocument.turn(doc,entry.turnId);
                if(turn!=null)reader.focus(turn.optString("target_scene"),entry.turnId);
            }
            compact(false);
            render();
            String anchor = entry.manuscript ? "scene/"+entry.scene : "turn/"+entry.turnId;
            View target = !editingOtherChapter && (!entry.manuscript || !entry.scene.isEmpty()) && !entry.turnId.isEmpty()
                    ? body.findViewWithTag(anchor) : null;
            if (target != null) {
                scrollToPassage(anchor);
            } else {
                // An older accepted rewrite has its own output even after the scene changes.
                TextView passage = label("",17,true);
                passage.setText(answer);
                passage.setTextIsSelectable(true);
                passage.setPadding(dp(12),dp(12),dp(12),dp(16));
                new WritingPanel.Builder(this).setTitle(entry.title).setView(passage)
                    .setNeutralButton(t("Copiar texto"),(dialog,which)->{copy(answer);((WritingPanel)dialog).keepOpen=true;})
                    .setPositiveButton(t("Continuar"),null)
                    .setNegativeButton(t("Voltar"),(dialog,which)->{dialog.dismiss();if(visible && returnToVault!=null)returnToVault.run();}).show();
            }
        } catch (Exception e) { error(shortError(e)); }
    }
    void scrollToPassage(String tag){
        String document=active;
        scroll.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener(){
            public void onGlobalLayout(){
                scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                if(!visible||page!=Page.EDITOR||!document.equals(active))return;
                View target=body.findViewWithTag(tag);
                if(target==null)return;
                android.graphics.Rect bounds=new android.graphics.Rect();
                target.getDrawingRect(bounds);body.offsetDescendantRectToMyCoords(target,bounds);
                scroll.scrollTo(0,Math.max(0,bounds.top-dp(6)));
            }
        });
        scroll.requestLayout();
    }
    static String shortError(Exception e){return TextJobs.shortError(e);}
    void loadModels(boolean force){
        if(closed||loading)return;final String base;try{base=host.address();}catch(Exception e){catalogError=t("Conecte ao PC para carregar os modelos de texto.");catalog=null;updateSend();writingOptions.refreshCatalog();return;}
        if(!force&&catalog!=null&&base.equals(catalogBase)){updateSend();return;}loading=true;catalogError="";updateSend();writingOptions.refreshCatalog();
        worker.execute(()->{try{JSONObject schema=TextJobs.schema(host,base);List<TextGeneration.Model> available=TextGeneration.models(schema);
            handler.post(()->{if(closed)return;catalog=schema;catalogBase=base;loading=false;
                if(model.isEmpty())for(TextGeneration.Model option:available)if(option.available()){model=option.path;saveOptions();break;}
                if(available.isEmpty())catalogError=t("Nenhum modelo de texto disponível no servidor.");updateSend();writingOptions.refreshCatalog();});
        }catch(Exception e){handler.post(()->{if(closed)return;loading=false;catalog=null;catalogError=t("Não foi possível carregar os modelos. Toque no seletor para tentar novamente.");updateSend();writingOptions.refreshCatalog();});}});
    }
    void updateSend(){
        boolean pending=false,memoryPending=false;JSONObject latest=null;try{JSONObject doc=current();pending=TextStore.pendingDocument(doc);if(doc!=null){JSONArray turns=doc.getJSONArray("turns");for(int i=turns.length()-1;i>=0;i--){JSONObject turn=turns.getJSONObject(i);String state=turn.optString("state");if("memory".equals(turn.optString("task"))){if(state.equals("queued")||state.equals("preparing")||state.equals("submitting"))memoryPending=true;}else if(latest==null)latest=turn.optJSONObject("result");}}}catch(Exception ignored){}
        String name=t("Escolher modelo");boolean available=false;if(catalog!=null)try{TextGeneration.Model option=TextGeneration.find(catalog,model);available=option.available();name=option.name;}catch(Exception ignored){}
        if(catalog==null&&!model.isEmpty())name=TextGeneration.filename(model).replaceFirst("(?i)\\.gguf$","");
        modelButton.setText("prompt".equals(kind)?kindName(kind)+" · "+t(WritingModes.targetName(promptTarget)):kindName(kind));modelButton.setCompoundDrawables(FlowDesign.icon(activity,WritingModes.icon(kind),17),null,FlowDesign.icon(activity,"down",14),null);modelButton.setContentDescription(t("Opções de escrita")+": "+name);
        FlowDesign.symbol((Button)controls.getChildAt(0),narrative()?"plus":"layers",t(narrative()?"Memória e fragmentos":"Referências para o texto"));
        send.setEnabled(!loadFailed&&!pending&&!loading&&available&&!input.getText().toString().trim().isEmpty());send.setAlpha(send.isEnabled()?1:.35f);
        String feedback = pending ? t(memoryPending ? "Atualizando resumo…" : "Na fila ou escrevendo no PC…")
                : loading ? t("Carregando modelos…") : !catalogError.isEmpty() ? catalogError
                : catalog != null && !available ? t("Escolha um modelo disponível.") : "";
        if (feedback.isEmpty() && latest != null && latest.optInt("input_tokens") > 0)
            feedback = t("Contexto")+" "+Math.round(100f*(latest.optInt("input_tokens")+latest.optInt("reserved_output"))/Math.max(1,latest.optInt("context_limit")))+"%";
        status.setText(feedback);
        status.setVisibility(page == Page.EDITOR && activePanel == null && !feedback.isEmpty() ? View.VISIBLE : View.GONE);
        final JSONObject result=latest;status.setOnClickListener(v->{if(result!=null&&result.optInt("context_limit")>0)new WritingPanel.Builder(this).setTitle(t("Contexto da última geração")).setMessage(t("Entrada")+": "+result.optInt("input_tokens")+" tokens\n"+t("Reserva para resposta")+": "+result.optInt("reserved_output")+" tokens\n"+t("Limite")+": "+result.optInt("context_limit")+" tokens\n"+t("Cenas fora do contexto")+": "+result.optInt("omitted_scenes")).setPositiveButton(t("Fechar"),null).show();});
    }
    void models() { writingOptions.show(WritingOptions.Page.MODELS); }

    void hideKeyboard(){View focus=activity.getCurrentFocus();if(focus!=null){((InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}}
    void setOptionsVisible(boolean open){
        if(open){hideKeyboard();compact(false);buildOptions();UiMotion.panel(optionsScroll,true);}
        else { writingOptions.page = WritingOptions.Page.MAIN; UiMotion.panel(optionsScroll,false); }
        syncBack();
    }
    void options(){setOptionsVisible(!UiMotion.showing(optionsScroll));}
    boolean back(){if(activePanel!=null){activePanel.cancel();return true;}if(UiMotion.showing(optionsScroll)){if(writingOptions.page!=WritingOptions.Page.MAIN)writingOptions.show(WritingOptions.Page.MAIN);else setOptionsVisible(false);return true;}if(returnToVault!=null){returnToVault.run();return true;}if(page==Page.EDITOR){openArea(kind);return true;}if(page==Page.LIBRARY){showFormats();return true;}return false;}
    void syncBack(){if(Build.VERSION.SDK_INT<33)return;if(backCallback==null)backCallback=()->back();boolean needed=visible&&(page!=Page.FORMATS||activePanel!=null||UiMotion.showing(optionsScroll)||returnToVault!=null);if(needed&&!backRegistered){activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,backCallback);backRegistered=true;}else if(!needed&&backRegistered){activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);backRegistered=false;}}
    void buildOptions() { writingOptions.draw(); }

    void advancedWritingSettings(LinearLayout panel) {
        optionLabel(panel,"Tamanho da resposta");choices(panel,new String[]{"512","1536","3072"},new String[]{t("Curto"),t("Médio"),t("Longo")},String.valueOf(tokens),value->{tokens=Integer.parseInt(value);saveOptions();updateSend();});
        optionLabel(panel,"Criatividade");choices(panel,new String[]{"0.3","0.7","1.0"},new String[]{t("Preciso"),t("Equilibrado"),t("Criativo")},String.format(Locale.ROOT,"%.1f",temperature),value->{temperature=Double.parseDouble(value);saveOptions();});
        optionLabel(panel,"Contexto");choices(panel,new String[]{"8192","16384"},new String[]{"8k","16k"},String.valueOf(contextLimit),value->{contextLimit=Integer.parseInt(value);saveOptions();});
    }
    void optionLabel(LinearLayout panel,String title){TextView label=label(title,11,false);label.setPadding(dp(8),dp(6),dp(8),0);panel.addView(label);}
    void choices(LinearLayout parent,String[] values,String[] labels,String selected,java.util.function.Consumer<String> action){
        LinearLayout line=row();line.setPadding(dp(2),dp(2),dp(2),dp(2));line.setBackground(FlowDesign.shape(activity,0xFF202123,12,false));List<Button> buttons=new ArrayList<>();for(int i=0;i<values.length;i++){final int index=i;Button choice=button(labels[i],()->{action.accept(values[index]);for(int j=0;j<buttons.size();j++){buttons.get(j).setBackground(FlowDesign.shape(activity,j==index?0xFF303134:Color.TRANSPARENT,10,false));buttons.get(j).setSelected(j==index);}});choice.setTextSize(12);choice.setSingleLine(true);choice.setEllipsize(TextUtils.TruncateAt.END);choice.setPadding(dp(4),0,dp(4),0);choice.setSelected(values[i].equals(selected));choice.setBackground(FlowDesign.shape(activity,values[i].equals(selected)?0xFF303134:Color.TRANSPARENT,10,false));buttons.add(choice);line.addView(choice,new LinearLayout.LayoutParams(0,dp(48),1));}parent.addView(line);
    }
    void render(){
        if(closed)return;body.removeAllViews();try{
            if(page!=Page.EDITOR){
                syncChrome();
                if(page==Page.FORMATS)WritingHome.populate(this);
                else{title.setText(kindName(kind));library.refresh();}
                return;
            }
            JSONObject doc=current();title.setText(doc==null?t(WritingModes.newTitle(kind)):doc.optString("title"));
            if(doc!=null){StoryDocument.prepare(doc);if(!current().has("chapters"))store.put(doc);String chapter=doc.optString("chapter");JSONArray chapters=doc.getJSONArray("chapters");for(int c=0;c<chapters.length();c++)if(chapter.equals(chapters.getJSONObject(c).optString("id")))chapterButton.setText(chapters.getJSONObject(c).optString("title"));}else chapterButton.setText(t("Capítulos"));
            selectionLabel.setText(rewrite==null?"":t("Revisando trecho")+" · "+rewrite.optString("selection"));selectionLabel.setVisibility(!compactMode&&rewrite!=null?View.VISIBLE:View.GONE);
            input.setHint(t(WritingModes.hint(kind,doc!=null&&doc.getJSONArray("turns").length()>0)));syncChrome();
            if(loadFailed){body.addView(label("Não foi possível ler o histórico de textos.",16,false));updateSend();return;}
            if(doc==null||(doc.getJSONArray("turns").length()==0&&doc.getJSONArray("scenes").length()==0)){
                TextView hint=label(WritingModes.description(kind),16,false);
                hint.setPadding(dp(10),dp(12),dp(10),0);body.addView(hint);
            }else if(narrative()){reader.draw(doc);
            }else{
                JSONArray turns=doc.getJSONArray("turns");
                for(int i=0;i<turns.length();i++){
                    JSONObject turn=turns.getJSONObject(i);
                    if(!"memory".equals(turn.optString("task"))&&!"discarded".equals(turn.optString("decision")))renderTurn(turn);
                }
                if(body.getChildCount()==0)body.addView(label("Escreva um pedido para começar.",16,false));
            }
        }catch(Exception e){error(t("Não foi possível ler o histórico de textos."));}updateSend();
    }
    void renderTurn(JSONObject turn){
        TextView request=label(turn.optString("request"),13,false);request.setText(turn.optString("request"));request.setPadding(dp(8),dp(12),dp(8),dp(12));request.setTextIsSelectable(true);request.setTag("turn/"+turn.optString("id"));body.addView(request);
        LinearLayout card=column();card.setPadding(dp(16),dp(12),dp(16),dp(16));card.setBackground(FlowDesign.shape(activity,FlowDesign.SURFACE,22,false));
        LinearLayout top=row();TextView modelName=label(turn.optString("model_name"),11,false);modelName.setSingleLine(true);modelName.setEllipsize(TextUtils.TruncateAt.END);top.addView(modelName,new LinearLayout.LayoutParams(0,dp(40),1));
        if("done".equals(turn.optString("state"))){String answer=turn.optString("answer");if(turn.has("selection"))top.addView(icon("layers","Trecho original",()->new WritingPanel.Builder(this).setTitle(t("Trecho original")).setMessage(turn.optString("selection")).setPositiveButton(t("Fechar"),null).show()),size(40,40));card.addView(top);
            JSONObject metadata=turn.optJSONObject("result");if(metadata!=null&&(metadata.optBoolean("partial")||metadata.optInt("omitted_scenes")>0)){TextView note=label(metadata.optBoolean("partial")?TextGeneration.failure(metadata.optString("finish_reason")):t("Contexto reduzido: parte das cenas antigas ficou de fora."),12,false);note.setPadding(0,0,0,dp(12));card.addView(note);}
            TextView result=label(answer,16,true);result.setText(answer);result.setTypeface(Branding.body(activity,400));result.setLineSpacing(dp(5),1);result.setTextIsSelectable(true);card.addView(result);
            LinearLayout actions=row();actions.setPadding(0,dp(14),0,0);Button accept=button("Copiar texto",()->copy(answer));FlowDesign.labelIcon(accept,"copy");LinearLayout.LayoutParams next=new LinearLayout.LayoutParams(0,dp(48),1);next.setMarginEnd(dp(8));actions.addView(accept,next);actions.addView(icon("edit","Editar rascunho",()->editDraft(turn)),size(44,48));actions.addView(icon("refresh","Tentar outra versão",()->retry(turn)),size(44,48));actions.addView(icon("close","Descartar rascunho",()->discard(turn)),size(44,48));card.addView(actions);
        }else if(TextStore.pending(turn)){card.addView(top);LinearLayout progress=row();ProgressBar spinner=new ProgressBar(activity);progress.addView(spinner,size(26,26));TextView text=label("Na fila ou escrevendo no PC…",14,false);text.setPadding(dp(12),dp(12),0,dp(12));progress.addView(text,new LinearLayout.LayoutParams(0,-2,1));card.addView(progress);
        }else{card.addView(top);TextView problem=label(turn.optString("error",t("Texto não concluído.")),14,false);card.addView(problem);Button retry=button("Reutilizar pedido",()->fill(turn.optString("request")));card.addView(retry);}
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(18);body.addView(card,lp);
    }
    void fill(String text){compact(false);input.setText(text);input.setSelection(input.length());input.requestFocus();((InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);}
    void copy(String text){ClipData clip=ClipData.newPlainText(t("Texto"),text);if(Build.VERSION.SDK_INT>=33){PersistableBundle extras=new PersistableBundle();extras.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(extras);}((android.content.ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(clip);Toast.makeText(activity,t("Texto copiado"),Toast.LENGTH_SHORT).show();}
    JSONObject ensureDocument()throws Exception{
        JSONObject doc=current();
        if(doc!=null){StoryDocument.prepare(doc);return doc;}
        doc=new JSONObject().put("id",StoryDocument.id()).put("title",t(WritingModes.newTitle(kind)))
            .put("kind",kind).put("created",System.currentTimeMillis()).put("turns",new JSONArray())
            .put("draft",input.getText().toString()).put("prompt_target",promptTarget);
        StoryDocument.prepare(doc);store.put(doc);active=doc.getString("id");saveOptions();return doc;
    }
    EditText field(String hint,String value,int lines){EditText edit=new EditText(activity);FlowDesign.prompt(edit);edit.setHint(t(hint));edit.setText(value);edit.setMinLines(lines);edit.setMaxLines(Math.max(lines,8));edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);edit.setBackground(FlowDesign.shape(activity,FlowDesign.CONTROL,18,false));edit.setPadding(dp(14),dp(12),dp(14),dp(12));return edit;}
    void resources(){if(!narrative()){references();return;}hideKeyboard();setOptionsVisible(false);PopupMenu menu=new OrganicPopupMenu(activity,controls.getChildAt(0));String[] labels={"Memória da história","Usar fragmentos","Capítulos","Direção da cena"};Runnable[] actions={this::memory,this::fragments,this::chapters,this::scenePlan};for(int i=0;i<labels.length;i++){final int index=i;menu.getMenu().add(t(labels[i])).setIcon(FlowDesign.icon(activity,WritingPanel.actionIcon(t(labels[i])),20)).setOnMenuItemClickListener(item->{actions[index].run();return true;});}MenuIcons.show(activity,menu);}
    void references(){try{JSONObject doc=ensureDocument();String id=doc.getString("id");EditText context=field("Contexto de apoio",doc.optString("bible"),6);context.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12000)});new WritingPanel.Builder(this).setTitle(t("Referências para o texto")).setView(context).setNegativeButton(t("Cancelar"),null).setNeutralButton(t("Usar fragmentos"),(d,w)->{try{JSONObject latest=store.get(id);if(latest!=null){latest.put("bible",context.getText().toString());store.put(latest);fragments();}}catch(Exception e){error(shortError(e));}}).setPositiveButton(t("Salvar"),(d,w)->{try{JSONObject latest=store.get(id);if(latest!=null){latest.put("bible",context.getText().toString());store.put(latest);}}catch(Exception e){error(shortError(e));}}).show();}catch(Exception e){error(shortError(e));}}
    void scenePlan(){try{JSONObject doc=ensureDocument();String id=doc.getString("id"),chapter=doc.getString("chapter");JSONArray chapters=doc.getJSONArray("chapters");String previous="";for(int i=0;i<chapters.length();i++)if(chapter.equals(chapters.getJSONObject(i).getString("id")))previous=chapters.getJSONObject(i).optString("scene_plan");EditText text=field("Objetivo, obstáculo e mudança esperada",previous,5);new WritingPanel.Builder(this).setTitle(t("Direção da cena")).setView(text).setNegativeButton(t("Cancelar"),null).setPositiveButton(t("Salvar"),(d,w)->{try{JSONObject latest=store.get(id);if(latest==null)return;JSONArray list=latest.getJSONArray("chapters");for(int i=0;i<list.length();i++)if(chapter.equals(list.getJSONObject(i).getString("id")))list.getJSONObject(i).put("scene_plan",text.getText().toString());store.put(latest);}catch(Exception e){error(shortError(e));}}).show();}catch(Exception e){error(shortError(e));}}
    void chapters(){try{
        JSONObject doc=ensureDocument();final String docId=doc.getString("id");LinearLayout panel=column();JSONArray list=doc.getJSONArray("chapters");WritingPanel dialog=new WritingPanel.Builder(this).setTitle(t("Capítulos")).setNegativeButton(t("Fechar"),null).setPositiveButton(t("Novo capítulo"),(d,w)->chapterName(docId,null)).create();
        for(int i=0;i<list.length();i++){JSONObject chapter=list.getJSONObject(i);LinearLayout item=row();Button select=button(chapter.getString("title"),()->{try{pause();JSONObject latest=store.get(docId);if(latest==null)return;latest.put("chapter",chapter.getString("id")).remove("rewrite");store.put(latest);rewrite=null;render();dialog.dismiss();}catch(Exception e){error(shortError(e));}});select.setText(chapter.getString("title"));select.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);item.addView(select,new LinearLayout.LayoutParams(0,dp(48),1));item.addView(icon("edit","Renomear",()->{dialog.dismiss();chapterName(docId,chapter);}),size(44,48));panel.addView(item);}
        ScrollView wrapper=new ScrollView(activity);wrapper.addView(panel);dialog.setView(wrapper);dialog.show();
    }catch(Exception e){error(shortError(e));}}
    void chapterName(String docId,JSONObject existing){EditText name=field("Nome do capítulo",existing==null?"":existing.optString("title"),1);name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});new WritingPanel.Builder(this).setTitle(t(existing==null?"Novo capítulo":"Renomear")).setView(name).setNegativeButton(t("Cancelar"),null).setPositiveButton(t("Salvar"),(d,w)->{try{JSONObject doc=store.get(docId);String value=name.getText().toString().trim();if(doc==null||value.isEmpty())return;JSONArray list=doc.getJSONArray("chapters");if(existing==null){String id=StoryDocument.id();list.put(new JSONObject().put("id",id).put("title",value));doc.put("chapter",id);}else for(int i=0;i<list.length();i++)if(existing.getString("id").equals(list.getJSONObject(i).getString("id")))list.getJSONObject(i).put("title",value);store.put(doc);render();}catch(Exception e){error(shortError(e));}}).show();}
    void memory(){try{
        JSONObject doc=ensureDocument();String id=doc.getString("id");LinearLayout panel=column();TextView intro=label("Fatos fixos, relações e regras do universo. Resumos ficam ligados às cenas de origem.",13,false);intro.setPadding(0,0,0,dp(12));panel.addView(intro);
        EditText bible=field("Fatos confirmados",doc.optString("bible"),4),voice=field("Voz, ponto de vista e tempo verbal",doc.optString("voice"),2);bible.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12000)});voice.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});panel.addView(bible);TextView gap=label("Voz narrativa",13,false);gap.setPadding(0,dp(14),0,dp(8));panel.addView(gap);panel.addView(voice);ScrollView scroll=new ScrollView(activity);scroll.addView(panel);
        new WritingPanel.Builder(this).setTitle(t("Memória da história")).setView(scroll).setNegativeButton(t("Cancelar"),null).setPositiveButton(t("Salvar"),(d,w)->{try{JSONObject latest=store.get(id);if(latest!=null){latest.put("bible",bible.getText().toString()).put("voice",voice.getText().toString());store.put(latest);}}catch(Exception e){error(shortError(e));}}).show();
    }catch(Exception e){error(shortError(e));}}
    void fragments() {
        if (activePanel != null) activePanel.dismiss();
        writingOptions.show(WritingOptions.Page.FRAGMENTS);
    }
    void choosePassage(){
        try{
            JSONObject doc=current();if(doc==null)return;
            List<JSONObject> sources=WritingPassage.sources(doc);
            if(!sources.isEmpty())WritingPassage.choose(this,sources,false);
            else error(t("Nenhum trecho disponível para editar."));
        }catch(Exception e){error(shortError(e));}
    }
    void review(JSONObject scene,int start,int end,String instruction){
        try{
            rewrite=WritingPassage.select(scene,start,end);
            if(input.getText().toString().trim().isEmpty())fill(instruction);
            else{compact(false);input.requestFocus();}
            persistDraft();render();
        }catch(Exception e){error(shortError(e));}
    }
    void actionMenu(View anchor,String[] labels,Runnable[] actions){hideKeyboard();PopupMenu menu=new OrganicPopupMenu(activity,anchor);for(int i=0;i<labels.length;i++){final int index=i;menu.getMenu().add(t(labels[i])).setIcon(FlowDesign.icon(activity,WritingPanel.actionIcon(t(labels[i])),20)).setOnMenuItemClickListener(item->{actions[index].run();return true;});}MenuIcons.show(activity,menu);}
    void sceneMenu(JSONObject scene,View anchor){actionMenu(anchor,new String[]{"Revisar","Editar texto","Resumo e memória","Versões","Copiar texto","Apagar cena"},new Runnable[]{()->review(scene,0,scene.optString("text").length(),t("Revise a cena: ")),()->editScene(scene),()->summary(scene),()->versions(scene),()->copy(scene.optString("text")),()->removeScene(scene)});}
    void editScene(JSONObject scene){final String docId=active;EditText edit=field("Cena",scene.optString("text"),8);new WritingPanel.Builder(this).setTitle(t("Editar texto")).setView(edit).setNegativeButton(t("Cancelar"),null).setPositiveButton(t("Salvar"),(d,w)->{try{store.editScene(docId,scene.getString("id"),scene.getString("revision"),edit.getText().toString());render();}catch(Exception e){error(shortError(e));}}).show();}
    void versions(JSONObject scene){JSONArray versions=scene.optJSONArray("revisions");if(versions==null||versions.length()==0){error(t("Nenhuma versão anterior."));return;}String[] names=new String[versions.length()];for(int i=0;i<names.length;i++)names[i]=t("Versão")+" "+(i+1);final String docId=active;new WritingPanel.Builder(this).setTitle(t("Versões")).setItems(names,(d,w)->{try{String previous=versions.getJSONObject(w).getString("text");TextView preview=label(previous,16,true);preview.setText(previous);preview.setTextIsSelectable(true);ScrollView scroll=new ScrollView(activity);scroll.addView(preview);new WritingPanel.Builder(this).setTitle(names[w]).setView(scroll).setNegativeButton(t("Fechar"),null).setPositiveButton(t("Restaurar"),(dialog,which)->{try{store.editScene(docId,scene.getString("id"),scene.getString("revision"),previous);render();}catch(Exception e){error(shortError(e));}}).show();}catch(Exception e){error(shortError(e));}}).show();}
    void removeScene(JSONObject scene){final String docId=active;new WritingPanel.Builder(this).setTitle(t("Apagar cena?")).setMessage(t("A cena e seus resumos deixam de participar da história." )).setNegativeButton(t("Cancelar"),null).setPositiveButton(t("Apagar"),(d,w)->{try{JSONObject doc=store.get(docId);if(doc==null)return;JSONArray list=doc.getJSONArray("scenes");for(int i=list.length()-1;i>=0;i--)if(scene.getString("id").equals(list.getJSONObject(i).optString("id")))list.remove(i);store.put(doc);render();}catch(Exception e){error(shortError(e));}}).show();}
    void accept(String turnId){try{JSONObject scene=store.accept(active,turnId);render();historyChanged.run();if(scene!=null)summarize(scene);}catch(Exception e){error(t(shortError(e)));}}
    void discard(JSONObject turn){try{store.turn(active,turn.getString("id"),new JSONObject().put("decision","discarded"));render();historyChanged.run();}catch(Exception e){error(shortError(e));}}
    void retry(JSONObject turn){try{if("prompt".equals(kind)){promptTarget=WritingModes.target(turn.optString("prompt_target",promptTarget));saveOptions();}rewrite=turn.has("target_scene")?new JSONObject().put("target_scene",turn.getString("target_scene")).put("base_revision",turn.getString("base_revision")).put("selection_start",turn.getInt("selection_start")).put("selection_end",turn.getInt("selection_end")).put("selection",turn.getString("selection")):null;fill(turn.optString("request"));render();}catch(Exception e){error(shortError(e));}}
    void editDraft(JSONObject turn){final String docId=active;EditText text=field("Rascunho",turn.optString("answer"),8);new WritingPanel.Builder(this).setTitle(t("Editar rascunho")).setView(text).setNegativeButton(t("Cancelar"),null).setPositiveButton(t("Salvar"),(d,w)->{try{if(!text.getText().toString().trim().isEmpty())store.turn(docId,turn.getString("id"),new JSONObject().put("answer",text.getText().toString()));render();historyChanged.run();}catch(Exception e){error(shortError(e));}}).show();}
    void summarize(JSONObject scene){try{
        JSONObject doc=current();if(!narrative()||doc==null||catalog==null||!catalog.has(TextGeneration.WRITER)||TextStore.pendingDocument(doc))return;
        JSONObject job=new JSONObject().put("id",StoryDocument.id()).put("task","memory").put("story_v2",true).put("request",t("Atualizar resumo")).put("source",scene.getString("text")).put("target_scene",scene.getString("id")).put("base_revision",scene.getString("revision")).put("chapter",scene.getString("chapter")).put("model",model).put("server",host.address()).put("tokens",512).put("context",contextLimit).put("temperature",.2).put("created",System.currentTimeMillis()).put("state","preparing");doc.getJSONArray("turns").put(job);store.put(doc);jobs.submit(doc,job,UiLanguage.tag(activity));updateSend();
    }catch(Exception e){error(shortError(e));}}
    void summary(JSONObject scene){final String docId=active;EditText text=field("Resumo da cena",scene.optString("summary_proposal",scene.optString("summary")),5);LinearLayout panel=column();TextView info=label("Revise nomes, acontecimentos e quem sabe o quê antes de salvar. Editar a cena invalida este resumo.",13,false);info.setPadding(0,0,0,dp(12));panel.addView(info);panel.addView(text);new WritingPanel.Builder(this).setTitle(t("Resumo e memória")).setView(panel).setNegativeButton(t("Fechar"),null).setNeutralButton(t("Gerar resumo"),(d,w)->summarize(scene)).setPositiveButton(t("Salvar"),(d,w)->{try{JSONObject doc=store.get(docId);if(doc==null)return;JSONObject current=StoryDocument.scene(doc,scene.getString("id"));if(current==null||!current.getString("revision").equals(scene.getString("revision"))){error(t("A cena mudou. Gere uma revisão a partir da versão atual."));return;}current.put("summary",text.getText().toString()).put("summary_revision",current.getString("revision")).remove("summary_proposal");store.put(doc);render();}catch(Exception e){error(shortError(e));}}).show();}
    void generate(){submitWriting(false);}
    void submitWriting(boolean append){
        if(loadFailed||catalog==null)return;String request=input.getText().toString().trim();if(request.isEmpty())return;
        try{
            String base=host.address();if(!base.equals(catalogBase)){catalog=null;loadModels(true);return;}
            TextGeneration.Model selected=TextGeneration.find(catalog,model);if(!selected.available())return;
            JSONObject doc=current();if(TextStore.pendingDocument(doc))return;
            if(doc==null)doc=new JSONObject().put("id",UUID.randomUUID().toString()).put("title",request.substring(0,Math.min(request.length(),60)).replace('\n',' ')).put("kind",kind).put("created",System.currentTimeMillis()).put("turns",new JSONArray());
            StoryDocument.prepare(doc);doc.put("kind",kind).put("prompt_target",promptTarget);
            JSONObject target=append?null:rewrite;
            if(narrative()&&target!=null){
                JSONObject source=WritingPassage.source(doc,target.optString("target_scene"));
                if(!StoryDocument.matchesSelection(source,target)||!doc.getString("chapter").equals(source.optString("chapter"))){
                    rewrite=null;persistDraft();render();error(t("A cena mudou. Gere uma revisão a partir da versão atual."));
                    choosePassage();return;
                }
            }
            boolean continueButton=request.equals(t("Continue de onde parou, sem repetir o texto anterior."));
            if(narrative()&&!append&&target==null&&!continueButton&&!WritingPassage.continuation(request)){
                String chapter=WritingPassage.requestedChapter(doc,request);
                List<JSONObject> sources=WritingPassage.sources(doc,chapter);
                if(chapter.isEmpty()||(sources.isEmpty()&&WritingPassage.asksForEdit(request)&&doc.getJSONArray("chapters").length()>1)){
                    error(t("Escolha o capítulo e o trecho que deseja editar."));
                    chapters();return;
                }
                if(!sources.isEmpty()){
                    target=WritingPassage.resolve(sources,request);
                    if(target==null){WritingPassage.choose(this,sources,true,chapter.equals(doc.getString("chapter")));return;}
                }
            }
            if(target!=null){
                JSONObject source=WritingPassage.source(doc,target.getString("target_scene"));
                doc.put("chapter",source.getString("chapter"));
            }
            JSONObject turn=new JSONObject().put("id",UUID.randomUUID().toString()).put("request",request).put("model",model).put("model_name",selected.name).put("server",base).put("tokens",tokens).put("temperature",temperature).put("created",System.currentTimeMillis()).put("state","preparing");
            turn.put("writing_style",doc.optString("writing_style","natural"));
            turn.put("writing_facts",writingOptions.context(doc));
            if (doc.getJSONArray("turns").length()==0 && (doc.optString("title").equals(t("Nova história")) || doc.optString("title").equals(t("Novo texto")) || doc.optString("title").equals(t("Novo prompt")) || doc.optString("title").equals(t("Novo roteiro"))))
                doc.put("title",request.substring(0, Math.min(60,request.length())).replace('\n',' '));
            turn.put("story_v2",true).put("kind",kind).put("prompt_target",promptTarget).put("chapter",doc.getString("chapter")).put("context",contextLimit);if(target!=null)for(Iterator<String> keys=target.keys();keys.hasNext();){String key=keys.next();turn.put(key,target.get(key));}
            doc.getJSONArray("turns").put(turn);doc.put("draft","").put("updated",System.currentTimeMillis());doc.remove("rewrite");store.put(doc);active=doc.getString("id");handler.removeCallbacks(saveDraft);saveOptions();binding=true;input.setText("");binding=false;
            rewrite=null;reader.focus(turn.optString("target_scene"),turn.getString("id"));jobs.submit(doc,turn,UiLanguage.tag(activity));render();((InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);input.clearFocus();if(turn.optString("target_scene").isEmpty())scrollToPassage("turn/"+turn.getString("id"));
        }catch(Exception e){error(shortError(e));}
    }
    void documentMenu(){
        if(active.isEmpty()||loadFailed)return;
        actionMenu(toolbar.getChildAt(toolbar.getChildCount()-1),new String[]{"Renomear","Apagar texto"},new Runnable[]{this::rename,this::delete});
    }
    void rename(){try{JSONObject doc=current();if(doc==null)return;EditText name=field("Renomear",doc.getString("title"),1);name.setSingleLine(true);name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});new WritingPanel.Builder(this).setTitle(t("Renomear")).setView(name).setNegativeButton(t("Cancelar"),null).setPositiveButton(t("Salvar"),(d,w)->{try{String value=name.getText().toString().trim();JSONObject latest=current();if(!value.isEmpty()&&latest!=null){latest.put("title",value);store.put(latest);render();}}catch(Exception e){error(shortError(e));}}).show();}catch(Exception e){error(shortError(e));}}
    void delete(){final String id=active;new WritingPanel.Builder(this).setTitle(t("Apagar texto?")).setMessage(t("Remove este texto e suas versões do app. Tarefas já enviadas ao PC não são canceladas. Não é possível desfazer.")).setNegativeButton(t("Cancelar"),null).setPositiveButton(t("Apagar"),(d,w)->{try{handler.removeCallbacks(saveDraft);store.delete(id);if(active.equals(id)){page=Page.LIBRARY;active="";saveOptions();bindDraft();}render();historyChanged.run();}catch(Exception e){error(shortError(e));}}).show();}
    boolean clear(){try{handler.removeCallbacks(saveDraft);if(store==null)return !new java.io.File(activity.getFilesDir(),"text-studio.json").exists();store.clear();active="";prefs.edit().remove("text_new_draft").remove("text_active").commit();binding=true;input.setText("");binding=false;render();historyChanged.run();return true;}catch(Exception e){return false;}}
    void close(){pause();visible=false;if(activePanel!=null)activePanel.dismiss();setOptionsVisible(false);syncBack();closed=true;if(jobs!=null)jobs.close();handler.removeCallbacksAndMessages(null);worker.shutdown();}
}
