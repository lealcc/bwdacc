package com.leal.comfyremote;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;
import org.json.JSONException;

/** The document shelf for a single writing format. */
final class WritingLibrary {
    final LinearLayout view;
    final ListView list;
    private final TextStudio ui;
    private final Button create;
    private final TextView empty;
    private final Shelf adapter;
    private List<TextStore.HistoryItem> items = Collections.emptyList();

    WritingLibrary(TextStudio owner) {
        ui = owner;
        view = ui.column();
        view.setPadding(ui.dp(4),ui.dp(12),ui.dp(4),0);
        create = ui.button("Novo texto",ui::newDocument);
        FlowDesign.labelIcon(create,"plus");
        view.addView(create,new LinearLayout.LayoutParams(-1,ui.dp(48)));

        TextView header = ui.label("Histórico de textos",13,true);
        header.setPadding(ui.dp(8),ui.dp(24),ui.dp(8),ui.dp(8));
        view.addView(header);
        empty = ui.label("Nenhum texto salvo ainda.",15,false);
        empty.setPadding(ui.dp(8),ui.dp(8),ui.dp(8),0);
        view.addView(empty);
        list = new ListView(ui.activity);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        adapter = new Shelf();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,row,index,id) -> ui.open(adapter.getItem(index).id));
        view.addView(list,new LinearLayout.LayoutParams(-1,0,1));
    }

    void refresh() throws JSONException {
        create.setText(ui.t(WritingModes.newTitle(ui.kind)));
        create.setEnabled(!ui.loadFailed);
        items = ui.loadFailed ? Collections.emptyList() : ui.store.history(ui.kind);
        adapter.notifyDataSetChanged();
        empty.setText(ui.t(ui.loadFailed ? "Não foi possível ler o histórico de textos." : "Nenhum texto salvo ainda."));
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private final class Shelf extends BaseAdapter {
        private final DateFormat dates = DateFormat.getDateInstance(DateFormat.MEDIUM,Locale.forLanguageTag(UiLanguage.tag(ui.activity)));
        public int getCount(){return items.size();}
        public TextStore.HistoryItem getItem(int index){return items.get(index);}
        public long getItemId(int index){return index;}
        public View getView(int index,View recycled,ViewGroup parent){
            Row row = recycled == null ? new Row() : (Row) recycled;
            TextStore.HistoryItem item = getItem(index);
            String name = item.title.isEmpty() ? ui.t(WritingModes.newTitle(ui.kind)) : item.title;
            boolean untitledDraft = item.draftOnly && !item.preview.isEmpty() && name.equals(ui.t(WritingModes.newTitle(ui.kind)));
            row.name.setText(untitledDraft ? item.preview : name);
            row.preview.setText(untitledDraft ? ui.t("Rascunho") : item.preview);
            row.preview.setVisibility(item.preview.isEmpty() || (!untitledDraft && name.equals(item.preview)) ? View.GONE : View.VISIBLE);
            row.date.setText(item.updated > 0 ? dates.format(new Date(item.updated)) : "");
            row.date.setVisibility(item.updated > 0 ? View.VISIBLE : View.GONE);
            return row;
        }
    }
    private final class Row extends FrameLayout {
        final TextView name,preview,date;
        Row(){
            super(ui.activity);
            setPadding(0,0,0,ui.dp(8));
            LinearLayout card = ui.column();
            card.setPadding(ui.dp(16),ui.dp(12),ui.dp(16),ui.dp(14));
            card.setBackground(FlowDesign.shape(ui.activity,FlowDesign.SURFACE,18,false));
            addView(card);
            LinearLayout top = ui.row();
            name = ui.label("",16,true);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            ImageView arrow = new ImageView(ui.activity);
            arrow.setImageDrawable(FlowDesign.icon(ui.activity,"right",16));
            arrow.setAlpha(.55f);
            top.addView(arrow,ui.size(24,24));
            card.addView(top);
            preview = ui.label("",14,false);
            preview.setMaxLines(2);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            preview.setPadding(0,ui.dp(4),0,0);
            card.addView(preview);
            date = ui.label("",11,false);
            date.setGravity(Gravity.START);
            date.setPadding(0,ui.dp(8),0,0);
            card.addView(date);
        }
    }
}
