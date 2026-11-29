package com.ilha.relogios;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * Teste: vidro do relógio num shader só dele (efeito de fundo do Android 16, setBackdropRenderEffect).
 *
 * Uma vista "gêmea" fica no overlay do pai de cada número, com o mesmo lugar, tamanho e animação. O
 * sistema entrega ao nosso shader o que está atrás dela, ao vivo; a forma vem do mapa de relevo que a
 * extensão já gera (NormalMap). Como o shader é nosso e só o relógio usa, ele pode ter o material
 * inteiro (refração com índice, dispersão, reflexo, luz) sem pesar na central. O número original deixa
 * de ser desenhado enquanto a gêmea está ligada.
 *
 * Diagnóstico: um quadrado pequeno no overlay da raiz da janela, acima do relógio, mostra o fundo cru
 * (sem desfoque, com borda vermelha) — diz se o efeito de fundo enxerga o papel de parede ali.
 */
final class Twin {
    private Twin() {}

    static final String SRC =
            "uniform shader img;\n" +
            "uniform shader shape;\n" +
            "uniform shader wall;\n" +
            "uniform float2 origin;\n" +
            "uniform float refr;\n" +
            "uniform float light;\n" +
            "uniform float veil;\n" +
            "uniform float tintA;\n" +
            "uniform half3 tintC;\n" +
            "uniform float stroke;\n" +
            "uniform float alpha;\n" +
            "const float IOR = 1.5;\n" +
            "half lightCone(half3 n, half3 L, half k) {\n" +
            "  half d = dot(n, L);\n" +
            "  half f = clamp(1.0 - sqrt(max(1.0 - d, 0.0)) * k, 0.0, 1.0);\n" +
            "  return max(d, 0.0) * f;\n" +
            "}\n" +
            // o papel de parede fica em outra janela: o fundo é a nossa cópia dele, e o que a janela do
            // bloqueio tem atrás do número (cartões, widgets) entra por cima, ao vivo
            "half3 pick(float2 q) {\n" +
            "  half4 live = img.eval(q);\n" +
            "  half3 base = wall.eval(q + origin).rgb;\n" +
            "  half3 lc = live.rgb / max(live.a, 0.001);\n" +
            // se a janela vier preta e opaca em vez de transparente, o preto também conta como vazio
            "  half wt = live.a * smoothstep(0.015, 0.06, max(lc.r, max(lc.g, lc.b)));\n" +
            "  return mix(base, lc, wt);\n" +
            "}\n" +
            "half4 main(float2 p) {\n" +
            "  half4 k = shape.eval(p);\n" +
            "  float cov = float(k.a) * alpha;\n" +
            "  if (k.a < 0.004) return half4(0.0);\n" +
            "  k.rgb = k.rgb / k.a;\n" +
            "  float h = float(k.r);\n" +
            "  if (cov < 0.004) return half4(0.0);\n" +
            "  float w = clamp((h - 0.5) * 2.0, 0.0, 1.0);\n" +           // 0 na borda, 1 no miolo
            "  float omw = 1.0 - smoothstep(0.0, 1.0, w);\n" +
            // normal da superfície pela inclinação do relevo: suave no meio do traço, inclinada na borda
            "  float2 sv = float2(k.gb) * 2.0 - 1.0;\n" +
            "  float3 Nf = normalize(float3(sv * 3.0, 1.0));\n" +
            "  float nz = Nf.z;\n" +
            "  float2 n2 = length(sv) > 0.02 ? normalize(sv) : float2(0.0);\n" +
            "  half3 N = half3(Nf);\n" +
            // refração: o raio que desce entra no vidro e sai deslocado; cada cor com um índice
            "  float rt = refr * 2.0;\n" +
            "  half3 col;\n" +
            "  col.r = pick(p + float2(refract(half3(0, 0, -1), N, half(1.0 / (IOR - 0.03))).xy) * rt).r;\n" +
            "  col.g = pick(p + float2(refract(half3(0, 0, -1), N, half(1.0 / IOR)).xy) * rt).g;\n" +
            "  col.b = pick(p + float2(refract(half3(0, 0, -1), N, half(1.0 / (IOR + 0.04))).xy) * rt).b;\n" +
            // reflexo na rampa da borda
            "  if (omw > 0.02) {\n" +
            "    half3 refl = pick(p + n2 * (refr * 0.8 * omw));\n" +
            "    col = mix(col, refl, half((1.0 - nz) * 0.3));\n" +
            "  }\n" +
            // vivo: um pouco mais de saturação e brilho, como o vidro do HyperOS 4
            "  half lm = dot(col, half3(0.299, 0.587, 0.114));\n" +
            "  col = clamp(mix(half3(lm), col, 1.25) * 1.04 + 0.03, 0.0, 1.0);\n" +
            "  col = mix(col, tintC, half(tintA));\n" +
            // luz pela inclinação da borda: forte do lado de cima-esquerda, retorno fraco do lado oposto
            "  float tl = clamp(length(sv) * 1.7, 0.0, 1.0);\n" +
            "  float2 L2 = normalize(float2(-0.6, -0.8));\n" +
            "  float d1 = max(dot(n2, L2), 0.0), d2 = max(dot(n2, -L2), 0.0);\n" +
            "  half sp = half(pow(tl, 1.4) * (d1 * d1 * 1.1 + d2 * d2 * 0.45) * light);\n" +
            "  col = col + (half3(1.0) - col) * clamp(sp + half(veil), 0.0, 1.0);\n" +
            "  col = mix(col, half3(1.0), half(stroke * smoothstep(0.8, 1.0, tl) * 0.7));\n" +
            "  return half4(col * half(cov), half(cov));\n" +
            "}\n";

