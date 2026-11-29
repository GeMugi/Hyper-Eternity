package com.ilha.relogios;

/** Textos que saem do código Java para a tela da extensão: português no aparelho em português, senão inglês. */
public final class Tx {
    private Tx() {}

    static boolean en() {
        return !"pt".equals(java.util.Locale.getDefault().getLanguage());
    }

    static String t(String pt, String en) {
        return en() ? en : pt;
    }

    /** Traduções que faltam no mapa da tela (chamado pela tela quando a frase não está lá). */
    private static final java.util.Map<String, String> UI = new java.util.HashMap<String, String>();
    static {
        UI.put("Vidro líquido (reflexo e refração)", "Liquid glass (reflection and refraction)");
    }

    public static String ui(String pt) {
        String en = UI.get(pt);
        return en != null ? en : pt;
    }
}
