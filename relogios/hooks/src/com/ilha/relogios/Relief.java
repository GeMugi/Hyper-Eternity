package com.ilha.relogios;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.view.View;

/**
 * Número desenhado como relevo para o vidro da lib (módulo v64+), do jeito que o HyperOS 4 faz:
 * a altura do vidro é o próprio número desfocado. O alfa continua sendo o número nítido (a forma);
 * a cor guarda o número desfocado na largura da lente. O shader do relógio só lê a inclinação desse
 * relevo — liso por natureza, sem as emendas no meio do traço que a busca da borda por raios deixava.
 *
 * Tudo na placa de vídeo, a cada quadro: acompanha qualquer animação do relógio.
 */
final class Relief {
    private Relief() {}

    static final Paint shape = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint soft = new Paint(Paint.ANTI_ALIAS_FLAG);
    static float lastR = -1f;
    static final Paint atop = new Paint();
    static final java.util.WeakHashMap<View, RenderNode> nodes = new java.util.WeakHashMap<>();
    static final java.util.WeakHashMap<View, RenderNode> nodes2 = new java.util.WeakHashMap<>();
    static final Paint plus = new Paint();
    static final android.graphics.RectF bb = new android.graphics.RectF();
    static final java.util.WeakHashMap<View, Float> radii = new java.util.WeakHashMap<>();
    static boolean failed;
    static int logs, drawLogs;

    static void log(String s) {
        if (logs++ < 6) com.ilha.relogios.xp.XposedBridge.log("[Relógios HOS4] vidro (relevo da lib): " + s);
    }

    /** true: o número já foi desenhado como relevo (o relógio não desenha o dele). */
    static boolean draw(View tv, Canvas c) {
        if (failed || !c.isHardwareAccelerated()) return false;
        try {
            if (!LiquidGlass.init(tv.getClass())) return false;
            if (LiquidGlass.fInfo != null) {
                Object info = LiquidGlass.fInfo.get(tv);
                if (info != null && ((Boolean) LiquidGlass.mIsAod.invoke(null, LiquidGlass.mDisplay.invoke(info))).booleanValue()) return false;
            }
            if (LiquidGlass.mHandle != null) LiquidGlass.mHandle.invoke(tv);   // contorno do quadro atual
            int w = tv.getWidth(), h = tv.getHeight();
            if (w <= 0 || h <= 0) return false;
            float a = Math.max(0f, Math.min(1f, LiquidGlass.fAlpha.getFloat(tv)));
            float x = LiquidGlass.fX.getFloat(tv), y = LiquidGlass.fY.getFloat(tv);
            int split = LiquidGlass.fSplit.getInt(tv);
            float colonA = LiquidGlass.fColonA.getFloat(tv);
            Path mp = split <= 0 || colonA >= 1f ? (Path) LiquidGlass.fPath.get(tv) : (Path) LiquidGlass.fMinute.get(tv);
            mp.computeBounds(bb, true);
            if (bb.height() > 4f) Fx.autoEdge = Math.min(120f, bb.height() * 0.07f);
            // lib v71+: distância real da borda (lente só na borda, sem degraus)
            if (Dist.on()) {
                try {
                    if (Dist.draw(tv, c, a, x, y, split, colonA)) {
                        if (drawLogs++ == 0) log("número desenhado com a distância da borda");
                        return true;
                    }
                } catch (Throwable t) {
                    Dist.log("falhou, volta ao relevo: " + t);
                }
            }
            float r = Math.max(2f, Fx.edgePx * 0.9f);
            // o número desfocado na placa de vídeo (RenderNode + desfoque do Android): a altura do vidro
            RenderNode n = nodes.get(tv);
            if (n == null) { n = new RenderNode("relogios-relevo"); nodes.put(tv, n); }
            Float pr = radii.get(tv);
            if (pr == null || pr.floatValue() != r) {
                radii.put(tv, r);
                n.setRenderEffect(RenderEffect.createBlurEffect(r * 0.6f, r * 0.6f, Shader.TileMode.DECAL));
                if (r != lastR) { lastR = r; log("relevo com " + Math.round(r) + "px (placa de vídeo)"); }
            }
            n.setPosition(0, 0, w, h);
            // vermelho = altura do vidro (desfoque na largura da lente); verde = perto da borda (desfoque
            // pequeno, igual em qualquer espessura de traço: o contorno não depende da fonte)
            soft.setColor(0xffff0000);
            RecordingCanvas rc = n.beginRecording(w, h);
            try {
                paths(tv, rc, soft, a, x, y, split, colonA);
            } finally {
                n.endRecording();
            }
            RenderNode n2 = nodes2.get(tv);
            if (n2 == null) {
                n2 = new RenderNode("relogios-borda");
                n2.setRenderEffect(RenderEffect.createBlurEffect(3f, 3f, Shader.TileMode.DECAL));
                nodes2.put(tv, n2);
            }
            n2.setPosition(0, 0, w, h);
            soft.setColor(0xff00ff00);
            rc = n2.beginRecording(w, h);
            try {
                paths(tv, rc, soft, a, x, y, split, colonA);
            } finally {
                n2.endRecording();
            }
            shape.setColor(0xff000000);
            atop.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
            plus.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            int sc = c.saveLayer(0, 0, w, h, null);
            try {
                // 1) a forma nítida (preta): define o alfa
                paths(tv, c, shape, a, x, y, split, colonA);
                // 2) os dois desfoques somados, só por cima da forma
                int s2 = c.saveLayer(0, 0, w, h, atop);
                c.drawRenderNode(n);
                int s3 = c.saveLayer(0, 0, w, h, plus);
                c.drawRenderNode(n2);
                c.restoreToCount(s3);
                c.restoreToCount(s2);
            } finally {
                c.restoreToCount(sc);
            }
            if (drawLogs++ == 0) log("número desenhado como relevo");
            return true;
        } catch (Throwable t) {
            failed = true;
            log("falhou, volta ao desenho normal: " + t);
            return false;
        }
    }

    static void paths(View tv, Canvas c, Paint p, float a, float x, float y, int split, float colonA) throws Exception {
        int sv = c.save();
        c.translate(x, y);
        if (split <= 0 || colonA >= 1f) {
            p.setAlpha(Math.round(255 * a));
            c.drawPath((Path) LiquidGlass.fPath.get(tv), p);
        } else {
            if (colonA > 0f) {
                p.setAlpha(Math.round(255 * a * colonA));
                c.drawPath((Path) LiquidGlass.fColon.get(tv), p);
            }
            c.translate(LiquidGlass.fColonW.getFloat(tv), 0f);
            p.setAlpha(Math.round(255 * a));
            c.drawPath((Path) LiquidGlass.fMinute.get(tv), p);
        }
        c.restoreToCount(sv);
    }
}
