package com.leal.comfyremote;

import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;

/** Large format cards keep the entry screen independent of manuscript navigation. */
final class WritingHome {
    static void populate(TextStudio ui){
        LinearLayout page=ui.column();page.setPadding(ui.dp(4),ui.dp(12),ui.dp(4),ui.dp(16));
        TextView title=ui.label("O que vamos criar?",26,true);title.setPadding(ui.dp(4),0,ui.dp(4),ui.dp(8));page.addView(title);
        TextView subtitle=ui.label("Escolha um formato e conte sua ideia.",14,false);subtitle.setPadding(ui.dp(4),0,ui.dp(4),ui.dp(20));page.addView(subtitle);
        boolean narrow=ui.activity.getResources().getConfiguration().screenWidthDp<350||ui.activity.getResources().getConfiguration().fontScale>1.25f;
        int columns=narrow?1:2;
        for(int first=0;first<WritingModes.ALL.length;first+=columns){
            LinearLayout row=ui.row();row.setGravity(Gravity.TOP);
            for(int i=first;i<Math.min(first+columns,WritingModes.ALL.length);i++){
                String mode=WritingModes.ALL[i];View card=card(ui,mode,narrow);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(i==first?0:ui.dp(5),0,i==first&&columns>1?ui.dp(5):0,0);row.addView(card,lp);
            }
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=ui.dp(10);page.addView(row,lp);
        }
        ui.body.addView(page);
    }
    static View card(TextStudio ui,String mode,boolean narrow){
        LinearLayout card=ui.column();card.setPadding(ui.dp(16),ui.dp(15),ui.dp(16),ui.dp(16));card.setMinimumHeight(ui.dp(narrow?108:158));
        card.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20FFFFFF),FlowDesign.shape(ui.activity,FlowDesign.SURFACE,22,false),null));
        LinearLayout icons=ui.row();ImageView symbol=new ImageView(ui.activity);symbol.setImageDrawable(FlowDesign.icon(ui.activity,WritingModes.icon(mode),25));icons.addView(symbol,ui.size(28,30));View gap=new View(ui.activity);icons.addView(gap,new LinearLayout.LayoutParams(0,1,1));ImageView check=new ImageView(ui.activity);check.setImageDrawable(FlowDesign.icon(ui.activity,"right",17));check.setAlpha(.55f);icons.addView(check,ui.size(20,24));card.addView(icons);
        TextView title=ui.label(WritingModes.title(mode),17,true);title.setPadding(0,ui.dp(12),0,ui.dp(6));card.addView(title);
        TextView description=ui.label(WritingModes.description(mode),12,false);description.setLineSpacing(ui.dp(2),1);card.addView(description);
        card.setClickable(true);card.setFocusable(true);card.setContentDescription(ui.t(WritingModes.title(mode))+". "+ui.t(WritingModes.description(mode)));card.setOnClickListener(v->ui.openArea(mode));return card;
    }
}
