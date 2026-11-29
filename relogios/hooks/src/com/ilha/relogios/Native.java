package com.ilha.relogios;

/**
 * O módulo do vidro v56+ tem, dentro da libhwui, um efeito só do relógio (o modo 250 da mistura de
 * view passa a usar um shader próprio, que acha a borda do número na placa de vídeo a cada quadro).
 * Com ele, o número é desenhado normal e o vidro sai inteiro da lib: sem mapa de relevo e sem gêmea.
 */
final class Native {
    private Native() {}

    static final long MARK_AT = 0xb843f0L;
    static final byte[] MARK = "HEclockglass".getBytes();
    static Boolean on;
    static int ver;

    /** v64+: o shader lê o relevo que a extensão desenha (Relief). */
    static boolean relief() {
        return on() && ver >= 64;
    }

    static boolean on() {
        if (on != null) return on;
        boolean r = false;
        try {
            java.io.RandomAccessFile f = new java.io.RandomAccessFile("/system/lib64/libhwui.so", "r");
            try {
                if (f.length() > MARK_AT + 16) {
                    byte[] b = new byte[MARK.length + 2];
                    f.seek(MARK_AT);
                    f.readFully(b);
                    r = java.util.Arrays.equals(java.util.Arrays.copyOf(b, MARK.length), MARK);
                    if (r) try { ver = Integer.parseInt(new String(b, MARK.length, 2)); } catch (Throwable ignored) {}
                }
            } finally {
                f.close();
            }
        } catch (Throwable t) {
            com.ilha.relogios.xp.XposedBridge.log("[Relógios HOS4] vidro: não deu para ler a libhwui: " + t);
        }
        on = r;
        com.ilha.relogios.xp.XposedBridge.log("[Relógios HOS4] vidro: efeito do relógio na lib " + (r ? "presente (v" + ver + ")" : "ausente"));
        return r;
    }
}
