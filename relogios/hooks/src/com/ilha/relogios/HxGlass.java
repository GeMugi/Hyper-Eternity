package com.ilha.relogios;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.view.View;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.WeakHashMap;

/**
 * Vidro do relógio com o material das notificações, pelo mesmo caminho do vidro dos cartões: um efeito
 * no "fundo" do nó de desenho do número (RenderNode.setBackdropRenderEffect, Android 16), que recebe ao
 * vivo o que está de fato atrás (papel de parede, HMC, tudo) e passa pelo shader do vidro.
 *
 * A única diferença para um cartão é a forma: no lugar do retângulo arredondado, a distância de cada
 * pixel até a borda do número (calculada do contorno, como o SDF do HOS4), numa textura de ponto
 * flutuante filtrada — sem degraus nem linhas dentro do traço. A conta da cor é a mesma dos cartões,
 * com os ajustes da página Material › Relógio.
 */
final class HxGlass {
    private HxGlass() {}

    static final String SRC =
            "uniform shader refractTex;\n" +
            "uniform shader sdf;\n" +
            "uniform float4 uClamp; uniform float uAlpha;\n" +
            "uniform float E; uniform float P; uniform float th; uniform float io;\n" +
            "uniform float ro; uniform float rl; uniform float rs;\n" +
            "uniform float li; uniform float lo; uniform float AR; uniform float AN; uniform float lz;\n" +
            "uniform float sat; uniform float br; uniform float la; uniform float4 lv;\n" +
            "uniform float dk; uniform float D0; uniform float D1; uniform float cw; uniform float mx;\n" +
            "uniform float cp; uniform float bs; uniform float bb; uniform float bn;\n" +
            "uniform float ib; uniform float ta; uniform float3 tc; uniform float us; uniform float tw;\n" +
            "uniform float veil; uniform float vt; uniform float OA; uniform float sw;\n" +
            "half lu(half3 c){return dot(c,half3(0.2126,0.7152,0.0722));}\n" +
            "half4 B(float2 q){return refractTex.eval(clamp(q,uClamp.xy,uClamp.zw));}\n" +
            "float DD(float2 p){half4 q=sdf.eval(p);return q.a>0.004?float(q.r/q.a)*256.0:0.0;}\n" +
            "float cw2(float x){if(x>=0.999)return 1.0;float t=mix(0.5,1.0,sqrt(clamp(x,0.0,1.0)));t=t*t*t*(t*(t*6.0-15.0)+10.0);t=(t-0.5)*2.0;return 1.0-pow(1.0-t,P);}\n" +
            "float SQ(float dc){return dc>=E?-E:-cw2(dc/E)*E;}\n" +
            "half4 hv4(half4 c,half l){half v=lu(c.rgb);half w=smoothstep(0.0,0.5,v);half k=mix(1.0-v,v,w);half g=1.0+smoothstep(0.0,1.0,l)*mix(0.75,0.4,w);return half4((c.rgb+k)*g-k,c.a);}\n" +
            "half4 dkn(half4 c){c.rgb=mix(c.rgb,half3(0.0787,0.0285,0.0928),half(dk)*smoothstep(half(D0),half(D1),lu(c.rgb)));return c;}\n" +
            "half4 tx(float2 u){return dkn(B(u));}\n" +
            "float lt2(float3 n,float3 d,float i){float x=clamp(dot(n,d),-1.0,1.0);return max(x,0.0)*max(i*(1.0-acos(x)/AR),0.0);}\n" +
            "half4 main(float2 xy){\n" +
            "  half4 sv=sdf.eval(xy);\n" +
            "  float cov=float(sv.a)*uAlpha;\n" +
            "  if(cov<0.003)return half4(0.0);\n" +
            "  float dc=float(sv.r/max(sv.a,0.004))*256.0;\n" +
            "  half4 bg=B(xy);\n" +
            "  float d=SQ(dc);float w=-d/E;\n" +
            "  float3 n=float3(0.0,0.0,1.0);\n" +
            "  if(w<0.999){float2 gs=float2(0.0);\n" +
            "    for(int j=0;j<2;j++){float s=j==0?1.0:3.0;\n" +
            "      float hl=DD(xy-float2(s,0.0));float hr=DD(xy+float2(s,0.0));float hu=DD(xy-float2(0.0,s));float hd=DD(xy+float2(0.0,s));\n" +
            "      gs+=float2(SQ(hr)-SQ(hl),SQ(hd)-SQ(hu))/(2.0*s);}\n" +
            "    n=normalize(float3(gs*0.5,1.0));}\n" +
            "  float z=w;\n" +
            "  float3 rd=refract(float3(0.0,0.0,-1.0),n,1.0/io);half4 rf=tx(xy+rd.xy*mix((th-E)*2.0,th*2.0,w));\n" +
            "  float3 rr=reflect(float3(0.0,0.0,-1.0),n);half4 rx=z>0.999?half4(0.0):tx(xy+rr.xy*mix(0.0,ro,1.0-w));\n" +
            "  half4 c=mix(rf,rx,half(clamp((1.0-z)*rs,0.0,1.0)));\n" +
            "  c.rgb=c.rgb+rx.rgb*half((1.0-w)*rl)*mix(0.3,1.0,smoothstep(0.2,1.0,distance(half3(1.0),c.rgb)));\n" +
            "  half l=clamp(lu(c.rgb),0.0,1.0);half aj=half(clamp(((lv.x*l+lv.y)*l+lv.z)*l+lv.w,0.0,1.0));\n" +
            "  c.rgb=mix(c.rgb,c.rgb*(aj/max(l,0.01)*smoothstep(0.0,0.1,l)),half(la));\n" +
            "  l=lu(c.rgb);c.rgb=mix(half3(l),c.rgb,half(sat))+half(br);\n" +
            "  float qr=90.0;\n" +
            "  half4 b=(w>0.999?rf:tx(xy))+tx(xy+float2(qr,qr*0.5))+tx(xy-float2(qr,qr*0.5))+tx(xy+float2(-qr*0.5,qr))+tx(xy+float2(qr*0.5,-qr));b*=0.2;\n" +
            "  l=lu(b.rgb);b.rgb=mix(half3(l),b.rgb,half(bs))+half(bb);b.rgb=mix(b.rgb,half3(1.0),half(cw));\n" +
            "  half bl=clamp(lu(b.rgb),0.0,1.0);half tb=pow(bl,half(max(bn,0.5)))-0.5;half cr=0.8*mix(bl,1.0,1.587*tb*tb*tb+0.5);\n" +
            "  half3 gr=mix(half3(1.0),b.rgb,cr);half mg=(gr.r+gr.g+gr.b)/3.0;gr=mix(half3(mg),gr,smoothstep(0.0,0.4,distance(b.rgb,half3(mg))));gr=mix(gr,half3(tc),half(ta));\n" +
            "  c.rgb*=gr;c.rgb=mix(c.rgb,gr,half(mx)*cr);\n" +
            "  c.rgb+=half(ib*0.3);\n" +
            "  float2 L=float2(cos(AN),sin(AN));\n" +
            "  if(w<0.999){float3 ln=float3(n.x,-n.y,n.z);float3 dr=float3(L*(lz>0.5?0.85:0.72),lz>0.5?0.0:-0.8);\n" +
            "    half lp=half((lt2(ln,dr,li)+lt2(ln,dr*float3(-1.0,-1.0,1.0),lo))*2.0)*lu(c.rgb)*mix(0.5,1.0,smoothstep(0.2,1.0,distance(half3(1.0),c.rgb)));c=hv4(c,lp);}\n" +
            "  c=pow(max(c,half4(0.0)),half4(half(cp)));c.rgb=mix(clamp(c.rgb,0.0,1.0),half3(tc),half(us));\n" +
            "  half lc=lu(c.rgb);c.rgb=mix(c.rgb,half3(lc*0.6+0.2),half(tw))*half(1.0-0.42*tw);\n" +
            "  c.rgb=mix(c.rgb,half3(half(vt)),half(veil));\n" +
            "  float fa=smoothstep(0.0,-min(E,25.0*(1.0-us*0.5)),-w*E);\n" +
            "  float2 Ld=float2(L.x,-L.y);\n" +
            "  half kr=half(OA*(1.0-smoothstep(0.0,sw+0.5,dc))*(0.45+0.55*abs(dot(normalize(n.xy+float2(1e-5)),Ld))));\n" +
            "  half3 o=mix(bg.rgb,clamp(c.rgb,0.0,1.0),half(fa));\n" +
            "  o=o*(1.0-kr)+kr;\n" +
            "  return half4(clamp(o,0.0,1.0)*half(cov),half(cov));\n" +
            "}\n";

