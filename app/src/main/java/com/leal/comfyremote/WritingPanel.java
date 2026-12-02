package com.leal.comfyremote;

import android.content.DialogInterface;
import android.view.*;
import android.widget.*;

/** An in-page editor, not a second Android window. One panel owns the workspace. */
final class WritingPanel implements DialogInterface {
    final TextStudio owner;
    final LinearLayout view;
    final FrameLayout content;
    final Builder spec;
    boolean shown, keepOpen;
    DialogInterface.OnDismissListener dismissed;

    WritingPanel(Builder spec){
        this.spec=spec;owner=spec.owner;view=owner.column();FlowDesign.surface(view);
        LinearLayout header=owner.row();
        header.addView(owner.icon("left","Voltar",this::cancel),owner.size(44,48));
        TextView title=owner.label(spec.title,17,true);title.setMaxLines(2);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));view.addView(header);
        content=new FrameLayout(owner.activity);view.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        setView(spec.body);
        if(spec.positive!=null||spec.neutral!=null){
            LinearLayout actions=owner.row();actions.setPadding(0,owner.dp(8),0,0);
            if(spec.neutral!=null)addAction(actions,spec.neutral,spec.onNeutral,BUTTON_NEUTRAL);
            if(spec.positive!=null)addAction(actions,spec.positive,spec.onPositive,BUTTON_POSITIVE);
            view.addView(actions);
        }
    }
    void addAction(LinearLayout row,String title,DialogInterface.OnClickListener action,int which){
        Button button=owner.button(title,()->{keepOpen=false;if(action!=null)action.onClick(this,which);if(!keepOpen)dismiss();});
        FlowDesign.labelIcon(button,actionIcon(title));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,owner.dp(48),1);lp.setMargins(owner.dp(3),0,owner.dp(3),0);row.addView(button,lp);
    }
    static String actionIcon(String label){
        String text=UiLanguage.original(label).toLowerCase(java.util.Locale.ROOT);
        if(text.contains("memória")||text.contains("resumo"))return "memory";
        if(text.contains("capítulo")||text.contains("cena"))return "book";
        if(text.equals("salvar")||text.equals("aceitar"))return "check";
        if(text.equals("atualizar")||text.equals("restaurar"))return "refresh";
        if(text.startsWith("copiar"))return "copy";
        if(text.startsWith("revis"))return "edit";
        if(text.startsWith("novo")||text.startsWith("adicionar"))return "plus";
        if(text.contains("versões"))return "layers";
        return MenuIcons.kind(label);
    }
    void setView(View body){
        content.removeAllViews();if(body==null)return;
        if(body.getParent() instanceof ViewGroup)((ViewGroup)body.getParent()).removeView(body);
        if(body instanceof ScrollView){content.addView(body,new FrameLayout.LayoutParams(-1,-1));}
        else{ScrollView scroll=new ScrollView(owner.activity);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));content.addView(scroll,new FrameLayout.LayoutParams(-1,-1));}
    }
    View getContentView(){return view;}
    boolean isShowing(){return shown;}
    void setOnDismissListener(DialogInterface.OnDismissListener listener){dismissed=listener;}
    void show(){
        if(owner.activePanel!=null)owner.activePanel.dismiss();
        owner.hideKeyboard();owner.setOptionsVisible(false);owner.activePanel=this;shown=true;
        owner.workspace.addView(view,new FrameLayout.LayoutParams(-1,-1));owner.scroll.setVisibility(View.GONE);
        owner.toolbar.setVisibility(View.GONE);owner.navigation.setVisibility(View.GONE);owner.composer.setVisibility(View.GONE);owner.status.setVisibility(View.GONE);
        owner.syncBack();UiMotion.enter(view);
    }
    @Override public void dismiss(){
        if(!shown)return;shown=false;
        if(owner.activePanel==this){owner.hideKeyboard();owner.workspace.removeView(view);owner.activePanel=null;
            owner.scroll.setVisibility(View.VISIBLE);owner.toolbar.setVisibility(View.VISIBLE);owner.navigation.setVisibility(View.VISIBLE);owner.composer.setVisibility(View.VISIBLE);owner.status.setVisibility(View.VISIBLE);owner.syncChrome();owner.syncBack();UiMotion.enter(owner.scroll);}
        if(dismissed!=null)dismissed.onDismiss(this);
    }
    @Override public void cancel(){if(spec.onNegative!=null)spec.onNegative.onClick(this,BUTTON_NEGATIVE);dismiss();}

    static final class Builder {
        final TextStudio owner;String title="",positive,neutral;View body;
        DialogInterface.OnClickListener onPositive,onNeutral,onNegative;
        Builder(TextStudio owner){this.owner=owner;}
        Builder setTitle(String value){title=value;return this;}
        Builder setView(View value){body=value;return this;}
        Builder setMessage(String value){TextView text=owner.label(value,15,false);text.setPadding(owner.dp(12),owner.dp(20),owner.dp(12),owner.dp(20));body=text;return this;}
        Builder setPositiveButton(String title,DialogInterface.OnClickListener action){positive=title;onPositive=action;return this;}
        Builder setNegativeButton(String title,DialogInterface.OnClickListener action){onNegative=action;return this;}
        Builder setNeutralButton(String title,DialogInterface.OnClickListener action){neutral=title;onNeutral=action;return this;}
        Builder setItems(String[] labels,DialogInterface.OnClickListener action){
            LinearLayout list=owner.column();for(int i=0;i<labels.length;i++){final int index=i;
                Button row=owner.button(labels[i],()->{WritingPanel current=owner.activePanel;if(current==null)return;current.keepOpen=false;action.onClick(current,index);if(!current.keepOpen)current.dismiss();});
                FlowDesign.labelIcon(row,actionIcon(labels[i]));row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);list.addView(row,new LinearLayout.LayoutParams(-1,owner.dp(54)));}
            body=list;return this;
        }
        Builder setMultiChoiceItems(String[] labels,boolean[] chosen,DialogInterface.OnMultiChoiceClickListener action){
            LinearLayout list=owner.column();for(int i=0;i<labels.length;i++){final int index=i;Button pick=owner.button(labels[i],()->{});pick.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);pick.setSelected(chosen[i]);FlowDesign.labelIcon(pick,chosen[i]?"check":"plus");pick.setOnClickListener(v->{chosen[index]=!chosen[index];pick.setSelected(chosen[index]);FlowDesign.labelIcon(pick,chosen[index]?"check":"plus");action.onClick(owner.activePanel,index,chosen[index]);});list.addView(pick,new LinearLayout.LayoutParams(-1,owner.dp(54)));}body=list;return this;
        }
        WritingPanel create(){return new WritingPanel(this);}
        WritingPanel show(){WritingPanel panel=create();panel.show();return panel;}
    }
}
