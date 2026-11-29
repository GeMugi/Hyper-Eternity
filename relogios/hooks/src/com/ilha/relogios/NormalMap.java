package com.ilha.relogios;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import java.util.WeakHashMap;

/**
 * Relevo do número para o vidro da lib (modo 250 do módulo do vidro v54+).
 *
 * O shader do sistema compila tudo de uma vez para cada uso do desfoque com mistura (bloqueio,
 * central, cartões…): procurar a borda do número lá dentro (dezenas de leituras) deixava o
 * compilador da GPU travado ao abrir a central. Aqui a borda é calculada uma vez, no processador,
 * quando o número muda: o número passa a ser desenhado com um mapa de relevo no lugar da cor —
 * vermelho = altura (0,5 na borda, 1 no miolo), verde/azul = direção da borda. O shader só lê o
 * próprio pixel. Durante as animações o mapa anterior é esticado até o tamanho novo (o contorno
 * continua exato, porque o número é desenhado do jeito dele) e um mapa novo é feito em seguida.
 */
final class NormalMap {
    private NormalMap() {}

    static final class St {
        String key;
        Bitmap map;
        BitmapShader shader;
        RectF at;          // onde o número estava (coordenadas do TimeView) quando o mapa foi feito
        float ms;
        int want;
        RectF cur;         // onde o número está agora (coordenadas do TimeView)
        float x, y;        // deslocamento do canvas do número
        float alpha = 1f;
    }

    static final WeakHashMap<View, St> states = new WeakHashMap<>();
    static final java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
    static final Matrix m = new Matrix();
    static int logs;

    static void log(String s) {
        if (logs++ < 8) com.ilha.relogios.xp.XposedBridge.log("[Relógios HOS4] vidro (relevo): " + s);
    }

    /** Antes do desenho do número: a tinta do número passa a ser o mapa de relevo. */
    static void apply(final View tv) {
        St st = compute(tv);
        if (st == null || st.shader == null) return;
        try {
            Paint p = (Paint) Fx.fPaint.get(tv);
            if (p == null) return;
            matrix(st, -st.x, -st.y);
            st.shader.setLocalMatrix(m);
            p.setShader(st.shader);
            tv.setTag(Fx.TAG_SHADED, Boolean.TRUE);
        } catch (Throwable t) {
            log("falhou: " + t);
        }
    }

    /** Mapa (feito em "at", reduzido por ms) -> número agora em "cur", com o canvas deslocado em (dx, dy). */
    static Matrix matrix(St st, float dx, float dy) {
        float kx = st.cur.width() / st.at.width(), ky = st.cur.height() / st.at.height();
        m.reset();
        m.setScale(1f / st.ms, 1f / st.ms);
        m.postTranslate(-st.at.left, -st.at.top);
        m.postScale(kx, ky);
        m.postTranslate(st.cur.left + dx, st.cur.top + dy);
        return m;
    }

