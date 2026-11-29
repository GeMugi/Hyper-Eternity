package com.ilha.relogios;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.view.View;

/**
 * Vidro do relógio no jeito das notificações (lib v71+): no lugar do número desfocado, a distância real de
 * cada pixel até a borda do número. Com ela o shader faz a lente só na faixa da borda (o miolo fica plano)
 * e sem degraus: a distância vai em 16 bits (vermelho = pixels inteiros, azul = fração).
 * Calculada fora da linha principal, só quando a forma do número muda (uma vez por minuto).
 */
final class Dist {
    private Dist() {}

    static final class Job {
        String key;
        Bitmap bmp;        // pronto para desenhar
        boolean busy;
        String pending;
        final android.graphics.RectF bounds = new android.graphics.RectF();   // forma de quando a distância foi calculada
        android.graphics.RectF pendingBounds;
        float max;
    }

    static final java.util.WeakHashMap<View, Job> jobs = new java.util.WeakHashMap<>();
    static final Paint shape = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint atop = new Paint();
    static final Paint maskP = new Paint(Paint.ANTI_ALIAS_FLAG);
    static java.util.concurrent.ExecutorService exec;
    /** Maior distância até a borda dentro do número (meia largura do traço mais grosso): limite da lente. */
    static volatile float maxD;
    static int logs;

    static void log(String s) {
        if (logs++ < 8) com.ilha.relogios.xp.XposedBridge.log("[Relógios HOS4] vidro (distância da borda): " + s);
    }

    static boolean on() {
        return Native.on() && Native.ver >= 71;
    }

    static final android.graphics.RectF tmp = new android.graphics.RectF(), cur = new android.graphics.RectF();
    static final android.graphics.Matrix map = new android.graphics.Matrix();
    static final Paint nearest = new Paint();   // sem filtro: a distância vai codificada em 16 bits (R+B)

    /** Contorno do número no quadro atual (coordenadas da view), sem desenhar nada. */
    static void shapeBounds(View tv, float x, float y, int split, float colonA, android.graphics.RectF out) throws Exception {
        out.setEmpty();
        if (split <= 0 || colonA >= 1f) {
            ((Path) LiquidGlass.fPath.get(tv)).computeBounds(tmp, true);
            tmp.offset(x, y);
            out.union(tmp);
        } else {
            if (colonA > 0f) {
                ((Path) LiquidGlass.fColon.get(tv)).computeBounds(tmp, true);
                tmp.offset(x, y);
                out.union(tmp);
            }
            ((Path) LiquidGlass.fMinute.get(tv)).computeBounds(tmp, true);
            tmp.offset(x + LiquidGlass.fColonW.getFloat(tv), y);
            out.union(tmp);
        }
    }

    /**
     * true: o número foi desenhado (forma nítida + distância).
     * Desempenho: a forma só é desenhada na CPU quando muda (texto ou contorno), uma conta por vez
     * (a mais nova ganha; as do meio de uma animação são puladas). Enquanto a nova não fica pronta, a
     * distância anterior é esticada para o contorno atual: o material acompanha a animação.
     */
    static boolean draw(final View tv, Canvas c, float a, float x, float y, int split, float colonA) throws Exception {
        final int w = tv.getWidth(), h = tv.getHeight();
        boolean colon = colonA > 0f;
        shapeBounds(tv, x, y, split, colon ? 1f : 0f, cur);
        if (cur.isEmpty()) return false;
        Object txt = LiquidGlass.fText != null ? LiquidGlass.fText.get(tv) : null;
        String key = w + "x" + h + ":" + txt + ":" + split + (colon ? "c" : "") + ":" + Math.round(cur.left * 2) + "," + Math.round(cur.top * 2)
                + "," + Math.round(cur.right * 2) + "," + Math.round(cur.bottom * 2);
        Job j = jobs.get(tv);
        if (j == null) { j = new Job(); jobs.put(tv, j); }
        if (!key.equals(j.key) && !key.equals(j.pending) && !j.busy) {
            // máscara da forma (a mesma que o relógio desenharia), só agora que ela mudou
            Bitmap mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
            Canvas mc = new Canvas(mask);
            maskP.setColor(0xff000000);
            Relief.paths(tv, mc, maskP, 1f, x, y, split, colon ? 1f : 0f);
            j.pendingBounds = new android.graphics.RectF(cur);
            start(tv, j, key, mask);
        }
        if (j.bmp == null) return false;   // primeira vez: ainda calculando (desenha o relevo antigo um instante)
        shape.setColor(0xff000000);
        atop.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        int sc = c.saveLayer(0, 0, w, h, null);
        try {
            Relief.paths(tv, c, shape, a, x, y, split, colonA);
            int s2 = c.saveLayer(0, 0, w, h, atop);
            if (key.equals(j.key) || j.bounds.isEmpty() || j.bounds.equals(cur)) c.drawBitmap(j.bmp, 0, 0, null);
            else {
                map.setRectToRect(j.bounds, cur, android.graphics.Matrix.ScaleToFit.FILL);
                c.drawBitmap(j.bmp, map, nearest);
            }
            c.restoreToCount(s2);
        } finally {
            c.restoreToCount(sc);
        }
        return true;
    }

