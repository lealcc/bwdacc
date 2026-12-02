package com.leal.comfyremote;

import android.graphics.Color;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.regex.*;

/** All composer pickers occupy the same bounded surface below the draft. */
final class WritingOptions {
    enum Page { MAIN, MODELS, STYLE, FRAGMENTS }
    private final TextStudio ui;
    Page page = Page.MAIN;
    private String modelQuery = "";
    private boolean searching;
    private LinearLayout list;
    private static final Pattern QUANT = Pattern.compile("(?i)(?:^|[-_])((?:PTQ|IQ|Q)\\d+(?:_[A-Z0-9]+)*)");

    WritingOptions(TextStudio ui) { this.ui = ui; }

    void show(Page next) {
        ui.hideKeyboard();
        page = next;
        searching = false;
        modelQuery = "";
        if (!UiMotion.showing(ui.optionsScroll)) ui.setOptionsVisible(true);
        else draw();
        ui.optionsScroll.scrollTo(0, 0);
        UiMotion.enter(ui.optionsPanel);
        if (next == Page.MODELS && ui.catalog == null) ui.loadModels(false);
    }

    void refreshCatalog() {
        if (!UiMotion.showing(ui.optionsScroll)) return;
        if (page == Page.MODELS && list != null) fillModels();
        if (page == Page.MAIN) draw();
    }

    private JSONObject document() throws Exception {
        JSONObject doc = ui.current();
        return doc == null ? new JSONObject() : doc;
    }

    void draw() {
        LinearLayout panel = ui.optionsPanel;
        panel.removeAllViews();
        panel.setPadding(ui.dp(8),ui.dp(6),ui.dp(8),ui.dp(6));
        ui.optionsScroll.setBackground(FlowDesign.shape(ui.activity, FlowDesign.SURFACE, 24, true));
        ui.optionsScroll.setClipToOutline(true);
        panel.setFocusableInTouchMode(true);
        list = null;
        try {
            switch (page) {
                case MODELS: models(panel); break;
                case STYLE: styles(panel); break;
                case FRAGMENTS: fragments(panel); break;
                default: main(panel);
            }
        } catch (Exception e) { ui.error(TextStudio.shortError(e)); }
    }

    private void main(LinearLayout panel) throws Exception {
        JSONObject doc = document();
        if ("prompt".equals(ui.kind))
            ui.choices(panel,new String[]{"image","video","text"},new String[]{ui.t("Imagem"),ui.t("Vídeo"),ui.t("Texto")},ui.promptTarget,ui::choosePromptTarget);
        String model = ui.t("Escolher modelo");
        if (ui.catalog != null) {
            for (TextGeneration.Model item : TextGeneration.models(ui.catalog))
                if (ui.model.equals(item.path)) { model = modelTitle(item); break; }
        }
        row(panel,"memory",model,ui.t("Modelo de texto"),false,"right",() -> show(Page.MODELS));
        WritingStyle style = WritingStyle.from(doc.optString("writing_style"));
        row(panel,"edit",ui.t("Estilo de escrita"),ui.t(style.title),false,"right",() -> show(Page.STYLE));
        Set<String> selected = ids(doc);
        List<String> names = new ArrayList<>();
        for (ReferencePreset p : eligible()) if (selected.contains(p.id)) names.add(p.name);
        row(panel,"layers",ui.t("Fragmentos"),android.text.TextUtils.join(" · ",names),false,"right",() -> show(Page.FRAGMENTS));
    }