    /** Refaz o contorno do quadro atual e garante um mapa de relevo para ele (pronto ou a caminho). */
    static St compute(final View tv) {
        try {
            if (!LiquidGlass.init(tv.getClass())) return null;
            if (LiquidGlass.mHandle != null) LiquidGlass.mHandle.invoke(tv);   // contorno do quadro atual
            final int w = tv.getWidth(), h = tv.getHeight();
            if (w <= 0 || h <= 0) return null;
            float x = LiquidGlass.fX.getFloat(tv), y = LiquidGlass.fY.getFloat(tv);
            int split = LiquidGlass.fSplit.getInt(tv);
            float colonA = LiquidGlass.fColonA.getFloat(tv), colonW = LiquidGlass.fColonW.getFloat(tv);
            boolean sp = split > 0 && colonA < 1f;
            // onde o número está agora (coordenadas do TimeView)
            final RectF cur = new RectF();
            if (!sp) {
                ((Path) LiquidGlass.fPath.get(tv)).computeBounds(cur, true);
                cur.offset(x, y);
            } else {
                ((Path) LiquidGlass.fMinute.get(tv)).computeBounds(cur, true);
                cur.offset(x + colonW, y);
                RectF c = new RectF();
                ((Path) LiquidGlass.fColon.get(tv)).computeBounds(c, true);
                c.offset(x, y);
                if (!c.isEmpty()) cur.union(c);
            }
            if (cur.width() < 2f || cur.height() < 2f) return null;
            St s = states.get(tv);
            if (s == null) states.put(tv, s = new St());
            final St st = s;
            Object text = LiquidGlass.fText == null ? null : LiquidGlass.fText.get(tv);
            float dp0 = tv.getResources().getDisplayMetrics().density;
            final float depth = Fx.bevel > 0f
                    ? Math.max(6f * dp0, Math.min(cur.height() * 0.2f, Fx.bevel))
                    : Math.max(5f * dp0, Math.min(14f * dp0, cur.height() * 0.045f));
            String key = Math.round(depth) + "|" + text + "|" + w + "x" + h + "|" + sp + "|" + Math.round(cur.width() / Math.max(1f, cur.height()) * 100f);
            boolean stale = st.map == null || !key.equals(st.key) || Math.abs(cur.height() - st.at.height()) > st.at.height() * 0.04f;
            if (stale) {
                st.key = key;
                final int ticket = ++st.want;
                final Path a = sp ? new Path((Path) LiquidGlass.fColon.get(tv)) : null;
                final Path b = new Path(sp ? (Path) LiquidGlass.fMinute.get(tv) : (Path) LiquidGlass.fPath.get(tv));
                final float fx = x, fy = y, fcw = sp ? colonW : 0f;
                final float dp = tv.getResources().getDisplayMetrics().density;
                Runnable make = new Runnable() {
                    public void run() {
                        try {
                            final Object[] r = make(w, h, a, b, fx, fy, fcw, cur, depth);
                            Fx.main.post(new Runnable() {
                                public void run() {
                                    if (ticket != st.want) return;
                                    st.map = (Bitmap) r[0];
                                    BitmapShader bs = new BitmapShader(st.map, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                                    bs.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                                    st.shader = bs;
                                    st.ms = (Float) r[1];
                                    st.at = new RectF(cur);
                                    if (logs < 3) log("relevo pronto (" + ((Bitmap) r[0]).getWidth() + "x" + ((Bitmap) r[0]).getHeight() + ")");
                                    tv.invalidate();
                                }
                            });
                        } catch (Throwable t) {
                            log("relevo: " + t);
                        }
                    }
                };
                if (st.map == null) make.run();
                else {
                    Fx.main.removeCallbacksAndMessages(st);
                    final Runnable mk = make;
                    Fx.main.postAtTime(new Runnable() {
                        public void run() { if (ticket == st.want) worker.execute(mk); }
                    }, st, android.os.SystemClock.uptimeMillis() + 120);
                }
            }
            st.cur = cur;
            st.x = x;
            st.y = y;
            st.alpha = LiquidGlass.fAlpha.getFloat(tv) * (sp ? 1f : 1f);
            return st;
        } catch (Throwable t) {
            log("falhou: " + t);
            return null;
        }
    }

    /** Mapa: R = altura (cobertura desfocada), G/B = direção da borda (para fora), A = cobertura nítida. */
    static Object[] make(int w, int h, Path colon, Path main, float x, float y, float colonW, RectF at, float depth) {
        float ms = 0.5f;
        int mw = Math.max(1, Math.round(w * ms)), mh = Math.max(1, Math.round(h * ms));
        Bitmap a = Bitmap.createBitmap(mw, mh, Bitmap.Config.ALPHA_8);
        Canvas c = new Canvas(a);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xffffffff);
        c.scale(ms, ms);
        c.translate(x, y);
        if (colon != null) c.drawPath(colon, p);
        c.translate(colonW, 0f);
        c.drawPath(main, p);
        int n = mw * mh, rb = a.getRowBytes();
        byte[] raw = new byte[rb * mh];
        a.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(raw));
        int[] hgt = new int[n], cov = new int[n];
        for (int yy = 0; yy < mh; yy++) for (int xx = 0; xx < mw; xx++) cov[yy * mw + xx] = hgt[yy * mw + xx] = raw[yy * rb + xx] & 255;
        // largura do chanfro: o ajuste "espessura" (antes fixa em ~4% da altura, fina demais para a
        // refração aparecer sobre um fundo já desfocado)
        int r = Math.max(1, Math.round(depth * ms / 1.7f));
        int[] tmp = new int[n];
        for (int k = 0; k < 3; k++) {
            blur1(hgt, tmp, mw, mh, r, true);
            blur1(tmp, hgt, mw, mh, r, false);
        }
        // inclinação de verdade (sem normalizar): no meio do traço ela vai a zero aos poucos, em vez de
        // virar de lado de uma vez — era isso que fazia a "linha" no meio de cada número
        float[] gxs = new float[n], gys = new float[n];
        float mx = 1f;
        for (int yy = 0; yy < mh; yy++) {
            for (int xx = 0; xx < mw; xx++) {
                int i = yy * mw + xx;
                int l = hgt[yy * mw + Math.max(0, xx - 1)], rr = hgt[yy * mw + Math.min(mw - 1, xx + 1)];
                int u = hgt[Math.max(0, yy - 1) * mw + xx], d = hgt[Math.min(mh - 1, yy + 1) * mw + xx];
                gxs[i] = l - rr;            // aponta para fora (onde a altura cai)
                gys[i] = u - d;
                if (cov[i] > 0) mx = Math.max(mx, (float) Math.sqrt(gxs[i] * gxs[i] + gys[i] * gys[i]));
            }
        }
        // escala pela inclinação máxima de uma borda reta depois do desfoque (não pelo máximo da imagem,
        // que um ponto isolado distorcia)
        float k = 127f / Math.max(1f, Math.min(mx, 2f * 255f * 0.75f / (2 * r + 1)));
        int[] px = new int[n];
        for (int i = 0; i < n; i++) {
            int nx = Math.max(0, Math.min(255, Math.round(gxs[i] * k + 128f)));
            int ny = Math.max(0, Math.min(255, Math.round(gys[i] * k + 128f)));
            // alfa = cobertura nítida do número (a gêmea usa como forma; o modo 250 divide por ela)
            px[i] = (Math.max(1, cov[i]) << 24) | (hgt[i] << 16) | (nx << 8) | ny;
        }
        return new Object[]{Bitmap.createBitmap(px, mw, mh, Bitmap.Config.ARGB_8888), ms};
    }

    static void blur1(int[] in, int[] out, int w, int h, int r, boolean horiz) {
        int n = horiz ? w : h, lines = horiz ? h : w, div = 2 * r + 1;
        for (int l = 0; l < lines; l++) {
            int sum = 0;
            for (int i = -r; i <= r; i++) sum += in[ix(Math.min(n - 1, Math.max(0, i)), l, w, horiz)];
            for (int i = 0; i < n; i++) {
                out[ix(i, l, w, horiz)] = sum / div;
                sum += in[ix(Math.min(n - 1, i + r + 1), l, w, horiz)] - in[ix(Math.max(0, i - r), l, w, horiz)];
            }
        }
    }

    static int ix(int i, int l, int w, boolean horiz) {
        return horiz ? l * w + i : i * w + l;
    }
}
