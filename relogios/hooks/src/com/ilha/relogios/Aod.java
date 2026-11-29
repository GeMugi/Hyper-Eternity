package com.ilha.relogios;

import com.ilha.relogios.xp.XC_MethodHook;
import com.ilha.relogios.xp.XposedBridge;

import android.view.View;
import java.lang.reflect.Method;

/**
 * Editor do bloqueio do HyperOS 4 (com.miui.aod) num HyperOS 3.
 * 1) Ele só oferece os relógios novos (All in One, redimensionáveis) quando o sistema diz ser o
 *    HyperOS 4: só dentro desse app, a versão lida pelas propriedades passa a ser 4.
 * 2) Os modelos novos vêm com papéis de parede do HyperOS 4 (/product/media/wallpaper/...), que o
 *    HyperOS 3 não tem; sem eles o editor esconde o modelo. Sem o arquivo, usa um papel de parede de
 *    modelo que o aparelho tem (dá para trocar depois no editor).
 */
final class Aod {
    private Aod() {}

    static int logs, varLogs;

    /**
     * Pasta onde o módulo de recursos (v2) deixa as fontes e os papéis de parede do HOS4, com a mesma
     * árvore de /product (sem montar nada: o módulo copia/liga os arquivos no boot e marca como
     * arquivos de sistema). Vale quando o arquivo não existe no /product de verdade.
     */
    static final String RES = "/data/hyper_eternity_res";

    /** Caminho (relativo à raiz, ex. "product/media/…", ou absoluto) dentro da pasta do módulo, se existir. */
    static java.io.File res(String path) {
        if (path == null) return null;
        String rel = path.startsWith("/") ? path.substring(1) : path;
        java.io.File f = new java.io.File(RES, rel);
        return f.isFile() && f.canRead() ? f : null;
    }
    static java.util.List<String> fallbacks;

    static void log(String m) {
        if (logs++ < 30) XposedBridge.log("[Relógios HOS4] " + m);
    }

    /** Os modelos novos só aparecem com o editor ligado; uma vez escolhidos, as fontes valem onde o relógio for desenhado. */
    static boolean active() {
        return Cfg.editor || Cfg.lock || Cfg.curtain;
    }

    static void install(ClassLoader cl) {
        version();
        wallpapers(cl);
        fonts(cl, null);
    }

    static final java.util.Map<String, String> ASSET = new java.util.HashMap<>();
    static {
        ASSET.put("miclock-mi-sans-rcf", "MiSansRCFVF.ttf");
        ASSET.put("miclock-mi-sans-roundedf", "MiSansRoundedFVF.ttf");
        ASSET.put("miclock-mi-sans-squaref", "MiSansSquareFVF.ttf");
        ASSET.put("miclock-mi-serif", "MiSerifFVF.ttf");
        ASSET.put("miclock-mi-haus", "MiHausVF.ttf");
    }

    /**
     * As fontes dos relógios All in One ficam no sistema do HyperOS 4 (/product/fonts/MiSansRCF.ttf…);
     * no HyperOS 3 elas não existem e o relógio caía na fonte padrão. O próprio app traz as mesmas
     * fontes (só os números, com todos os pesos) nos recursos: sem o arquivo do sistema, usa elas.
     * "assets" nulo: as do próprio processo (o app da tela sempre ativa).
     */
    static volatile boolean nativeVar;

    /**
     * O motor de texto do sistema só aplica a variação "por cima" (Paint.setFontVariationOverride)
     * se a chave nativa typeface_redesign_readonly estiver ligada. Ela é uma função minúscula em
     * aconfig_text_flags_c_lib.so que devolve 0 ou 1: lê o arquivo e vê o que ela devolve.
     */
    static boolean nativeVarOn() {
        LibPatch p = LibPatch.byId("fonte_variavel");
        return p != null && p.scan(LibModule.read(p.path)).state == LibPatch.Scan.ON;
    }

    static final android.util.LruCache<String, android.graphics.Typeface> varCache = new android.util.LruCache<String, android.graphics.Typeface>(400);
    static final java.util.WeakHashMap<android.graphics.Typeface, android.graphics.Typeface> varRoot = new java.util.WeakHashMap<android.graphics.Typeface, android.graphics.Typeface>();