    static final class Job {
        String key, pending;
        Bitmap bmp;
        BitmapShader sh;
        float maxD;
        RuntimeShader rs;
        String bdKey;
        boolean bdOn;
    }

    static final WeakHashMap<View, Job> jobs = new WeakHashMap<>();
    static final Paint shape = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint maskP = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint glass = new Paint();
    static final Matrix g = new Matrix(), inv = new Matrix();
    static final float[] mv = new float[9];
    static java.util.concurrent.ExecutorService exec;
    /** Desligado: o relógio voltou para o vidro da lib (modo 250 com o material dos cartões). */
    static final boolean ENABLED = false;
    static boolean failed;
    static int logs, drawLogs;
    static String lastSig;

    static void log(String s) {
        if (logs++ < 14) com.ilha.relogios.xp.XposedBridge.log("[Relógios HOS4] vidro HOS4 (extensão): " + s);
    }

    /** Disponível: Android 13+ (shader em tempo de execução) e não falhou antes. */
    static boolean on() {
        return ENABLED && !failed && android.os.Build.VERSION.SDK_INT >= 33;
    }

    /** true: o número foi desenhado como vidro (o relógio não desenha o dele). */
    /** Vidro ligado num número: o efeito "do que está atrás" no nó de desenho da view (Android 16). */
    static java.lang.reflect.Field fNode;
    static java.lang.reflect.Method mBackdrop;
    static boolean apiChecked, apiOk;