    static final String RAW =
            "uniform shader img;\n" +
            "uniform float2 size;\n" +
            "half4 main(float2 p) {\n" +
            "  float b = min(min(p.x, p.y), min(size.x - p.x, size.y - p.y));\n" +
            "  if (b < 3.0) return half4(1, 0, 0, 1);\n" +
            "  return half4(img.eval(p).rgb, 1.0);\n" +
            "}\n";

    static final int TAG_PRE = 0x7e1a7401;
    static Method set;
    static boolean failed;
    static int logs;
    static final WeakHashMap<View, Pane> twins = new WeakHashMap<>();
    static final WeakHashMap<View, View> squares = new WeakHashMap<>();

    static void log(String s) {
        if (logs++ < 16) com.ilha.relogios.xp.XposedBridge.log("[Relógios HOS4] vidro (gêmea): " + s);
    }

    /** A gêmea assume o número? (false: o número desenha do jeito normal) */
    static boolean on(View tv) {
        if (true) return false;   // teste pausado: a gêmea (efeito de fundo do Android 16) não entra nas versões
        if (failed || !Fx.glass() || Native.on()) return false;
        try {
            if (set == null) set = View.class.getMethod("setBackdropRenderEffect", RenderEffect.class);
            return true;
        } catch (Throwable t) {
            failed = true;
            log("sem efeito de fundo neste sistema: " + t);
            return false;
        }
    }

    static final class Pane extends View {
        final java.lang.ref.WeakReference<View> src;
        String key;
        ViewGroup owner;
        int lx = Integer.MIN_VALUE, ly;
        Pane(Context c, View tv) {
            super(c);
            src = new java.lang.ref.WeakReference<View>(tv);
        }
        @Override protected void onDraw(Canvas c) {}
    }

