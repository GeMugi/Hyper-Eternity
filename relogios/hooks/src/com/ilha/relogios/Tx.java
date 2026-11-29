package com.ilha.relogios;

/** Textos que saem do código Java para a tela da extensão: português no aparelho em português, senão inglês. */
final class Tx {
    private Tx() {}

    static boolean en() {
        return !"pt".equals(java.util.Locale.getDefault().getLanguage());
    }

    static String t(String pt, String en) {
        return en() ? en : pt;
    }
}
