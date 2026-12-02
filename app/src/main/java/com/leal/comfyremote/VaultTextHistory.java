package com.leal.comfyremote;

import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Each finished writing turn has its own tile and stable address inside its document. */
final class VaultTextHistory {
    static final class Entry {
        final String id, turnId, title, kind, excerpt, chapter, scene;
        final int index;
        final boolean manuscript;
        final long time;

        Entry(JSONObject doc, JSONObject turn, int index, String text, JSONObject currentScene) {
            id = doc.optString("id");
            turnId = turn.optString("id");
            this.index = index;
            title = doc.optString("title");
            kind = WritingModes.valid(turn.optString("kind",doc.optString("kind")));
            chapter = turn.optString("chapter");
            manuscript = turn.optBoolean("accepted");
            scene = currentScene == null ? "" : currentScene.optString("id");
            long submitted = turn.optLong("created",doc.optLong("created"));
            time = submitted > 0 ? submitted + turn.optLong("elapsed") : doc.optLong("updated");
            excerpt = text.substring(0, Math.min(380,text.length())).trim();
        }

        String key() { return "writing/"+id+"/"+(turnId.isEmpty() ? "index/"+index : turnId); }

        String fullText(JSONObject doc) throws JSONException {
            if (doc == null) return "";
            JSONObject turn = turnId.isEmpty() ? doc.getJSONArray("turns").optJSONObject(index) : StoryDocument.turn(doc,turnId);
            if (turn == null || "discarded".equals(turn.optString("decision"))) return "";
            if (manuscript && StoryDocument.scene(doc,turn.optString("scene")) == null) return "";
            return scene.isEmpty() ? turn.optString("answer") : StoryDocument.scene(doc,scene).optString("text");
        }
    }

    static void collect(JSONObject doc,List<Entry> into) throws JSONException {
        JSONArray turns = doc.optJSONArray("turns");
        if (turns == null) return;
        Map<String,JSONObject> scenes = new HashMap<>();
        JSONArray manuscript = doc.optJSONArray("scenes");
        if (manuscript != null) for (int i=0;i<manuscript.length();i++) {
            JSONObject scene = manuscript.getJSONObject(i);
            scenes.put(scene.optString("id"),scene);
        }
        Set<String> seenScenes = new HashSet<>();
        for (int i=turns.length()-1;i>=0;i--) {
            JSONObject turn = turns.optJSONObject(i);
            if (turn == null || !"done".equals(turn.optString("state")) ||
                    "memory".equals(turn.optString("task")) || "discarded".equals(turn.optString("decision"))) continue;
            JSONObject currentScene = null;
            if (turn.optBoolean("accepted") && WritingModes.narrative(doc.optString("kind"))) {
                String id = turn.optString("scene");
                if (!scenes.containsKey(id)) continue;
                if (seenScenes.add(id)) currentScene = scenes.get(id);
            }
            String text = currentScene == null ? turn.optString("answer") : currentScene.optString("text");
            if (!text.trim().isEmpty()) into.add(new Entry(doc,turn,i,text,currentScene));
        }
    }

    static View card(TextStudio ui,Entry entry,Runnable open) {
        LinearLayout page = ui.column();
        page.setPadding(ui.dp(13),ui.dp(12),ui.dp(13),ui.dp(11));
        page.setBackground(FlowDesign.shape(ui.activity,FlowDesign.SURFACE,16,true));
        page.setClipToOutline(true);
        TextView kind = ui.label(WritingModes.title(entry.kind),11,true);
        kind.setCompoundDrawables(FlowDesign.icon(ui.activity,WritingModes.icon(entry.kind),15),null,null,null);
        kind.setCompoundDrawablePadding(ui.dp(6));
        kind.setSingleLine(true);
        kind.setEllipsize(TextUtils.TruncateAt.END);
        page.addView(kind);
        TextView passage = ui.label("",16,true);
        passage.setText(entry.excerpt);
        passage.setTypeface(Typeface.create("serif",Typeface.NORMAL));
        passage.setGravity(Gravity.TOP | Gravity.START);
        passage.setPadding(0,ui.dp(9),0,ui.dp(6));
        passage.setEllipsize(TextUtils.TruncateAt.END);
        passage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or_,ob) -> {
            int lines = Math.max(1,(b-t-passage.getPaddingTop()-passage.getPaddingBottom())/Math.max(1,passage.getLineHeight()));
            if (passage.getMaxLines()!=lines) passage.setMaxLines(lines);
        });
        page.addView(passage,new LinearLayout.LayoutParams(-1,0,1));
        TextView title = ui.label("",11,false);
        title.setText(entry.title);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        page.addView(title);
        page.setContentDescription(kind.getText()+", "+entry.title+", "+entry.excerpt);
        page.setFocusable(true);
        page.setOnClickListener(v -> open.run());
        return page;
    }
}
