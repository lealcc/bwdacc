package com.leal.comfyremote;

enum WritingStyle {
    NATURAL("natural", "Natural", "Seguir a voz do pedido", ""),
    CINEMATIC("cinematic", "Cineasta", "Ação, ritmo e detalhes visuais", "Favor concrete visual details, physical action and rhythmic transitions."),
    LYRIC("lyric", "Poeta", "Imagens sensoriais e musicalidade", "Use precise sensory imagery and varied cadence. Keep metaphors economical."),
    CHRONICLER("chronicler", "Cronista", "Olhar íntimo sobre o cotidiano", "Observe small everyday details with conversational warmth and understated wit."),
    MINIMAL("minimal", "Minimalista", "Frases curtas e linguagem direta", "Use short, purposeful sentences, precise verbs and restrained description.");

    final String id, title, subtitle, instruction;

    WritingStyle(String id, String title, String subtitle, String instruction) {
        this.id = id;
        this.title = title;
        this.subtitle = subtitle;
        this.instruction = instruction;
    }

    static WritingStyle from(String id) {
        for (WritingStyle style : values()) if (style.id.equals(id)) return style;
        return NATURAL;
    }
}
