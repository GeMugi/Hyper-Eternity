package com.ilha.relogios;

import android.view.View;
import java.lang.reflect.Method;

/**
 * Os 42 parâmetros do vidro que o próprio relógio entrega (TimeView.getGlassData, os mesmos que no HyperOS 4
 * vão para View.setMiGlass) convertidos para o vidro dos cartões da lib — o mesmo empacotamento que o
 * Hyper Eternity usa nas notificações. Assim o número recebe exatamente o material que o relógio pede.
 *
 * Ordem dos 42 (como o vidro dos cartões do HOS4): 0–3 curva de tons, 4 força da curva, 5 saturação,
 * 6 brilho, 7 escurecer, 8–9 faixa do escurecimento, 10 brilho embaixo, 11–14 cor do vidro (rgba),
 * 15 branco, 16 cor do fundo, 17 contraste, 18 alfa, 19 largura da lente, 20 curvatura, 21 espessura,
 * 22 distância do reflexo, 23 brilho do reflexo, 24 força do reflexo, 25–27 direção da luz,
 * 28 luz principal, 29 luz oposta, 30 abertura da luz, 32 refração, 33 saturação do fundo,
 * 34 brilho do fundo, 35 queima.
 */
final class Hx42 {
    private Hx42() {}

    // mínimo e máximo de cada um dos 32 ajustes (iguais aos da página Material)
    static final int[][] MM = {
            {0, 400}, {-50, 50}, {0, 100}, {0, 100}, {0, 100}, {0, 100}, {20, 300}, {0, 400}, {-50, 50},
            {0, 255}, {0, 800}, {0, 510}, {0, 2040}, {0, 300}, {0, 300}, {0, 400}, {0, 400}, {0, 200},
            {100, 500}, {0, 25}, {0, 200}, {0, 31}, {0, 31}, {0, 31}, {0, 252}, {0, 252}, {0, 252}, {0, 252},
            {0, 100}, {0, 1}, {0, 3}, {0, 1},
    };

    static Method mGet;
    static boolean tried;
    static int logs;
    static String lastLog;

    static void log(String s) {
        if (logs++ < 16) com.ilha.relogios.xp.XposedBridge.log("[Relógios HOS4] vidro (parâmetros do relógio): " + s);
    }

    /** Os 42 parâmetros que o relógio quer neste número (null se o relógio não tiver). */
    static float[] of(View tv) {
        try {
            if (mGet == null) {
                if (tried) return null;
                tried = true;
                mGet = tv.getClass().getMethod("getGlassData");
                mGet.setAccessible(true);
            }
            Object o = mGet.invoke(tv);
            if (o instanceof float[] && ((float[]) o).length >= 36) return (float[]) o;
        } catch (Throwable t) {
            log("sem getGlassData: " + t);
        }
        return null;
    }

    static int r(float x) { return Math.round(x); }

    /** Os 32 ajustes (unidades da página Material) a partir dos 42; px já na escala da tela. */
    static int[] values(float[] d, float px) {
        int[] v = new int[32];
        v[0] = r(d[5] * 100);
        v[1] = r(d[6] * 100);
        v[2] = r(d[4] * 100);
        v[3] = r(d[7] * 100);
        v[4] = r(d[15] * 100);
        v[5] = r(d[16] * 100);
        v[6] = r(d[17] * 100);
        v[7] = r(d[33] * 100);
        v[8] = r(d[34] * 100);
        v[9] = r(d[19] * px);
        v[10] = r(d[20] * 100);
        v[11] = r(d[21] * px);
        v[12] = r(d[22] * px);
        v[13] = r(d[23] * 100);
        v[14] = r(d[24] * 100);
        v[15] = r(d[28] * 100);
        v[16] = r(d[29] * 100);
        v[17] = r(d[30] * 100);
        v[18] = r(d[32] * 100);
        v[19] = r(d[10] * 100);
        v[20] = r(d[14] * 100);
        v[21] = r(d[11] * 31);
        v[22] = r(d[12] * 31);
        v[23] = r(d[13] * 31);
        v[24] = r(d[0] * 100);
        v[25] = r(d[1] * 100);
        v[26] = r(d[2] * 100);
        v[27] = r(d[3] * 100);
        v[28] = 0;
        v[29] = d[35] > 0.5f ? 1 : 0;
        float a = d[8], b = d[9];
        v[30] = a > b ? 3 : Math.abs(b - 0.8f) < 0.05f ? 1 : Math.abs(b - 0.9f) < 0.05f ? 2 : 0;
        v[31] = Math.abs(d[27]) < 0.01f ? 1 : 0;
        return v;
    }

    /** Ângulo da luz (graus) pela direção do relógio. */
    static int angle(float[] d) {
        if (Math.abs(d[25]) < 1e-4f && Math.abs(d[26]) < 1e-4f) return -1;
        int a = r((float) Math.toDegrees(Math.atan2(d[26], d[25])));
        return (a + 360) % 360;
    }

    private static int q8(int[] v, int i) {
        float t = (v[i] - MM[i][0]) / (float) (MM[i][1] - MM[i][0]);
        return Math.max(0, Math.min(255, Math.round(t * 255f)));
    }

    private static float pk(int[] v, int a, int b, int c) {
        return q8(v, a) * 65536f + q8(v, b) * 256f + q8(v, c);
    }

    private static int q6(int x) { return Math.max(0, Math.min(63, Math.round(x / 4f))); }

    static float[] lastIn, lastOut, lastBase;
    static float lastPx;

    /**
     * Configuração da lib (21 floats, como a das notificações) com o material do relógio. O que não é do
     * material (contorno etc.) vem da base.
     */
    static float[] cfg(float[] d, float[] base, float px) {
        if (lastOut != null && px == lastPx && base == lastBase && java.util.Arrays.equals(d, lastIn)) return lastOut;
        lastBase = base;
        int[] v = values(d, px);
        float[] cfg = base != null ? base.clone() : new float[21];
        if (cfg.length < 21) cfg = java.util.Arrays.copyOf(cfg, 21);
        cfg[1] = 1000f + q6(v[24]) * 262144f + q6(v[25]) * 4096f + q6(v[26]) * 64f + q6(v[27]);
        cfg[9] = Math.max(1, v[21] * 1024 + v[22] * 32 + v[23]);
        cfg[10] = pk(v, 0, 1, 2);
        cfg[11] = pk(v, 3, 4, 5);
        cfg[12] = pk(v, 6, 7, 8);
        cfg[13] = pk(v, 9, 10, 11);
        int keepTone = Math.round(cfg[16]) >> 7;   // tom (HOS) da base
        int us = 0;
        cfg[16] = keepTone * 128 + us * 16 + v[29] * 8 + Math.min(3, Math.max(0, v[30])) * 2 + v[31];
        cfg[17] = pk(v, 12, 13, 14);
        cfg[18] = pk(v, 15, 16, 17);
        cfg[19] = pk(v, 18, 19, 20);
        cfg[20] = 8010524f;
        lastIn = d.clone();
        lastPx = px;
        lastOut = cfg;
        String s = java.util.Arrays.toString(v) + " luz " + angle(d) + "°";
        if (!s.equals(lastLog)) {
            lastLog = s;
            log("42 do relógio " + java.util.Arrays.toString(java.util.Arrays.copyOf(d, 36)) + " → ajustes " + s);
        }
        return cfg;
    }
}