    static final java.util.Map<ClassLoader, Boolean> fontLoaders = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<ClassLoader, Boolean>());

    /**
     * A tela sempre ativa é um plugin carregado dentro do SystemUI, com um carregador de classes só
     * dele (não o do app, nem o que a extensão abre). Nele o relógio All in One da tela sempre ativa
     * já é montado pelo próprio HOS4, mas sem os nossos ajustes: as fontes caíam na padrão (o método
     * do Android do HOS4 Font.setFontPathMatched não existe aqui) e o tamanho livre ficava desligado.
     * Assim que esse carregador nasce, recebe os mesmos ajustes que o relógio do bloqueio.
     */
    static void plugin() {
        try {
            XC_MethodHook h = new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!(p.args.length > 0 && p.args[0] instanceof String) || !((String) p.args[0]).contains("com.miui.aod")) return;
                    final ClassLoader cl = (ClassLoader) p.thisObject;
                    try {
                        Class.forName("com.miui.clock.utils.FontUtils", false, cl);
                    } catch (Throwable t) {
                        return;
                    }
                    if (fontLoaders.containsKey(cl)) return;
                    android.content.res.AssetManager am = null;
                    try {
                        android.app.Application app = (android.app.Application) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
                        am = app.createPackageContext("com.miui.aod", 0).getAssets();
                    } catch (Throwable t) { }
                    log("tela sempre ativa (plugin no SystemUI): ajustes do relógio All in One aplicados");
                    fonts(cl, am);
                    watchAodViews(cl);
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                        public void run() {
                            StringBuilder b = new StringBuilder();
                            Clocks.flip(b, "com.miui.clock.utils.DeviceConfig", cl, "COMPUTILITY_V2_LEVEL", 4);
                            log("tela sempre ativa: nível do aparelho " + b);
                        }
                    });
                }
            };
            int n = 0;
            for (java.lang.reflect.Constructor<?> c : dalvik.system.PathClassLoader.class.getDeclaredConstructors()) {
                XposedBridge.hookMethod(c, h);
                n++;
            }
            for (java.lang.reflect.Constructor<?> c : dalvik.system.DexClassLoader.class.getDeclaredConstructors()) {
                XposedBridge.hookMethod(c, h);
                n++;
            }
            log("tela sempre ativa: aguardando o plugin (" + n + " ganchos)");
        } catch (Throwable t) {
            log("tela sempre ativa: " + t);
        }
    }

    // ------------------------------------------------------------------ quem desenha o relógio no AOD

    /** Telas do AOD (AODView do plugin) presas na janela agora. */
    static final java.util.Set<View> aodViews = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<View, Boolean>());
    static int aodViewLogs;

    /**
     * O AOD tem dois jeitos de mostrar o relógio: um estilo próprio dele (relógio do AOD) ou "igual ao
     * bloqueio" (LinkageClockCategoryInfo). No segundo, o HOS4 copia o relógio do bloqueio para o AOD;
     * neste HOS3 a cópia não aparece (ela depende do bloqueio do HOS4), e o nosso ficava escondido
     * esperando por ela: tela vazia. Agora:
     *  - estilo igual ao bloqueio → o nosso relógio continua na tela no AOD, e a cópia do AOD fica
     *    transparente (se um dia aparecer, não fica um por cima do outro);
     *  - estilo próprio do AOD → o nosso sai e o do AOD aparece;
     *  - AOD sem tela montada → o nosso continua (nunca fica sem relógio).
     */
    static void watchAodViews(ClassLoader cl) {
        try {
            Class<?> v = Class.forName("com.miui.aod.AODView", false, cl);
            XposedBridge.hookMethod(v.getDeclaredMethod("onAttachedToWindow"), new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    final View av = (View) p.thisObject;
                    aodViews.add(av);
                    if (av.getTag(0x7e1a0ea1) == null) {
                        av.setTag(0x7e1a0ea1, Boolean.TRUE);
                        av.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                            public boolean onPreDraw() {
                                try {
                                    if (av.isAttachedToWindow()) muteCopy(av);
                                } catch (Throwable ignored) {
                                }
                                return true;
                            }
                        });
                    }
                    if (aodViewLogs++ < 6) log("AOD: tela montada, estilo " + styleName(av) + (linkage(av) ? " (igual ao bloqueio: relógio do próprio AOD, fluxo original)" : " (próprio do AOD: fica o relógio do AOD)"));
                    Clocks.aodRefresh();
                }
            });
            XposedBridge.hookMethod(v.getDeclaredMethod("onDetachedFromWindow"), new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    aodViews.remove(p.thisObject);
                    Clocks.aodRefresh();
                }
            });
            log("AOD: acompanhando o estilo do relógio da tela sempre ativa");
        } catch (Throwable t) {
            log("AOD: sem acompanhar o estilo (" + t + "), o relógio da extensão fica no AOD");
        }
    }

    static Object styleOf(View av) {
        try {
            java.lang.reflect.Field f = null;
            for (Class<?> c = av.getClass(); c != null && f == null; c = c.getSuperclass()) {
                try {
                    f = c.getDeclaredField("mStyleInfo");
                } catch (NoSuchFieldException ignored) {
                }
            }
            if (f == null) return null;
            f.setAccessible(true);
            return f.get(av);
        } catch (Throwable t) {
            return null;
        }
    }

    static String styleName(View av) {
        Object s = styleOf(av);
        return s == null ? "desconhecido" : s.getClass().getSimpleName();
    }

    /** Estilo "igual ao bloqueio" (também o das dobráveis). Sem estilo conhecido: trata como igual. */
    static boolean linkage(View av) {
        Object s = styleOf(av);
        return s == null || s.getClass().getName().contains("LinkageClockCategoryInfo");
    }

    // ------------------------------------------------------------------ fluxo original bloqueio → AOD

    /**
     * Como no HyperOS (3 e 4): ao apagar a tela no bloqueio, o relógio do bloqueio continua e o AOD
     * mantém o dele escondido; quando o AOD termina a entrada, pede ao SystemUI para esconder o do
     * bloqueio (onRequestClockHide) e o SystemUI responde ao AOD com "clock_show" = 1, que mostra o
     * relógio do AOD (o All in One no modo AOD, montado pelo próprio app). Bloqueando de um app, o
     * SystemUI já manda 1 de cara. O relógio da extensão segue esse mesmo comando.
     */
    static volatile boolean aodClockShown;
    static int cmdLogs;

    static void remember(View mine) { }

    static boolean hideLock() {
        return aodClockShown;
    }

    static void muteCopy(View av) { }

    static void watchCommands(ClassLoader cl) {
        try {
            Class<?> inj = Class.forName("com.android.keyguard.injector.DozeServiceHostInjector", false, cl);
            int n = 0;
            for (Method m : inj.getDeclaredMethods()) {
                Class<?>[] t = m.getParameterTypes();
                if (!m.getName().equals("sendCommand") || t.length != 2 || t[0] != int.class || t[1] != String.class) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (!"clock_show".equals(p.args[1])) return;
                        boolean show = ((Integer) p.args[0]).intValue() == 1;
                        aodClockShown = show;
                        if (cmdLogs++ < 12) log("AOD: SystemUI mandou clock_show=" + (show ? 1 : 0) + (show ? " (o AOD mostra o relógio dele, o do bloqueio sai)" : " (o relógio do bloqueio continua por enquanto)"));
                        Clocks.aodRefresh();
                    }
                });
                n++;
            }
            log("AOD: seguindo o comando clock_show do SystemUI (" + n + " ganchos)");
        } catch (Throwable t) {
            log("AOD: sem o comando clock_show: " + t);
        }
    }

    /** Tela acesa de novo: volta o relógio do bloqueio. */
    static void screenOn() {
        aodClockShown = false;
    }

    // ------------------------------------------------------------------ diagnóstico (logs do próprio sistema)

    static final java.util.Set<String> TAGS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "DozeHost", "LinkageClock", "LinkageStyleClockView", "AllInOneAodLinkageUtils", "AllInOneSingleClock",
            "AllInOneDualClock", "AllInOneBase", "AODView", "DozeScreenState", "AnimationHelper", "DozeServiceHostInjector",
            "MiuiClockController", "MiuiAodService", "DozeServicePluginImpl", "AODStyleController", "AodContainerView",
            "MiuiClockView", "AODSettings", "AodViewManager", "ClockDepthAvoidRuleUtils", "AODUpdatePositionController"));
    static int sysLogs;
    static final int MAX_SYS = 500;

    /** Repassa ao log do LSPosed o que o próprio AOD/SystemUI registra sobre o relógio (logcat não vem junto). */
    static void sysLogs() {
        try {
            XC_MethodHook h = new XC_MethodHook() {
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (sysLogs >= MAX_SYS || p.args.length < 2 || !(p.args[0] instanceof String)) return;
                        String tag = (String) p.args[0];
                        if (!TAGS.contains(tag) && !tag.startsWith("AllInOne") && !tag.contains("Linkage")) return;
                        sysLogs++;
                        String msg = String.valueOf(p.args[1]);
                        if (p.args.length > 2 && p.args[2] instanceof Throwable) msg += " :: " + android.util.Log.getStackTraceString((Throwable) p.args[2]);
                        XposedBridge.log("[Relógios HOS4][sys] " + p.method.getName().toUpperCase() + "/" + tag + ": " + msg);
                    } catch (Throwable ignored) {
                    }
                }
            };
            int n = 0;
            for (Method m : android.util.Log.class.getDeclaredMethods()) {
                String nm = m.getName();
                Class<?>[] t = m.getParameterTypes();
                if (!(nm.equals("d") || nm.equals("i") || nm.equals("w") || nm.equals("e") || nm.equals("v"))) continue;
                if (t.length < 2 || t[0] != String.class || t[1] != String.class) continue;
                XposedBridge.hookMethod(m, h);
                n++;
            }
            log("diagnóstico: logs do AOD/relógio do sistema repassados (" + n + " ganchos, até " + MAX_SYS + " linhas)");
        } catch (Throwable t) {
            log("diagnóstico: " + t);
        }
    }

    static int dumps;

    static void dumpLater() {
        if (dumps >= 6) return;
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            public void run() {
                synchronized (aodViews) {
                    for (View av : aodViews) {
                        if (av == null || !av.isAttachedToWindow() || dumps++ >= 6) continue;
                        StringBuilder b = new StringBuilder("AOD: árvore do relógio (estilo " + styleName(av) + ")");
                        tree(av, b, 0, false);
                        for (String line : b.toString().split("\n")) XposedBridge.log("[Relógios HOS4][aod] " + line);
                    }
                }
            }
        }, 1200L);
    }

    static final int[] loc = new int[2];

    static void tree(View v, StringBuilder b, int depth, boolean inClock) {
        String n = v.getClass().getName();
        boolean clock = inClock || n.contains("Linkage") || n.contains("Clock") || n.contains("AllInOne");
        if (depth <= 3 || clock) {
            v.getLocationOnScreen(loc);
            b.append('\n');
            for (int i = 0; i < depth; i++) b.append("  ");
            b.append(v.getClass().getSimpleName());
            if (v.getId() != View.NO_ID) {
                try { b.append('#').append(v.getResources().getResourceEntryName(v.getId())); } catch (Throwable ignored) { }
            }
            b.append(" vis=").append(v.getVisibility()).append(" a=").append(v.getAlpha())
                    .append(" ").append(v.getWidth()).append('x').append(v.getHeight())
                    .append(" @").append(loc[0]).append(',').append(loc[1])
                    .append(" esc=").append(v.getScaleX()).append(" tr=").append(v.getTranslationX()).append(',').append(v.getTranslationY());
            if (v.getClipBounds() != null) b.append(" clip=").append(v.getClipBounds());
            if (v instanceof android.view.ViewGroup && ((android.view.ViewGroup) v).getClipChildren()) b.append(" clipChildren");
            if (v instanceof android.widget.TextView) b.append(" txt=\"").append(((android.widget.TextView) v).getText()).append('"');
        }
        if (depth > 14) return;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tree(g.getChildAt(i), b, depth + 1, clock);
        }
    }

    static void mute(View v, boolean mute) {
        String n = v.getClass().getName();
        if (n.endsWith("LinkageStyleClockView")) {
            float a = mute ? 0f : 1f;
            if (v.getAlpha() != a) v.setAlpha(a);
            return;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) mute(g.getChildAt(i), mute);
        }
    }

    static void fonts(ClassLoader cl, final android.content.res.AssetManager assets) {
        if (cl != null) {
            if (fontLoaders.containsKey(cl)) return;
            fontLoaders.put(cl, Boolean.TRUE);
        }
        try {
            Class<?> fu = Class.forName("com.miui.clock.utils.FontUtils", false, cl);
            try {
                final java.lang.reflect.Field map = fu.getDeclaredField("ALLINONE_FONT_FILE_MAP");
                map.setAccessible(true);
                XposedBridge.hookMethod(fu.getDeclaredMethod("findSystemFontFile", String.class), new XC_MethodHook() {
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (p.getResult() != null) return;
                        try {
                            Object name = ((java.util.Map<?, ?>) map.get(null)).get(p.args[0]);
                            java.io.File f = name == null ? null : res("product/fonts/" + name);
                            if (f != null) {
                                p.setResult(f);
                                log("fonte " + p.args[0] + ": do módulo de recursos (" + f + ")");
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                });
            } catch (Throwable t) {
                log("fontes do módulo de recursos: " + t);
            }
            XposedBridge.hookMethod(fu.getDeclaredMethod("createTypefaceWithBypassCache", String.class), new XC_MethodHook() {
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!active()) return;
                    String key = (String) p.args[0];
                    String file = ASSET.get(key);
                    if (file == null) return;
                    try {
                        Class<?> f = Class.forName("com.miui.clock.utils.FontUtils", false, p.method.getDeclaringClass().getClassLoader());
                        Object sys = f.getMethod("findSystemFontFile", String.class).invoke(null, key);
                        android.graphics.fonts.Font font;
                        if (sys instanceof java.io.File) {
                            // fonte do HOS4 no sistema: monta sem o ajuste interno que só o framework do HOS4 tem
                            font = new android.graphics.fonts.Font.Builder((java.io.File) sys).build();
                        } else {
                            android.content.res.AssetManager am = assets;
                            if (am == null) {
                                android.app.Application app = (android.app.Application) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
                                am = app.getAssets();
                            }
                            font = new android.graphics.fonts.Font.Builder(am, file).build();
                        }
                        android.graphics.fonts.FontFamily.Builder fb = new android.graphics.fonts.FontFamily.Builder(font);
                        android.graphics.fonts.FontFamily fam;
                        try {
                            fam = (android.graphics.fonts.FontFamily) fb.getClass().getMethod("buildVariableFamily").invoke(fb);
                        } catch (Throwable e) {
                            fam = fb.build();
                        }
                        if (fam == null) fam = new android.graphics.fonts.FontFamily.Builder(font).build();
                        p.setResult(new android.graphics.Typeface.CustomFallbackBuilder(fam).build());
                        log("fonte " + key + ": " + (sys != null ? "do sistema (" + sys + ", eixos " + axes((java.io.File) sys) + ")" : "dos recursos do app (" + file + ")"));
                    } catch (Throwable t) {
                        log("fonte " + key + ": " + t);
                    }
                }
            });
            // espessura, largura e altura da fonte: o HOS4 aplica por um método do Android dele
            // (Paint.setFontVariationOverride) que o HOS3 não tem; sem ele nada mudava (nem negrito/fino,
            // nem o encaixe na caixa). Aqui vai pelo método público.
            try {
                Class<?> tm = Class.forName("com.miui.clock.allInOne.TextMeasureUtils", false, cl);
                final boolean has = hasOverride();
                nativeVar = has && nativeVarOn();
                if (nativeVar) {
                    // sistema com a variação de fonte nativa ligada (chave typeface_redesign_readonly):
                    // a biblioteca do HOS4 usa o caminho rápido dela, sem a nossa troca
                    log("variação da fonte: nativa do sistema (caminho rápido do HOS4)");
                } else
                XposedBridge.hookMethod(tm.getDeclaredMethod("applyFontVariation", android.graphics.Paint.class, float.class, float.class, float.class), new XC_MethodHook() {
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (!active()) return;
                        android.graphics.Paint paint = (android.graphics.Paint) p.args[0];
                        // Cada variação nova cria uma fonte nova, e o sistema refaz todos os contornos dos
                        // números para ela (caro: o encaixe do relógio testa várias por redesenho). As
                        // variações são arredondadas e as fontes prontas ficam guardadas: voltar a um
                        // tamanho já usado (com/sem notificações) não refaz nada.
                        float wg = Math.round(((Number) p.args[1]).floatValue());
                        float wd = Math.round(((Number) p.args[2]).floatValue() * 2f) / 2f;
                        float hg = Math.round(((Number) p.args[3]).floatValue() * 2f) / 2f;
                        String v = "'wght' " + wg + ", 'wdth' " + wd + ", 'HGHT' " + hg;
                        android.graphics.Typeface cur = paint.getTypeface();
                        android.graphics.Typeface root = cur == null ? null : varRoot.get(cur);
                        if (root == null) root = cur;
                        String key = root == null ? null : System.identityHashCode(root) + "|" + v;
                        android.graphics.Typeface t = key == null ? null : varCache.get(key);
                        if (t != null) {
                            if (cur != t) paint.setTypeface(t);
                        } else {
                            if (cur != root) paint.setTypeface(root);
                            boolean ok = paint.setFontVariationSettings(v);
                            if (!ok && varLogs++ < 5) log("variação recusada pela fonte (" + v + ")");
                            t = paint.getTypeface();
                            if (ok && key != null && t != null && t != root) {
                                varCache.put(key, t);
                                varRoot.put(t, root);
                            }
                        }
                        p.setResult(null);
                    }
                });
                // mesmo com o método da Xiaomi presente (o HOS3 tem um parecido), ele só vale para fontes
                // registradas pelo sistema do HOS4: vai sempre pelo método público
                if (!nativeVar) log("variação da fonte: pelo método público" + (has ? " (o método da Xiaomi existe, mas a chave nativa do sistema está desligada)" : ""));
            } catch (Throwable t) {
                log("variação da fonte: " + t);
            }
            log("fontes dos relógios novos preparadas");
        } catch (Throwable t) {
            log("fontes: " + t);
        }
    }

    static void version() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            XC_MethodHook h = new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!Cfg.editor || !(p.args[0] instanceof String)) return;
                    String k = (String) p.args[0];
                    Object r = p.getResult();
                    if (k.equals("ro.mi.os.version.code")) {
                        if (r instanceof Integer && (Integer) r < 4) p.setResult(4);
                        else if (r instanceof String && (((String) r).isEmpty() || ((String) r).compareTo("4") < 0)) p.setResult("4");
                    } else if (k.equals("persist.sys.computilityV2.devicelevel")) {
                        // o redimensionar (fonte variável) só liga em aparelhos de nível alto
                        if (r instanceof Integer && (Integer) r < 4) p.setResult(4);
                        else if (r instanceof String && (((String) r).isEmpty() || ((String) r).compareTo("4") < 0)) p.setResult("4");
                    } else if (k.equals("ro.mi.os.version.name")) {
                        if (r instanceof String && ((String) r).startsWith("OS3")) p.setResult("OS4" + ((String) r).substring(3));
                    }
                }
            };
            int n = 0;
            for (Method m : sp.getDeclaredMethods()) {
                if ((m.getName().equals("get") || m.getName().equals("getInt")) && m.getParameterTypes().length >= 1
                        && m.getParameterTypes()[0] == String.class) {
                    XposedBridge.hookMethod(m, h);
                    n++;
                }
            }
            log("editor preparado (" + n + " ganchos, processo " + android.app.Application.getProcessName() + ")");
        } catch (Throwable t) {
            log("versão: " + t);
        }
    }

    static void wallpapers(ClassLoader cl) {
        try {
            Class<?> c = Class.forName("com.miui.keyguard.editor.data.template.TemplateFilePathGenerator$Companion", false, cl);
            Method m = c.getDeclaredMethod("getPresetWallpaperAbsolutePath", String.class);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!Cfg.editor) return;
                    Object r = p.getResult();
                    if (!(r instanceof String) || new java.io.File("/" + r).exists() || new java.io.File((String) r).exists()) return;
                    // o papel de parede do HOS4 está no módulo de recursos: mesmo formato do caminho do editor
                    java.io.File m = res((String) r);
                    if (m != null) {
                        String abs = m.getAbsolutePath();
                        p.setResult(((String) r).startsWith("/") ? abs : abs.substring(1));
                        log("papel de parede " + r + ": do módulo de recursos");
                        return;
                    }
                    java.util.List<String> f = fallbacks();
                    if (f.isEmpty()) return;
                    String rel = String.valueOf(p.args[0]);
                    String pick = f.get(Math.abs(rel.hashCode()) % f.size());
                    p.setResult(pick);
                    log("papel de parede " + rel + " ausente, usando " + pick);
                }
            });
            java.io.File rd = new java.io.File(RES);
            log("papéis de parede dos modelos com substituto (" + fallbacks().size() + " disponíveis); módulo de recursos v2: "
                    + (rd.isDirectory() ? (rd.canRead() ? "legível" : "existe mas sem leitura (SELinux)") : "ausente"));
        } catch (Throwable t) {
            log("papéis de parede: " + t);
        }
    }

    /** Eixos de variação da fonte (tabela fvar), para conferir se ela tem largura e altura. */
    static String axes(java.io.File f) {
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
            r.seek(4);
            int n = r.readUnsignedShort();
            r.seek(12);
            long off = -1;
            for (int i = 0; i < n; i++) {
                byte[] tag = new byte[4];
                r.readFully(tag);
                r.readInt();
                long o = r.readInt() & 0xffffffffL;
                r.readInt();
                if (new String(tag, "ISO-8859-1").equals("fvar")) off = o;
            }
            if (off < 0) return "nenhum";
            r.seek(off + 4);
            int axesOff = r.readUnsignedShort();
            r.readUnsignedShort();
            int count = r.readUnsignedShort();
            int size = r.readUnsignedShort();
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < count; i++) {
                r.seek(off + axesOff + (long) i * size);
                byte[] tag = new byte[4];
                r.readFully(tag);
                float mn = r.readInt() / 65536f, df = r.readInt() / 65536f, mx = r.readInt() / 65536f;
                b.append(new String(tag, "ISO-8859-1")).append(' ').append(mn).append('-').append(mx).append(' ');
            }
            return b.toString().trim();
        } catch (Throwable t) {
            return "? " + t;
        }
    }

    static boolean hasOverride() {
        for (Method m : android.graphics.Paint.class.getDeclaredMethods()) {
            String n = m.getName();
            if (n.equals("setFontVariationOverride") || n.equals("setCustomVariationOverride")) return true;
        }
        return false;
    }

    static java.util.List<String> fallbacks() {
        if (fallbacks != null) return fallbacks;
        java.util.ArrayList<String> l = new java.util.ArrayList<>();
        collect(new java.io.File(RES + "/product/media/wallpaper/sysui_editor_wallpaper_group"), l, 0);
        collect(new java.io.File("/product/media/wallpaper/sysui_editor_wallpaper_group"), l, 0);
        if (l.isEmpty()) collect(new java.io.File("/product/media/wallpaper"), l, 0);
        java.util.Collections.sort(l);
        return fallbacks = l;
    }

    static void collect(java.io.File d, java.util.List<String> out, int depth) {
        java.io.File[] fs = d.listFiles();
        if (fs == null || depth > 3) return;
        for (java.io.File f : fs) {
            if (f.isDirectory()) collect(f, out, depth + 1);
            else {
                String n = f.getName().toLowerCase();
                if ((n.endsWith(".jpg") || n.endsWith(".png") || n.endsWith(".webp")) && !n.contains("thumb"))
                    out.add(f.getAbsolutePath().substring(1));   // relativo à raiz, como o editor usa
            }
        }
    }
}
