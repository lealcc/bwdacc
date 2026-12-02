package com.leal.comfyremote;

/** Formats share transport and storage, but only narrative formats need story chrome. */
final class WritingModes {
    static final String[] ALL={"free","story","script","prompt"};
    static String valid(String value){for(String kind:ALL)if(kind.equals(value))return kind;return "free";}
    static boolean narrative(String kind){return "story".equals(kind)||"script".equals(kind);}
    static String title(String kind){switch(kind){case "story":return "História";case "script":return "Roteiro";case "prompt":return "Prompts";default:return "Texto livre";}}
    static String newTitle(String kind) {
        switch(kind) {
            case "story": return "Nova história";
            case "script": return "Novo roteiro";
            case "prompt": return "Novo prompt";
            default: return "Novo texto";
        }
    }
    static String icon(String kind){switch(kind){case "story":return "book";case "script":return "video";case "prompt":return "agent";default:return "text";}}
    static String description(String kind){switch(kind){case "story":return "Personagens, capítulos e continuidade.";case "script":return "Cenas, ações e diálogos.";case "prompt":return "Comandos para imagem, vídeo e IA.";default:return "Ideias, artigos e textos do dia a dia.";}}
    static String hint(String kind,boolean continuing){if("prompt".equals(kind))return continuing?"O que você quer ajustar no prompt?":"Descreva a ideia para seu prompt…";if("script".equals(kind))return continuing?"Continue ou ajuste o roteiro…":"Sobre o que será o roteiro?";if("story".equals(kind))return continuing?"Peça ajustes ou continue a história…":"Como começa sua história?";return continuing?"Peça ajustes ou continue o texto…":"O que você quer escrever?";}
    static String target(String value){return "video".equals(value)||"text".equals(value)?value:"image";}
    static String targetName(String value){return "video".equals(value)?"Vídeo":"text".equals(value)?"Texto":"Imagem";}
    static String promptBrief(String target){
        String common="Create or refine a copy-ready prompt, not the resulting image, video, story or answer. Return only the prompt, without preamble or quotation marks. Preserve the author's idea and explicit language. Use previous drafts only when the author asks for a refinement. Do not invent model-specific tokens, flags or unsupported parameters. ";
        if("video".equals(target))return common+"For video, describe visible action, a coherent temporal progression, camera motion and visual style. Include audio or dialogue only when requested. Avoid freezing the entire scene around a single pose.";
        if("text".equals(target))return common+"For a text model, define the task, useful context, constraints and expected output format. Do not execute the task yourself. Use placeholders for essential unknown facts instead of inventing them. Write the actual instructions addressed to the downstream model, never an instruction to write another prompt. Example request: a prompt for summarizing an article. Example output: Summarize the article below in five concise bullet points. Preserve facts and flag uncertainty. Article: [ARTICLE]. Apply this transformation to the author request below.";
        return common+"For an image, describe the subject, composition, setting, lighting and visual style. Keep it visually concrete and coherent. Do not add a story or a list of unrelated variants.";
    }
    static String request(String request,String kind,String target){
        if("prompt".equals(kind))return promptBrief(target)+"\n\nAUTHOR REQUEST:\n"+request;
        if("script".equals(kind))return "Write or revise a usable script with scene headings, action and dialogue. Follow the requested medium, duration and language. Return the requested script directly.\n\nAUTHOR REQUEST:\n"+request;
        if("free".equals(kind))return "Write or revise the requested text in its appropriate format; this is general writing, not necessarily fiction. Preserve the author's facts and intent. Do not invent citations. Return only the requested content.\n\nAUTHOR REQUEST:\n"+request;
        return request;
    }
}