    /** Assinatura barata da forma: soma de uma grade de pontos da máscara. */
    static String sig(Bitmap m) {
        int w = m.getWidth(), h = m.getHeight();
        long s = 0;
        int sx = Math.max(1, w / 96), sy = Math.max(1, h / 64);
        for (int yy = sy / 2; yy < h; yy += sy)
            for (int xx = sx / 2; xx < w; xx += sx) s = s * 31 + ((m.getPixel(xx, yy) >>> 24) > 127 ? 1 : 0);
        return Long.toHexString(s);
    }

    static void start(final View tv, final Job j, final String key, final Bitmap mask) {
        j.pending = key;
        j.busy = true;
        if (exec == null) exec = java.util.concurrent.Executors.newSingleThreadExecutor();
        exec.execute(new Runnable() {
            public void run() {
                try {
                    long t0 = android.os.SystemClock.uptimeMillis();
                    final Bitmap out = compute(mask);
                    final float mxF = lastMax;
                    mask.recycle();
                    final long ms = android.os.SystemClock.uptimeMillis() - t0;
                    tv.post(new Runnable() {
                        public void run() {
                            j.busy = false;
                            if (!key.equals(j.pending)) { out.recycle(); tv.invalidate(); return; }
                            Bitmap old = j.bmp;
                            j.bmp = out;
                            j.key = key;
                            j.pending = null;
                            if (j.pendingBounds != null) j.bounds.set(j.pendingBounds);
                            j.max = mxF;
                            if (old != null && old != out) old.recycle();
                            maxD = mxF;
                            // a forma pode ter mudado de novo durante a conta: o próximo quadro pede a nova
                            log("distância calculada " + out.getWidth() + "x" + out.getHeight() + " em " + ms + "ms, traço até " + Math.round(mxF * 2) + "px de largura");
                            tv.invalidate();
                        }
                    });
                } catch (Throwable t) {
                    log("cálculo falhou: " + t);
                    tv.post(new Runnable() { public void run() { j.busy = false; j.pending = null; } });
                }
            }
        });
    }

    static volatile float lastMax;
    static final float INF = 1e20f;

    /** Distância euclidiana exata (Felzenszwalb) de cada pixel de dentro até o pixel de fora mais perto. */
    static Bitmap compute(Bitmap mask) {
        int w = mask.getWidth(), h = mask.getHeight();
        byte[] a = new byte[w * h];
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(a);
        mask.copyPixelsToBuffer(bb);
        float[] g = new float[w * h];
        for (int i = 0; i < a.length; i++) g[i] = (a[i] & 255) >= 128 ? INF : 0f;
        int n = Math.max(w, h);
        float[] f = new float[n], d = new float[n], z = new float[n + 1];
        int[] v = new int[n];
        // colunas
        for (int xx = 0; xx < w; xx++) {
            for (int yy = 0; yy < h; yy++) f[yy] = g[yy * w + xx];
            dt(f, h, d, v, z);
            for (int yy = 0; yy < h; yy++) g[yy * w + xx] = d[yy];
        }
        // linhas
        int[] px = new int[w * h];
        float mx = 0f;
        for (int yy = 0; yy < h; yy++) {
            System.arraycopy(g, yy * w, f, 0, w);
            dt(f, w, d, v, z);
            for (int xx = 0; xx < w; xx++) {
                int i = yy * w + xx;
                if ((a[i] & 255) < 128) { px[i] = 0xff000000; continue; }
                float dist = Math.max(0f, (float) Math.sqrt(d[xx]) - 0.5f);
                if (dist > mx && dist < 1000f) mx = dist;
                if (dist >= 255f) { px[i] = 0xffff00ff; continue; }
                int r = (int) dist;
                int b = Math.min(255, Math.round((dist - r) * 255f));
                px[i] = 0xff000000 | (r << 16) | b;
            }
        }
        lastMax = mx;
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    static void dt(float[] f, int n, float[] d, int[] v, float[] z) {
        int k = 0;
        v[0] = 0;
        z[0] = -INF;
        z[1] = INF;
        for (int q = 1; q < n; q++) {
            float s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * q - 2f * v[k]);
            while (s <= z[k]) {
                k--;
                s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * q - 2f * v[k]);
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = INF;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) k++;
            float dq = q - v[k];
            d[q] = dq * dq + f[v[k]];
        }
    }
}