    /** No desenho do número (que não acontece mais): atualiza a gêmea. */
    static void sync(final View tv) {
        try {
            if (!(tv.getParent() instanceof ViewGroup)) return;
            ViewGroup par = (ViewGroup) tv.getParent();
            Pane pn = twins.get(tv);
            if (pn == null || pn.owner != par) {
                if (pn != null && pn.owner != null) try { pn.owner.getOverlay().remove(pn); } catch (Throwable ignored) {}
                pn = new Pane(tv.getContext(), tv);
                pn.owner = par;
                par.getOverlay().add(pn);
                twins.put(tv, pn);
                final Pane fp = pn;
                if (tv.getTag(TAG_PRE) == null) {
                    tv.setTag(TAG_PRE, Boolean.TRUE);
                    tv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                        public boolean onPreDraw() {
                            Pane q = twins.get(tv);
                            if (q != null) {
                                place(tv, q);
                                // o relógio andou sem se redesenhar (notificações empurrando, zoom do
                                // bloqueio): refaz a lente na posição nova no mesmo quadro
                                q.getLocationOnScreen(pre);
                                if (pre[0] != q.lx || pre[1] != q.ly) sync(tv);
                            }
                            return true;
                        }
                    });
                }
                log("gêmea criada no overlay de " + par.getClass().getName() + " (acelerado " + tv.isHardwareAccelerated() + ")");
            }
            place(tv, pn);
            NormalMap.St st = NormalMap.compute(tv);
            if (st == null || st.shader == null) {
                if (pn.key != null) { set.invoke(pn, (Object) null); pn.key = null; }
                return;
            }
            Matrix m = NormalMap.matrix(st, 0f, 0f);
            int[] own0 = Fx.rc();
            Shader ws = wallShader(tv, own0);
            if (ws == null) return;
            pn.getLocationOnScreen(loc);
            int[] own = Fx.rc();
            float dp = tv.getResources().getDisplayMetrics().density;
            float refr = own != null ? own[1] : 60f;
            float light = (own != null ? own[3] : 140) / 100f;
            float veil = (own != null ? own[4] : 4) / 100f;
            float tintA = (own != null ? own[5] : 0) / 100f;
            float stroke = (own != null ? own[9] : 25) / 100f;
            float blur = own != null && own[10] > 0 ? own[10] / 10f * dp : 3f * dp;
            String key = m.toShortString() + loc[0] + "," + loc[1] + "|" + wallKey + st.map + refr + light + veil + tintA + stroke + blur + st.alpha
                    + (own != null ? own[6] + "," + own[7] + "," + own[8] : "");
            if (key.equals(pn.key)) return;
            pn.key = key;
            android.graphics.BitmapShader bs = new android.graphics.BitmapShader(st.map, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            bs.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
            bs.setLocalMatrix(m);
            RuntimeShader s = new RuntimeShader(SRC);
            s.setInputShader("shape", bs);
            s.setInputShader("wall", ws);
            s.setFloatUniform("origin", loc[0], loc[1]);
            pn.lx = loc[0];
            pn.ly = loc[1];
            s.setFloatUniform("refr", refr);
            s.setFloatUniform("light", light);
            s.setFloatUniform("veil", veil);
            s.setFloatUniform("tintA", tintA);
            s.setFloatUniform("tintC", (own != null ? own[6] : 255) / 255f, (own != null ? own[7] : 255) / 255f, (own != null ? own[8] : 255) / 255f);
            s.setFloatUniform("stroke", stroke);
            s.setFloatUniform("alpha", Math.max(0f, Math.min(1f, st.alpha)));
            RenderEffect lens = RenderEffect.createRuntimeShaderEffect(s, "img");
            set.invoke(pn, RenderEffect.createChainEffect(lens, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)));
            pn.invalidate();
            if (logs < 6) log("vidro aplicado (" + tv.getWidth() + "x" + tv.getHeight() + ", refração " + refr + ", desfoque " + Math.round(blur) + "px)");
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            log("falhou: " + c);
        }
    }

    /** A gêmea copia lugar, tamanho e transformações do número. */
    static void place(View tv, View pn) {
        int l = tv.getLeft(), t = tv.getTop(), r = tv.getRight(), b = tv.getBottom();
        if (pn.getLeft() != l || pn.getTop() != t || pn.getRight() != r || pn.getBottom() != b) pn.layout(l, t, r, b);
        pn.setTranslationX(tv.getTranslationX());
        pn.setTranslationY(tv.getTranslationY());
        pn.setScaleX(tv.getScaleX());
        pn.setScaleY(tv.getScaleY());
        pn.setPivotX(tv.getPivotX());
        pn.setPivotY(tv.getPivotY());
        pn.setRotation(tv.getRotation());
        pn.setAlpha(tv.getAlpha());
        pn.setVisibility(tv.getVisibility());
    }

    /** Quadrado de diagnóstico: o fundo cru visto pelo efeito de fundo, acima do relógio. */
    static void square(View tv) {
        try {
            View root = tv.getRootView();
            if (root == null || squares.containsKey(root) || !(root instanceof ViewGroup)) return;
            final float dp = tv.getResources().getDisplayMetrics().density;
            final View sq = new View(tv.getContext());
            int[] at = new int[2];
            tv.getLocationInWindow(at);
            int sz = Math.round(90 * dp);
            int x = Math.max(0, at[0]), y = Math.max(0, at[1] - sz - Math.round(8 * dp));
            sq.layout(x, y, x + sz, y + sz);
            RuntimeShader s = new RuntimeShader(RAW);
            s.setFloatUniform("size", sz, sz);
            set.invoke(sq, RenderEffect.createRuntimeShaderEffect(s, "img"));
            ((ViewGroup) root).getOverlay().add(sq);
            squares.put(root, sq);
            log("quadrado de diagnóstico na raiz " + root.getClass().getName() + " em " + x + "," + y);
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            log("quadrado: " + c);
        }
    }

    static final int[] loc = new int[2], pre = new int[2];
    static Bitmap wallBmp, wallSoft;
    static Object wallSrc;
    static String wallKey = "";
    static boolean wallLoading, hmc, hmcChecked;

    /** Fundo: o papel de parede do bloqueio (ou a capa da música com o HMC tocando), já desfocado. */
    static Shader wallShader(View tv, int[] own) {
        final Context ctx = tv.getContext();
        if (!hmcChecked) {
            hmcChecked = true;
            try { ctx.getPackageManager().getPackageInfo("com.yzc26623.HyperMusicCoverEnhanced", 0); hmc = true; } catch (Throwable ignored) {}
            if (hmc) Art.start(ctx);
        }
        Bitmap src = null;
        if (hmc && Art.cover != null && Art.current != null) {
            try {
                android.media.session.PlaybackState ps = Art.current.getPlaybackState();
                if (ps != null && ps.getState() == android.media.session.PlaybackState.STATE_PLAYING) src = Art.cover;
            } catch (Throwable ignored) {}
        }
        if (src == null) {
            if (wallBmp == null) { loadWall(ctx); return null; }
            src = wallBmp;
        }
        float dp = tv.getResources().getDisplayMetrics().density;
        final int r = own != null && own[10] > 0 ? Math.max(1, Math.round(own[10] / 25f)) : 1;
        if (src != wallSrc || !wallKey.endsWith("r" + r)) {
            wallSrc = src;
            if (src.getWidth() <= 64) {
                wallSoft = src;   // capa: já vem pequena e desfocada
            } else {
                int w = src.getWidth(), h = src.getHeight();
                int[] px = new int[w * h];
                src.getPixels(px, 0, w, 0, 0, w, h);
                for (int i = 0; i < 2; i++) LiquidGlass.boxBlur(px, w, h, r);
                wallSoft = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            }
            wallKey = System.identityHashCode(src) + "r" + r;
        }
        int sw = tv.getResources().getDisplayMetrics().widthPixels, sh = tv.getResources().getDisplayMetrics().heightPixels;
        float sc = Math.max(sw / (float) wallSoft.getWidth(), sh / (float) wallSoft.getHeight());
        Matrix wm = new Matrix();
        wm.setScale(sc, sc);
        wm.postTranslate((sw - wallSoft.getWidth() * sc) / 2f, (sh - wallSoft.getHeight() * sc) / 2f);
        android.graphics.BitmapShader bs = new android.graphics.BitmapShader(wallSoft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        bs.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
        bs.setLocalMatrix(wm);
        return bs;
    }

    static void loadWall(final Context ctx) {
        if (wallLoading) return;
        wallLoading = true;
        new Thread(new Runnable() {
            public void run() {
                try {
                    android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(ctx);
                    android.graphics.drawable.Drawable d = null;
                    try { d = wm.getDrawable(android.app.WallpaperManager.FLAG_LOCK); } catch (Throwable ignored) {}
                    if (d == null) d = wm.getDrawable();
                    if (d == null) { log("papel de parede indisponível"); return; }
                    int sw = ctx.getResources().getDisplayMetrics().widthPixels / 3;
                    int dw = Math.max(1, d.getIntrinsicWidth()), dh = Math.max(1, d.getIntrinsicHeight());
                    float sc = sw / (float) dw;
                    Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(dw * sc)), Math.max(1, Math.round(dh * sc)), Bitmap.Config.ARGB_8888);
                    d.setBounds(0, 0, b.getWidth(), b.getHeight());
                    d.draw(new Canvas(b));
                    wallBmp = b;
                    log("papel de parede " + b.getWidth() + "x" + b.getHeight());
                    Fx.main.post(new Runnable() {
                        public void run() { for (View n : new java.util.ArrayList<View>(twins.keySet())) if (n != null) n.invalidate(); }
                    });
                    if (!wallWatch) {
                        wallWatch = true;
                        wm.addOnColorsChangedListener(new android.app.WallpaperManager.OnColorsChangedListener() {
                            public void onColorsChanged(android.app.WallpaperColors c, int which) {
                                wallBmp = null;
                                wallLoading = false;
                            }
                        }, Fx.main);
                    }
                } catch (Throwable t) {
                    log("papel de parede: " + t);
                    wallLoading = false;
                }
            }
        }, "relogios-gemea").start();
    }

    static boolean wallWatch;

    static void offAll() {
        for (java.util.Map.Entry<View, Pane> e : new java.util.ArrayList<java.util.Map.Entry<View, Pane>>(twins.entrySet())) {
            try {
                if (e.getKey() != null && e.getKey().getParent() instanceof ViewGroup)
                    ((ViewGroup) e.getKey().getParent()).getOverlay().remove(e.getValue());
                if (e.getKey() != null) e.getKey().invalidate();
            } catch (Throwable ignored) {}
        }
        twins.clear();
        for (java.util.Map.Entry<View, View> e : new java.util.ArrayList<java.util.Map.Entry<View, View>>(squares.entrySet())) {
            try { ((ViewGroup) e.getKey()).getOverlay().remove(e.getValue()); } catch (Throwable ignored) {}
        }
        squares.clear();
    }
}