    private LinearLayout header(LinearLayout panel, String title) {
        LinearLayout bar = ui.row();
        bar.addView(ui.icon("left","Voltar",() -> show(Page.MAIN)),ui.size(44,44));
        bar.addView(ui.label(title,15,true),new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(bar);
        return bar;
    }

    private void models(LinearLayout panel) {
        LinearLayout bar = header(panel,"Modelos instalados");
        bar.addView(ui.icon("search","Buscar modelo",() -> {
            ui.hideKeyboard();
            searching = !searching;
            modelQuery = "";
            draw();
        }),ui.size(44,44));
        bar.addView(ui.icon("refresh","Atualizar",() -> ui.loadModels(true)),ui.size(44,44));
        if (searching) {
            EditText query = new EditText(ui.activity);
            FlowDesign.prompt(query);
            query.setSingleLine(true);
            query.setTextSize(14);
            query.setHint(ui.t("Buscar modelo"));
            query.setBackground(FlowDesign.shape(ui.activity,FlowDesign.CONTROL,14,false));
            query.setPadding(ui.dp(12),0,ui.dp(12),0);
            panel.addView(query,new LinearLayout.LayoutParams(-1,ui.dp(44)));
            query.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
                public void afterTextChanged(Editable s) {}
                public void onTextChanged(CharSequence s,int start,int before,int count) {
                    modelQuery = s.toString().trim().toLowerCase(Locale.ROOT);
                    fillModels();
                }
            });
            query.requestFocus();
            query.post(() -> {
                if (query.hasFocus()) ((android.view.inputmethod.InputMethodManager)ui.activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)).showSoftInput(query,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
        }
        list = ui.column();
        panel.addView(list);
        fillModels();
    }

    private void fillModels() {
        if (list == null) return;
        list.removeAllViews();
        if (ui.loading || ui.catalog == null) {
            list.addView(ui.label(ui.loading || ui.catalogError.isEmpty() ? "Carregando modelos…" : ui.catalogError,13,false));
            return;
        }
        try {
            List<TextGeneration.Model> models = TextGeneration.models(ui.catalog);
            models.sort((a,b) -> Boolean.compare(b.path.equals(ui.model),a.path.equals(ui.model)));
            for (TextGeneration.Model item : models) {
                String file = TextGeneration.filename(item.path);
                if (!(modelTitle(item)+" "+item.name+" "+file).toLowerCase(Locale.ROOT).contains(modelQuery)) continue;
                Matcher quant = QUANT.matcher(file);
                String format = quant.find() ? quant.group(1) : "";
                String detail = "";
                if (!item.available()) detail = ui.t("Falta o componente auxiliar deste modelo no servidor.");
                boolean selected = item.path.equals(ui.model);
                LinearLayout choice = row(list,"memory",modelTitle(item),detail,selected,selected ? "check" : "",() -> {
                    ui.model = item.path;
                    ui.saveOptions();
                    ui.updateSend();
                    show(Page.MAIN);
                });
                if (!format.isEmpty()) {
                    TextView badge = ui.label("",10,false);
                    badge.setText(format);
                    badge.setPadding(ui.dp(6),0,ui.dp(6),0);
                    choice.addView(badge,2);
                }
                choice.setContentDescription(item.name);
                choice.setEnabled(item.available());
                if (!item.available()) choice.setAlpha(.5f);
            }
            if (list.getChildCount()==0) list.addView(ui.label("Nenhum modelo encontrado.",14,false));
        } catch (Exception e) { ui.error(TextStudio.shortError(e)); }
    }

    private String modelTitle(TextGeneration.Model model) {
        String stem = TextGeneration.filename(model.path).replaceFirst("(?i)\\.gguf$","");
        if (!stem.equals(model.name)) return model.name;
        String readable = stem.replaceFirst("(?i)[-_](?:UD[-_])?(?:Q|IQ|PTQ)\\d+(?:_[a-z0-9]+)*$","")
                .replaceAll("(?<=[a-zA-Z])(?=\\d)", " ").replace('-', ' ').replace('_', ' ').trim();
        return readable.isEmpty() ? model.name : readable;
    }

    private void styles(LinearLayout panel) throws Exception {
        header(panel,"Estilo de escrita");
        WritingStyle selected = WritingStyle.from(document().optString("writing_style"));
        for (WritingStyle style : WritingStyle.values()) {
            boolean active = style == selected;
            row(panel,"edit",ui.t(style.title),ui.t(style.subtitle),active,active ? "check" : "",() -> {
                try {
                    JSONObject doc = ui.ensureDocument();
                    doc.put("writing_style",style.id);
                    ui.store.put(doc);
                    show(Page.MAIN);
                } catch (Exception e) { ui.error(TextStudio.shortError(e)); }
            });
        }
    }

    private List<ReferencePreset> eligible() {
        List<ReferencePreset> result = new ArrayList<>();
        for (ReferencePreset p : ui.host.fragments()) {
            if (Arrays.asList("character","style","location","object").contains(p.kind)
                && p.useText && !p.description().isEmpty()) result.add(p);
        }
        return result;
    }

    private static Set<String> ids(JSONObject doc) {
        Set<String> selected = new LinkedHashSet<>();
        JSONArray ids = doc.optJSONArray("writing_fragments");
        if (ids != null) for (int i=0;i<ids.length();i++) selected.add(ids.optString(i));
        return selected;
    }

    private void fragments(LinearLayout panel) throws Exception {
        LinearLayout bar = header(panel,"Fragmentos");
        bar.addView(ui.icon("check","Salvar",() -> show(Page.MAIN)),ui.size(48,48));
        Set<String> selected = ids(document());
        List<ReferencePreset> options = eligible();
        if (options.isEmpty()) panel.addView(ui.label("Nenhum fragmento de texto disponível.",14,false));
        for (ReferencePreset p : options) {
            boolean active = selected.contains(p.id);
            row(panel,p.icon(),p.name,p.label(),active,active ? "check" : "plus",() -> {
                try {
                    JSONObject doc = ui.ensureDocument();
                    Set<String> next = ids(doc);
                    if (!next.remove(p.id)) next.add(p.id);
                    doc.put("writing_fragments",new JSONArray(next));
                    context(doc,options);
                    ui.store.put(doc);
                    int scroll = ui.optionsScroll.getScrollY();
                    draw();
                    ui.optionsScroll.post(() -> ui.optionsScroll.scrollTo(0,scroll));
                } catch (Exception e) { ui.error(TextStudio.shortError(e)); }
            });
        }
    }

    String context(JSONObject doc) { return context(doc,eligible()); }

    private String context(JSONObject doc,List<ReferencePreset> options) {
        StringBuilder facts = new StringBuilder(doc.optString("bible"));
        Set<String> selected = ids(doc);
        for (ReferencePreset p : options) if (selected.contains(p.id)) {
            if (facts.length()>0) facts.append("\n\n");
            facts.append(p.name).append(": ").append(p.description());
        }
        if (facts.length()>12000) throw new IllegalArgumentException(ui.t("Memória fixa muito longa. Selecione menos fragmentos."));
        return facts.toString();
    }

    private LinearLayout row(LinearLayout parent,String icon,String title,String detail,boolean selected,String end,Runnable action) {
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(detail.isEmpty()?48:56));
        row.setPadding(ui.dp(9),ui.dp(6),ui.dp(8),ui.dp(6));
        row.setBackground(FlowDesign.shape(ui.activity,selected?FlowDesign.CONTROL:Color.TRANSPARENT,16,selected));
        ImageView mark = new ImageView(ui.activity);
        mark.setImageDrawable(FlowDesign.icon(ui.activity,icon,17));
        mark.setScaleType(ImageView.ScaleType.CENTER);
        mark.setBackground(FlowDesign.shape(ui.activity,FlowDesign.CONTROL,11,false));
        row.addView(mark,ui.size(32,32));
        LinearLayout labels = ui.column();
        labels.setPadding(ui.dp(10),0,ui.dp(6),0);
        TextView name = ui.label("",14,true);
        name.setText(title);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(name);
        if (!detail.isEmpty()) {
            TextView secondary = ui.label("",12,false);
            secondary.setSingleLine(true);
            secondary.setEllipsize(TextUtils.TruncateAt.END);
            secondary.setText(detail);
            labels.addView(secondary);
        }
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        if (!end.isEmpty()) {
            ImageView trailing = new ImageView(ui.activity);
            trailing.setImageDrawable(FlowDesign.icon(ui.activity,end,16));
            row.addView(trailing,ui.size(18,18));
        }
        row.setFocusable(true);
        row.setSelected(selected);
        row.setContentDescription(title+(detail.isEmpty()?"":", "+detail));
        row.setOnClickListener(v -> action.run());
        parent.addView(row);
        return row;
    }
}