    static boolean api() {
        if (!apiChecked) {
            apiChecked = true;
            try {
                fNode = View.class.getDeclaredField("mRenderNode");
                fNode.setAccessible(true);
                mBackdrop = android.graphics.RenderNode.class.getMethod("setBackdropRenderEffect", android.graphics.RenderEffect.class);
                apiOk = true;
                log("efeito de fundo do Android disponível");
            } catch (Throwable t) {
                log("sem o efeito de fundo do Android: " + t);
            }
        }
        return apiOk;
    }

    static boolean setBackdrop(View v, android.graphics.RenderEffect e) {
        try {
            Object n = fNode.get(v);
            if (n == null) return false;
            mBackdrop.invoke(n, e);
            return true;
        } catch (Throwable t) {
            log("efeito de fundo: " + t);
            return false;
        }
    }

    static void off(View v) {
        Job j = jobs.get(v);
        if (j == null || !j.bdOn) return;
        setBackdrop(v, null);
        j.bdOn = false;
        j.bdKey = null;
        v.invalidate();
    }

    static void offAll() {
        for (View v : new java.util.ArrayList<View>(jobs.keySet())) if (v != null) off(v);
    }

    static final Paint dot = new Paint();

    /** true: o número foi desenhado como vidro (o relógio não desenha o dele). */
    static boolean draw(View tv, Canvas c) {
        if (!on() || !c.isHardwareAccelerated() || !api()) return false;
        try {
            if (!LiquidGlass.init(tv.getClass())) return false;
            if (LiquidGlass.fInfo != null) {
                Object info = LiquidGlass.fInfo.get(tv);
                if (info != null && ((Boolean) LiquidGlass.mIsAod.invoke(null, LiquidGlass.mDisplay.invoke(info))).booleanValue()) { off(tv); return false; }
            }
            if (LiquidGlass.mHandle != null) LiquidGlass.mHandle.invoke(tv);   // contorno do quadro atual
            final int w = tv.getWidth(), h = tv.getHeight();
            if (w <= 0 || h <= 0) return false;
            float a = Math.max(0f, Math.min(1f, LiquidGlass.fAlpha.getFloat(tv)));
            float x = LiquidGlass.fX.getFloat(tv), y = LiquidGlass.fY.getFloat(tv);
            int split = LiquidGlass.fSplit.getInt(tv);
            float colonA = LiquidGlass.fColonA.getFloat(tv);

            // forma (máscara) do quadro atual: a distância só é recalculada quando ela muda
            Bitmap mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
            Canvas mc = new Canvas(mask);
            maskP.setColor(0xff000000);
            Relief.paths(tv, mc, maskP, 1f, x, y, split, colonA > 0.5f ? 1f : 0f);
            String key = w + "x" + h + ":" + Dist.sig(mask);
            Job j = jobs.get(tv);
            if (j == null) { j = new Job(); jobs.put(tv, j); }
            if (!key.equals(j.key) && !key.equals(j.pending)) start(tv, j, key, mask);
            else mask.recycle();
            if (j.sh == null) return false;

            if (j.rs == null) {
                j.rs = new RuntimeShader(SRC);
                log("shader pronto");
            }
            int[] own = Fx.rc();
            float dp = tv.getResources().getDisplayMetrics().density;
            float blur = own != null && own.length > 10 && own[10] > 0 ? own[10] * dp / 2.75f : 3f * dp / 2.75f;
            float qa = Math.round(a * 50f) / 50f;
            String bk = j.key + "|" + uSig(j.maxD) + "|" + qa + "|" + blur;
            if (!bk.equals(j.bdKey) || !j.bdOn) {
                uniforms(j.rs, j.maxD);
                j.rs.setInputShader("sdf", j.sh);
                float f6 = blur > 0f ? 0.25f * blur + 2f : 0.5f;
                j.rs.setFloatUniform("uClamp", 0.5f, 0.5f, Math.max(1f, w - f6), Math.max(1f, h - f6));
                j.rs.setFloatUniform("uAlpha", qa);
                android.graphics.RenderEffect e = android.graphics.RenderEffect.createRuntimeShaderEffect(j.rs, "refractTex");
                if (blur > 0.5f) e = android.graphics.RenderEffect.createChainEffect(e, android.graphics.RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
                if (!setBackdrop(tv, e)) return false;
                if (!j.bdOn) log("vidro ligado no número (" + w + "x" + h + ", desfoque " + Math.round(blur) + "px)");
                j.bdOn = true;
                j.bdKey = bk;
            }
            // a view precisa ter algum desenho para o efeito de fundo valer: um ponto invisível
            dot.setColor(0x01000000);
            c.drawRect(0, 0, 1, 1, dot);
            if (drawLogs++ == 0) log("número desenhado como vidro sobre o fundo real");
            return true;
        } catch (Throwable t) {
            Throwable e = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            failed = true;
            log("falhou, volta ao caminho antigo: " + e);
            off(tv);
            return false;
        }
    }


    static void start(final View tv, final Job j, final String key, final Bitmap mask) {
        j.pending = key;
        if (exec == null) exec = java.util.concurrent.Executors.newSingleThreadExecutor();
        exec.execute(new Runnable() {
            public void run() {
                try {
                    long t0 = android.os.SystemClock.uptimeMillis();
                    final float[] mx = new float[1];
                    final Bitmap out = compute(mask, mx);
                    mask.recycle();
                    final long ms = android.os.SystemClock.uptimeMillis() - t0;
                    tv.post(new Runnable() {
                        public void run() {
                            if (!key.equals(j.pending)) { out.recycle(); return; }
                            Bitmap old = j.bmp;
                            j.bmp = out;
                            BitmapShader s = new BitmapShader(out, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                            s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                            j.sh = s;
                            j.key = key;
                            j.pending = null;
                            j.maxD = mx[0];
                            if (old != null && old != out) old.recycle();
                            Dist.maxD = mx[0];
                            log("distância da borda " + out.getWidth() + "x" + out.getHeight() + " em " + ms + "ms, traço até " + Math.round(mx[0] * 2) + "px");
                            tv.invalidate();
                        }
                    });
                } catch (Throwable t) {
                    log("cálculo falhou: " + t);
                }
            }
        });
    }

    /**
     * Distância exata (Felzenszwalb) até o pixel de fora mais perto, em meio-float (cinza: a conversão de
     * cores do sistema não mexe), dividida por 256. Fora do número: 0.
     */
    static Bitmap compute(Bitmap mask, float[] maxOut) {
        int w = mask.getWidth(), h = mask.getHeight();
        byte[] a = new byte[w * h];
        mask.copyPixelsToBuffer(ByteBuffer.wrap(a));
        float[] gg = new float[w * h];
        for (int i = 0; i < a.length; i++) gg[i] = (a[i] & 255) >= 128 ? Dist.INF : 0f;
        int n = Math.max(w, h);
        float[] f = new float[n], d = new float[n], z = new float[n + 1];
        int[] v = new int[n];
        for (int xx = 0; xx < w; xx++) {
            for (int yy = 0; yy < h; yy++) f[yy] = gg[yy * w + xx];
            Dist.dt(f, h, d, v, z);
            for (int yy = 0; yy < h; yy++) gg[yy * w + xx] = d[yy];
        }
        ByteBuffer out = ByteBuffer.allocate(w * h * 8).order(ByteOrder.LITTLE_ENDIAN);
        float mx = 0f;
        for (int yy = 0; yy < h; yy++) {
            System.arraycopy(gg, yy * w, f, 0, w);
            Dist.dt(f, w, d, v, z);
            for (int xx = 0; xx < w; xx++) {
                int i = yy * w + xx;
                float dist = 0f;
                if ((a[i] & 255) >= 128) {
                    // borda no meio do pixel: a forma antisserrilhada e a distância casam
                    dist = Math.max(0f, (float) Math.sqrt(d[xx]) - 0.5f + ((a[i] & 255) - 128) / 255f);
                    if (dist > mx && dist < 1000f) mx = dist;
                }
                // cinza (a conversão de cores não mexe) pré-multiplicado; a cobertura vai no alfa
                float cvf = (a[i] & 255) / 255f;
                short hv = android.util.Half.toHalf(Math.min(dist, 255f) / 256f * cvf);
                short cv = android.util.Half.toHalf(cvf);
                out.putShort(hv).putShort(hv).putShort(hv).putShort(cv);
            }
        }
        out.rewind();
        maxOut[0] = mx;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.RGBA_F16, true, ColorSpace.get(ColorSpace.Named.SRGB));
        b.copyPixelsFromBuffer(out);
        return b;
    }

    // ------------------------------------------------------------------ ajustes (os mesmos do vidro dos cartões)

    static int byteOf(float v, int k) {
        int i = Math.round(v);
        return (i >> (16 - 8 * k)) & 255;
    }

    static float u(float v, int k) { return byteOf(v, k) / 255f; }

    static String uKey;

    static String uSig(float maxD) {
        return java.util.Arrays.toString(Fx.matCfg()) + Fx.angle() + "|" + Math.round(maxD) + "|" + java.util.Arrays.toString(Fx.rc());
    }

    static void uniforms(RuntimeShader s, float maxD) {
        float[] cfg = Fx.matCfg();
        int[] own = Fx.rc();
        int ang = Fx.angle();
        // largura da lente: a pedida, mas no máximo ~90% do meio traço (como o HOS4 faz no relógio)
        int e = byteOf(cfg[13], 0);
        float cap = maxD > 4f ? maxD * 0.9f : 40f;
        float E = Math.max(2f, Math.min(e, cap));
        String k = java.util.Arrays.toString(cfg) + ang + "|" + E + "|" + (own != null ? own[3] : -1);
        boolean changed = !k.equals(uKey);
        uKey = k;
        s.setFloatUniform("E", E);
        s.setFloatUniform("P", Math.max(u(cfg[13], 1) * 8f, 0.3f));
        s.setFloatUniform("th", u(cfg[13], 2) * 510f);
        s.setFloatUniform("ro", u(cfg[17], 0) * 2040f);
        s.setFloatUniform("rl", u(cfg[17], 1) * 3f);
        s.setFloatUniform("rs", u(cfg[17], 2) * 3f);
        s.setFloatUniform("li", u(cfg[18], 0) * 4f);
        s.setFloatUniform("lo", u(cfg[18], 1) * 4f);
        s.setFloatUniform("AR", Math.max(u(cfg[18], 2) * 2f, 0.01f) * 3.14159f);
        s.setFloatUniform("io", 1f + u(cfg[19], 0) * 4f);
        s.setFloatUniform("ib", u(cfg[19], 1) * 0.25f);
        s.setFloatUniform("ta", u(cfg[19], 2) * 2f);
        s.setFloatUniform("sat", u(cfg[10], 0) * 4f);
        s.setFloatUniform("br", u(cfg[10], 1) - 0.5f);
        s.setFloatUniform("la", u(cfg[10], 2));
        s.setFloatUniform("dk", u(cfg[11], 0));
        s.setFloatUniform("cw", u(cfg[11], 1));
        s.setFloatUniform("mx", u(cfg[11], 2));
        s.setFloatUniform("cp", 0.2f + u(cfg[12], 0) * 2.8f);
        s.setFloatUniform("bs", u(cfg[12], 1) * 4f);
        s.setFloatUniform("bb", u(cfg[12], 2) - 0.5f);
        float l0 = 0.67f, l1 = 0.16f, l2 = 0.09f, l3 = 0f;
        if (cfg[1] >= 1000f) {
            int gq = Math.round(cfg[1] - 1000f);
            l0 = ((gq >> 18) & 63) * 0.04f; l1 = ((gq >> 12) & 63) * 0.04f; l2 = ((gq >> 6) & 63) * 0.04f; l3 = (gq & 63) * 0.04f;
        }
        s.setFloatUniform("lv", l0, l1, l2, l3);
        int tz = Math.round(cfg[9]);
        if (tz >= 1) s.setFloatUniform("tc", ((tz >> 10) & 31) / 31f, ((tz >> 5) & 31) / 31f, (tz & 31) / 31f);
        else s.setFloatUniform("tc", 1f, 1f, 1f);
        int tq = Math.round(cfg[16]);
        int rq = tq & 127;
        int dq = (rq >> 1) & 3;
        s.setFloatUniform("tw", (tq >> 7) / 127f);
        s.setFloatUniform("us", ((rq >> 4) & 7) / 7f);
        s.setFloatUniform("bn", (rq >> 3) & 1);
        s.setFloatUniform("lz", rq & 1);
        s.setFloatUniform("D0", dq == 3 ? 1f : 0.6f);
        s.setFloatUniform("D1", dq == 3 ? 0.6f : dq == 2 ? 0.9f : dq == 1 ? 0.8f : 1f);
        s.setFloatUniform("AN", (float) Math.toRadians(ang));
        s.setFloatUniform("OA", Fx.b8(cfg[5] * 255) / 255f);
        s.setFloatUniform("sw", Math.max(Fx.b8(Math.max(0.5f, cfg[14]) * 10f) / 10f, 0.5f));
        float veil = own != null && own.length > 3 ? Fx.b8(own[3] * 2.55f) / 255f : 0f;
        s.setFloatUniform("veil", Math.min(0.9f, veil));
        s.setFloatUniform("vt", 1f);
        if (changed) log("ajustes: lente " + Math.round(E) + "px (pedida " + e + "), ângulo " + ang + "°, véu " + Math.round(veil * 100) + "%");
    }
}
