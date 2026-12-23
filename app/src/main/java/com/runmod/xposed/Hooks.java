// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.runmod.xposed;

import android.app.Application;
import android.location.Location;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

public final class Hooks {
    private static volatile boolean installed = false;

    public static boolean isInstalled() { return installed; }

    private static void log(String m) { XposedBridge.log("fuck-sportWorld: " + m); }

    public static synchronized void install(ClassLoader cl, Application app) {
        if (installed) return;
        installed = true;
        SpoofEngine.setContext(app);
        log("installing hooks loader=" + cl);
        try { hookPluginFactory(cl); } catch (Throwable t) { log("pluginFactory " + t); }
        try { hookJni(cl); } catch (Throwable t) { log("jni " + t); }
        try { hookDeepKnow(cl); } catch (Throwable t) { log("deepknow " + t); }
        try { hookFace(cl); } catch (Throwable t) { log("face " + t); }
        try { hookCreditRun(cl); } catch (Throwable t) { log("credit " + t); }
        try { hookMock(cl); } catch (Throwable t) { log("mock " + t); }
        try { hookManager(cl); } catch (Throwable t) { log("manager " + t); }
        try { hookSteps(cl); } catch (Throwable t) { log("steps " + t); }
        try { hookStartRun(cl); } catch (Throwable t) { log("startRun " + t); }
        try { hookNewManagers(cl); } catch (Throwable t) { log("newManagers " + t); }
        try { hookInitExtra(cl); } catch (Throwable t) { log("initExtra " + t); }
        try { hookUploadTrace(cl); } catch (Throwable t) { log("uploadTrace " + t); }
        try { hookAds(cl); } catch (Throwable t) { log("ads " + t); }
        try { hookBlockAdStarts(cl); } catch (Throwable t) { log("blockAdStarts " + t); }
        try { hookResumeLifecycle(cl); } catch (Throwable t) { log("resumeLifecycle " + t); }
        try { hookMapLocation(cl); } catch (Throwable t) { log("mapLoc " + t); }
        try { hookStartGate(cl); } catch (Throwable t) { log("startGate " + t); }
        try { hookSplashFast(cl); } catch (Throwable t) { log("splashFast " + t); }
        try { hookPrecompute(cl); } catch (Throwable t) { log("precompute " + t); }
        try {
            Class<?> homeAct = XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.mvi.home.HomeActivity", cl);
            XposedBridge.hookAllMethods(homeAct, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    SpoofEngine.hideOwnMarkers();
                    log("home resumed -> hide own marker/label");
                }
            });
            log("hooked HomeActivity resume hide-label");
        } catch (Throwable t) { log("hook home hide label fail " + t); }
        log("hooks done");
    }

    private static XC_MethodReplacement noop() {
        return new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) {
                return null;
            }
        };
    }

    private static void hookPluginFactory(ClassLoader cl) throws Throwable {
        final Class<?> factory = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.utils.sport.plugin.OooOOO", cl);
        // 去掉 StepCompensation / FreezeDetection / PauseTimeLimit / Analysis / GeoFence
        // 保留 StepCount(OooOo00) 和 FivePointPlugin
        final Set<String> drop = new HashSet<>(Arrays.asList(
                "OooOOOO", "OooO0OO", "OooOO0O", "OooO0O0", "OooO"));
        for (final String name : new String[]{"OooO00o", "OooO0O0", "OooO0OO", "OooO0Oo", "OooO0o0"}) {
            try {
                XposedHelpers.findAndHookMethod(factory, name, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object res = param.getResult();
                        if (!(res instanceof List)) return;
                        ArrayList<Object> kept = new ArrayList<>();
                        for (Object o : (List<?>) res) {
                            if (o == null) continue;
                            if (drop.contains(o.getClass().getSimpleName())) continue;
                            kept.add(o);
                        }
                        param.setResult(kept);
                        log("filtered plugin list " + name + " kept=" + kept.size());
                    }
                });
            } catch (Throwable t) {
                log("hook factory." + name + " fail " + t);
            }
        }
    }

    private static void hookJni(ClassLoader cl) throws Throwable {
        Class<?> sju = XposedHelpers.findClass("com.zjwh.sw.sport.SportJniUtils", cl);
        XposedBridge.hookAllMethods(sju, "isValidPoint", XC_MethodReplacement.returnConstant(true));
        XposedBridge.hookAllMethods(sju, "getBluetoothInfo", new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) {
                return "";
            }
        });
        log("hooked SportJniUtils");
    }

    private static void hookDeepKnow(ClassLoader cl) throws Throwable {
        Class<?> dk = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.utils.DeepKnowUtils", cl);
        // OooO0OO(Function2 onCompletion) 不能吞：上传流程依赖它的回调
        // （setSessionIdPause(false) / geeToken / errorCode），吞掉会卡在提交加载页。
        // 只屏蔽其它三个纯数据上报方法。
        for (String m : new String[]{"OooO00o", "OooO0O0", "OooO0Oo"}) {
            XposedBridge.hookAllMethods(dk, m, noop());
        }
        try {
            Class<?> holder = XposedHelpers.findClass("p145o00OOOo0.OooO0O0", cl);
            XposedBridge.hookAllMethods(holder, "OooOOO", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    String v = (param.args != null && param.args.length > 0 && param.args[0] != null)
                            ? String.valueOf(param.args[0]) : "";
                    log("geeToken set len=" + v.length());
                }
            });
            XposedBridge.hookAllMethods(holder, "OooOOO0", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    log("gee errorCode=" + (param.args != null && param.args.length > 0 ? param.args[0] : "?"));
                }
            });
        } catch (Throwable t) { log("hook gee holder fail " + t); }
        log("hooked DeepKnowUtils (keep OooO0OO callback)");
    }

    private static void hookAllByName(ClassLoader cl, String className, String methodName,
                                      XC_MethodHook callback, boolean required) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            int n = 0;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(methodName)) {
                    XposedBridge.hookMethod(m, callback);
                    n++;
                }
            }
            if (required && n == 0) log("hook method not found: " + className + "." + methodName);
        } catch (Throwable t) {
            if (required) log("hook fail " + className + "." + methodName + " " + t);
        }
    }

    private static void noopAllByName(ClassLoader cl, String className, String... methods) {
        for (final String m : methods) {
            try {
                Class<?> c = XposedHelpers.findClass(className, cl);
                int n = 0;
                for (java.lang.reflect.Method mm : c.getDeclaredMethods()) {
                    if (mm.getName().equals(m)) {
                        XposedBridge.hookMethod(mm, noop());
                        n++;
                    }
                }
                if (n > 0) log("ad-block " + className.substring(className.lastIndexOf('.') + 1) + "." + m + " x" + n);
            } catch (Throwable t) {
                log("ad-block fail " + className + "." + m + " " + t);
            }
        }
    }

    /** 上传链路打点：看卡在哪一步。 */
    /** 断跑续传：监听暂停/继续、上传成功、放弃记录与恢复旧轨迹。 */
    private static void hookResumeLifecycle(ClassLoader cl) {
        String[] classes = new String[]{
                "com.zjwh.android_wh_physicalfitness.mvi.sport.BaseRunPImpl",
                "com.zjwh.android_wh_physicalfitness.mvi.sport.CreditRunPIml"};
        String[] methods = new String[]{"changePause", "finishSport", "uploadSuccess",
                "giveUpSportRecord", "removeSportRecord", "drawOldLocus"};
        for (String cn : classes) {
            try {
                Class<?> c = XposedHelpers.findClass(cn, cl);
                for (final String mn : methods) {
                    try {
                        XposedBridge.hookAllMethods(c, mn, new XC_MethodHook() {
                            @Override protected void beforeHookedMethod(MethodHookParam param) {
                                if ("finishSport".equals(mn)) {
                                    try {
                                        boolean needUpload = param.args != null && param.args.length > 0
                                                && Boolean.TRUE.equals(param.args[0]);
                                        if (!needUpload) SpoofEngine.onRunAborted("finishSport(false)");
                                    } catch (Throwable ignored) { }
                                }
                            }
                            @Override protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    if ("changePause".equals(mn)) {
                                        boolean paused = XposedHelpers.getBooleanField(param.thisObject, "isPause");
                                        SpoofEngine.onPauseChanged(paused);
                                    } else if ("uploadSuccess".equals(mn)) {
                                        SpoofEngine.onRunUploaded();
                                    } else if ("giveUpSportRecord".equals(mn) || "removeSportRecord".equals(mn)) {
                                        SpoofEngine.onRunAborted(mn);
                                    } else if ("drawOldLocus".equals(mn)) {
                                        SpoofEngine.onDrawOldLocus(param.thisObject, param.getResult());
                                    }
                                } catch (Throwable ignored) { }
                            }
                        });
                    } catch (Throwable ignored) { }
                }
            } catch (Throwable ignored) { }
        }
        log("hooked resume lifecycle");
    }

    private static void hookUploadTrace(ClassLoader cl) throws Throwable {
        final XC_MethodHook trace = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Throwable ex = param.getThrowable();
                log("trace " + param.method.getDeclaringClass().getSimpleName()
                        + "." + param.method.getName()
                        + (ex != null ? " THROW " + ex : " done"));
            }
        };
        String base = "com.zjwh.android_wh_physicalfitness.mvi.sport.BaseRunPImpl";
        for (String m : new String[]{"uploadScore", "uploadObs", "uploadRecord", "getSaveSportRecord",
                "uploadSing", "uploadSuccess", "uploadFailed", "emitSenseData", "getEmitSenseData", "getSportRecord"}) {
            hookAllByName(cl, base, m, trace, false);
        }
        String credit = "com.zjwh.android_wh_physicalfitness.mvi.sport.CreditRunPIml";
        for (String m : new String[]{"uploadScore", "uploadSuccess", "uploadFailed"}) {
            hookAllByName(cl, credit, m, trace, false);
        }
        log("hooked upload trace");
    }

    /** 去掉 App 内所有广告 provider 的加载/展示入口。 */
    /** 开屏广告总入口：不请求广告，直接回调 onAdOff 让 SplashActivity 立刻 startJump，去掉等广告回调的约10s。 */
    private static void hookSplashFast(ClassLoader cl) {
        try {
            Class<?> adm = XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.advertise.AdManager", cl);
            XposedBridge.hookAllMethods(adm, "loadSplash", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object[] a = param.args;
                    boolean fired = false;
                    try {
                        Object cb = null, pos = null;
                        if (a != null) {
                            for (int i = a.length - 1; i >= 0; i--) {
                                Object o = a[i];
                                if (o != null && !(o instanceof CharSequence) && !(o instanceof Number)
                                        && !(o instanceof Boolean)) {
                                    cb = o;
                                    break;
                                }
                            }
                            for (Object o : a) {
                                if (o != null && o.getClass().getSimpleName().equals("AdPosition")) {
                                    pos = o;
                                    break;
                                }
                            }
                        }
                        if (cb != null) fired = fireAdOffCallback(cb, pos);
                    } catch (Throwable t) {
                        log("splash ad fast callback fail " + t);
                    }
                    if (!fired) log("splash ad fast: callback not fired");
                    param.setResult(null);
                }
            });
            // 只做跟踪，判断开屏耗时卡在哪一步
            try {
                Class<?> sp = XposedHelpers.findClass(
                        "com.zjwh.android_wh_physicalfitness.mvi.splash.SplashActivity", cl);
                for (final String name : new String[]{"getNet", "startData", "startJump",
                        "loadSplashAd", "initFinishHandler", "adShowSuccess"}) {
                    XposedBridge.hookAllMethods(sp, name, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            String extra = "";
                            if (param.args != null && param.args.length > 0
                                    && param.args[0] instanceof Number) {
                                extra = " arg=" + param.args[0];
                            }
                            log("splash> " + name + extra);
                        }
                    });
                }
            } catch (Throwable t) { log("splash trace fail " + t); }
            log("hooked splash fast");
        } catch (Throwable t) {
            log("hookSplashFast fail " + t);
        }
    }

    private static boolean fireAdOffCallback(Object cb, Object pos) {
        String[] order = {"onAdOff", "onAdTimeNot", "onRequestFailed", "onRenderFailed"};
        for (String name : order) {
            try {
                for (java.lang.reflect.Method mm : cb.getClass().getMethods()) {
                    if (!mm.getName().equals(name)) continue;
                    Class<?>[] pt = mm.getParameterTypes();
                    Object[] args = new Object[pt.length];
                    for (int i = 0; i < pt.length; i++) {
                        Class<?> k = pt[i];
                        if (k == int.class) args[i] = 0;
                        else if (k == long.class) args[i] = 0L;
                        else if (k == boolean.class) args[i] = false;
                        else if (k == Integer.class) args[i] = Integer.valueOf(0);
                        else if (k == Long.class) args[i] = Long.valueOf(0);
                        else if (k == Boolean.class) args[i] = Boolean.FALSE;
                        else if (k == String.class) args[i] = "";
                        else if (k.getName().endsWith("AdPosition")) args[i] = pos;
                        else args[i] = null;
                    }
                    try {
                        mm.invoke(cb, args);
                        log("splash ad fast fired " + name + " args=" + pt.length);
                        return true;
                    } catch (Throwable t) {
                        log("splash ad fast " + name + " invoke fail " + t);
                    }
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static void hookAds(ClassLoader cl) throws Throwable {
        String adv = "com.zjwh.android_wh_physicalfitness.advertise.";
        // 总入口
        noopAllByName(cl, adv + "AdManager", "init", "requestAdConfig",
                "loadInteraction", "loadRunHistoryAd");
        // AdGain（“不支持的网页类型!” 弹窗的来源）
        String ag = adv + "adgain.AdGainAdProvider";
        noopAllByName(cl, ag, "init", "loadForPage", "loadHomeBannerNative", "loadSportBannerNative",
                "destroyHome", "destroySport");
        setBoolConst(cl, ag, "isHomeLoading", false);
        setBoolConst(cl, ag, "isHomeDisplaying", false);
        setBoolConst(cl, ag, "isSportLoading", false);
        setBoolConst(cl, ag, "isSportDisplaying", false);
        setBoolConst(cl, ag, "shouldSkipHomeReload", true);
        setBoolConst(cl, ag, "shouldSkipSportReload", true);
        // 天目
        String tm = adv + "tianmu.TianMuAdProvider";
        noopAllByName(cl, tm, "init", "getSuspendAd", "releaseAd", "onResume", "onPause");
        // 广点通
        String gd = adv + "guandian.GuandianAdProvider";
        noopAllByName(cl, gd, "init", "getAd", "loadInteraction", "loadRunHistoryAd",
                "loadSplash", "loadVideoAd", "splashShowAd");
        // XYZ
        noopAllByName(cl, adv + "xyz.XyzAdProvider", "init", "getAd");
        log("hooked ad providers");
    }

    private static void setBoolConst(ClassLoader cl, String className, String method, final boolean val) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            int n = 0;
            for (java.lang.reflect.Method mm : c.getDeclaredMethods()) {
                if (mm.getName().equals(method)) {
                    XposedBridge.hookMethod(mm, XC_MethodReplacement.returnConstant(val));
                    n++;
                }
            }
            if (n > 0) log("ad-const " + className.substring(className.lastIndexOf('.') + 1)
                    + "." + method + "=" + val);
        } catch (Throwable t) { log("ad-const fail " + className + "." + method + " " + t); }
    }

    /** 兜底：禁止任何广告 SDK 的 Activity 被拉起。 */
    private static void hookBlockAdStarts(ClassLoader cl) throws Throwable {
        final String[] bad = {
                "com.adgain.sdk", "com.bytedance.sdk.openadsdk", "com.bytedance.msdk",
                "com.qq.e", "com.tianmu", "com.kwad", "com.baidu.mobads",
                "com.sigmob", "com.miui.zeus.mimo", "com.bytedance.sdk.component"
        };
        final java.util.concurrent.atomic.AtomicInteger blocked = new java.util.concurrent.atomic.AtomicInteger();
        final XC_MethodHook hook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    if (param.args == null || param.args.length == 0
                            || !(param.args[0] instanceof android.content.Intent)) return;
                    android.content.Intent it = (android.content.Intent) param.args[0];
                    String pkg = null, cls = null;
                    android.content.ComponentName cn = it.getComponent();
                    if (cn != null) {
                        pkg = cn.getPackageName();
                        cls = cn.getClassName();
                    }
                    if (pkg == null) pkg = it.getPackage();
                    if (cls != null) {
                        for (String b : bad) {
                            if (cls.startsWith(b)) {
                                param.setResult(null);
                                int n = blocked.incrementAndGet();
                                if (n <= 20) log("blocked ad activity start " + cls);
                                return;
                            }
                        }
                    }
                    if (pkg != null) {
                        for (String b : bad) {
                            if (pkg.equals(b) || pkg.startsWith(b + ".")) {
                                param.setResult(null);
                                int n = blocked.incrementAndGet();
                                if (n <= 20) log("blocked ad pkg start " + pkg);
                                return;
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
        };
        try {
            XposedBridge.hookAllMethods(android.app.Activity.class, "startActivity", hook);
            XposedBridge.hookAllMethods(android.app.Activity.class, "startActivityForResult", hook);
            XposedBridge.hookAllMethods(android.content.ContextWrapper.class, "startActivity", hook);
            log("hooked ad activity start block");
        } catch (Throwable t) { log("hook activity start fail " + t); }
    }

    private static void hookFace(ClassLoader cl) throws Throwable {
        Class<?> dto = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.entity.RunFaceCheckConfigDTO", cl);
        XposedBridge.hookAllMethods(dto, "getEnable", new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) {
                return false;
            }
        });
        XposedBridge.hookAllMethods(dto, "getHasFace", new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) {
                return Boolean.TRUE;
            }
        });
        try {
            XposedBridge.hookAllMethods(dto, "getType", new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    return new ArrayList<Integer>();
                }
            });
        } catch (Throwable t) { log("hook dto.getType fail " + t); }
        log("hooked RunFaceCheckConfigDTO");

        // 开跑前的人脸验证提示/扫脸：直接走 startSport(..., faceEnable=false, 1, "")
        for (String cn : new String[]{
                "com.zjwh.android_wh_physicalfitness.mvi.home.run.RunCreditFragment",
                "com.zjwh.android_wh_physicalfitness.mvi.home.run.RunFreeFragment"}) {
            try {
                Class<?> c = XposedHelpers.findClass(cn, cl);
                XposedBridge.hookAllMethods(c, "showFaceDialogIfNeeded", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (skipFaceDialogAndStart(param.thisObject, param.args)) {
                            param.setResult(null);
                        }
                    }
                });
                log("hooked showFaceDialogIfNeeded " + c.getSimpleName());
            } catch (Throwable t) {
                log("hook showFaceDialogIfNeeded fail " + cn + " " + t);
            }
        }

        // 跑中的人脸验证入口直接禁用
        try {
            Class<?> runAct = XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.common.BaseRunActivity", cl);
            for (String mn : new String[]{"startFaceContract", "triggerRunningFaceCheck"}) {
                try {
                    XposedBridge.hookAllMethods(runAct, mn, new XC_MethodReplacement() {
                        @Override
                        protected Object replaceHookedMethod(MethodHookParam param) {
                            return null;
                        }
                    });
                    log("no-face " + mn);
                } catch (Throwable t) { log("hook " + mn + " fail " + t); }
            }
        } catch (Throwable t) { log("hook BaseRunActivity face fail " + t); }

        // FaceContractActivity 启动入口（native）：不打开相机/支付宝页，直接回调“通过”
        try {
            XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.mvi.sport.FaceContractActivity", cl);
            Class<?> companion = XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.mvi.sport.FaceContractActivity$Companion", cl);
            for (final String mn : new String[]{"OooO00o", "OooO0O0"}) {
                try {
                    XposedBridge.hookAllMethods(companion, mn, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object[] a = param.args;
                                if (a == null || a.length < 6) return;
                                Object cb = a[a.length - 1];
                                int type = -1;
                                try { type = (Integer) a[1]; } catch (Throwable ignored) { }
                                boolean type2 = "OooO00o".equals(mn) && a.length == 7
                                        && Boolean.TRUE.equals(a[4]) && type == 2;
                                if (autoFaceSuccess(cb, type2)) {
                                    log("face bypassed: " + param.method.getName() + " type=" + type);
                                    param.setResult(null);
                                }
                            } catch (Throwable t) { log("face bypass fail " + t); }
                        }
                    });
                } catch (Throwable t) {
                    log("hook FaceContractActivity." + mn + " fail " + t);
                }
            }
            log("hooked FaceContractActivity bypass");
        } catch (Throwable t) {
            log("hook FaceContractActivity fail " + t);
        }
    }

    /** 跳过“人脸验证”提示，直接调用 fragment.startSport(runes, policy, message, false, 1, "")。 */
    private static boolean skipFaceDialogAndStart(Object fragment, Object[] args) {
        try {
            if (fragment == null || args == null || args.length != 4) return false;
            if (!(args[2] instanceof Integer)) return false;
            String runes = args[1] instanceof String ? (String) args[1] : "";
            int policy = (Integer) args[2];
            String message = args[3] instanceof String ? (String) args[3] : "";
            for (Method m : fragment.getClass().getMethods()) {
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length == 6 && pt[0] == String.class && pt[1] == int.class && pt[2] == String.class
                        && pt[3] == boolean.class && pt[4] == int.class && pt[5] == String.class) {
                    m.setAccessible(true);
                    m.invoke(fragment, runes, policy, message, false, 1, "");
                    log("face dialog skipped -> startSport(faceEnable=false)");
                    return true;
                }
            }
            log("skipFaceDialog: startSport not found on " + fragment.getClass().getName());
            return false;
        } catch (Throwable t) {
            log("skipFaceDialog fail " + t);
            return false;
        }
    }

    /** 反射调用人脸回调的成功方法（7 参：imageUrl, checkStatus, isContinue/isFinish, failureReason,
     *  serverCheckStatus, isAlipayFaceVerify, alipayUuid），全部按“通过”传入。 */
    private static boolean autoFaceSuccess(Object cb, boolean type2) {
        if (cb == null) return false;
        try {
            Method firstSig = null;
            Method byName = null;
            String want = type2 ? "OooO00o" : "OooO0Oo";
            for (Method m : cb.getClass().getMethods()) {
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length == 7 && pt[0] == String.class && pt[1] == boolean.class
                        && pt[2] == boolean.class && pt[3] == int.class
                        && pt[4] == boolean.class && pt[5] == boolean.class && pt[6] == String.class) {
                    if (firstSig == null) firstSig = m;
                    if (m.getName().equals(want)) byName = m;
                }
            }
            Method target = byName != null ? byName : firstSig;
            if (target == null) {
                log("autoFaceSuccess: no 7-arg callback on " + cb.getClass().getName());
                return false;
            }
            target.setAccessible(true);
            target.invoke(cb, "", Boolean.TRUE, Boolean.valueOf(type2), 0,
                    Boolean.TRUE, Boolean.FALSE, "");
            return true;
        } catch (Throwable t) {
            log("autoFaceSuccess fail " + t);
            return false;
        }
    }

    private static void hookCreditRun(ClassLoader cl) throws Throwable {
        final Class<?> credit = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.mvi.sport.CreditRunPIml", cl);

        for (String m : new String[]{
                "addRunFaceCheckData", "initXBeacon", "scanXBeacon",
                "stopScanXBeacon", "requestUploadBluetooth"}) {
            try {
                XposedBridge.hookAllMethods(credit, m, noop());
            } catch (Throwable t) {
                log("hook credit." + m + " fail " + t);
            }
        }
        try {
            XposedBridge.hookAllMethods(credit, "isRunFace", XC_MethodReplacement.returnConstant(false));
        } catch (Throwable t) {
            log("hook credit.isRunFace fail " + t);
        }

        // 构造完就把“蓝牙校验”开关关掉
        XposedBridge.hookAllConstructors(credit, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    XposedHelpers.setBooleanField(param.thisObject, "mIsBluetoothVerify", false);
                } catch (Throwable t) {
                    log("set mIsBluetoothVerify fail " + t);
                }
            }
        });
        log("hooked CreditRunPIml");
    }

    private static void hookMock(ClassLoader cl) throws Throwable {
        try {
            XposedBridge.hookAllMethods(Location.class, "isFromMockProvider",
                    XC_MethodReplacement.returnConstant(false));
        } catch (Throwable t) {
            log("hook Location.isFromMockProvider fail " + t);
        }
        try {
            XposedBridge.hookAllMethods(Location.class, "isMock",
                    XC_MethodReplacement.returnConstant(false));
        } catch (Throwable t) {
            // API < 31 没有该方法
        }
        try {
            Class<?> style = XposedHelpers.findClass("com.amap.api.location.AMapLocationClientOption", cl);
            XposedBridge.hookAllMethods(style, "setMockEnable", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0) {
                        param.args[0] = Boolean.TRUE;
                    }
                }
            });
            log("hooked AMapLocationClientOption.setMockEnable");
        } catch (Throwable t) {
            log("hook setMockEnable fail " + t);
        }
    }

    private static void hookManager(ClassLoader cl) throws Throwable {
        final Class<?> mgr = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.utils.sport.PluginableLocationManager", cl);

        XposedBridge.hookAllConstructors(mgr, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                log("PluginableLocationManager constructed");
                SpoofEngine.onManagerCreated(param.thisObject);
            }
        });

        // 拦掉真实 AMap 回调（只放过注入线程自己调用的 21 参数 OooOo0o）
        XposedBridge.hookAllMethods(mgr, "OooOo0o", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args != null && param.args.length == 21 && !SpoofEngine.isInjecting()) {
                    param.setResult(null);
                }
            }
        });

        XposedBridge.hookAllMethods(mgr, "onDestroy", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                SpoofEngine.onManagerDestroyed(param.thisObject);
            }
        });
        log("hooked PluginableLocationManager");
    }

    private static void hookSteps(ClassLoader cl) throws Throwable {
        Class<?> stepCount = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.utils.sport.plugin.OooOo00", cl);
        XposedBridge.hookAllMethods(stepCount, "OooO", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    Object fusion = XposedHelpers.getObjectField(param.thisObject, "OooO00o");
                    SpoofEngine.onStepManagerCreated(fusion);
                    log("step fusion captured " + fusion);
                } catch (Throwable t) {
                    log("capture step fusion fail " + t);
                }
            }
        });

        // 7.4.31 的步数计算类 o00o000.OooOOOO：
        //   OooO00o() 计算步数；OooO0o(int)/OooO0o0(int)/OooO0oO(int) 接收真实 sensor 步数回调。
        // 在计算前注入我们的累计计数，并屏蔽真实 sensor 回调，让步频完全由模块控制。
        try {
            Class<?> stepCalc = XposedHelpers.findClass("o00o000.OooOOOO", cl);
            StringBuilder sm = new StringBuilder();
            for (Method m : stepCalc.getDeclaredMethods()) {
                sm.append(m.getName()).append('(');
                for (Class<?> pt : m.getParameterTypes()) sm.append(pt.getSimpleName()).append(',');
                sm.append(") ");
            }
            log("stepCalc methods: " + sm);
            // 每次 new 步数计算对象都记录当前实例（开跑时 App 会新建对象）
            XposedBridge.hookAllConstructors(stepCalc, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    SpoofEngine.onStepCalcSeen(param.thisObject);
                }
            });
            // 在计算/上报方法被调用时也刷新一下当前实例，避免绑定到旧对象
            for (final String m : new String[]{"OooO0O0", "OooOOOo", "OooO00o",
                    "OooOO0o", "OooOO0O", "OooO0oo"}) {
                XposedBridge.hookAllMethods(stepCalc, m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        SpoofEngine.onStepCalcSeen(param.thisObject);
                    }
                });
            }
            // 屏蔽真实 sensor 步数回调（count / detector），只保留模块注入的步数
            for (final String m : new String[]{"OooO0o", "OooO0o0"}) {
                XposedBridge.hookAllMethods(stepCalc, m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (SpoofEngine.blockRealStepCallback()) param.setResult(null);
                    }
                });
                log("hooked step callback block " + m);
            }
            log("hooked step calc " + stepCalc.getName());
        } catch (Throwable t) {
            log("hook step calc fail " + t);
        }
    }

    private static void hookNewManagers(ClassLoader cl) throws Throwable {
        final Class<?> factory = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.utils.sport.OooO0O0", cl);
        XposedHelpers.findAndHookMethod(factory, "OooO00o", android.content.Context.class, int.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object mgr = param.getResult();
                        log("new manager factory i=" + param.args[1] + " -> "
                                + (mgr != null ? mgr.getClass().getName() : "null"));
                        if (mgr != null) SpoofEngine.onManagerCreated(mgr);
                    }
                });
        for (String cn : new String[]{
                "com.zjwh.android_wh_physicalfitness.utils.sport.OooOOO0",
                "com.zjwh.android_wh_physicalfitness.utils.sport.OooOOO",
                "com.zjwh.android_wh_physicalfitness.utils.sport.OooOO0O",
                "com.zjwh.android_wh_physicalfitness.utils.sport.OooO0o"}) {
            try {
                Class<?> c = XposedHelpers.findClass(cn, cl);
                XposedBridge.hookAllMethods(c, "OooOo0o", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length == 21 && !SpoofEngine.isInjecting()) {
                            param.setResult(null);
                        }
                    }
                });
            } catch (Throwable t) {
                log("hook newmgr " + cn + " fail " + t);
            }
        }
        // 屏蔽新引擎的围栏挂载与 10s 分段分析挂载
        try {
            Class<?> fenceCls = XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.utils.sport.OooO0OO", cl);
            Class<?> analysisCls = XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.utils.sport.OooO00o", cl);
            for (String cn : new String[]{
                    "com.zjwh.android_wh_physicalfitness.utils.sport.OooOOO0",
                    "com.zjwh.android_wh_physicalfitness.utils.sport.OooOOO",
                    "com.zjwh.android_wh_physicalfitness.utils.sport.OooOO0O",
                    "com.zjwh.android_wh_physicalfitness.utils.sport.OooO0o"}) {
                try {
                    Class<?> c = XposedHelpers.findClass(cn, cl);
                    try {
                        XposedHelpers.findAndHookMethod(c, "OooOo", fenceCls, noop());
                        log("no-geofence " + c.getSimpleName());
                    } catch (Throwable t) { }
                    try {
                        XposedHelpers.findAndHookMethod(c, "OooOOO", analysisCls, noop());
                        log("no-analysis " + c.getSimpleName());
                    } catch (Throwable t) { }
                } catch (Throwable t) { }
            }
        } catch (Throwable t) {
            log("neutralize fence/analysis fail " + t);
        }
        log("hooked new managers");
    }

    /** 地图自带的“我的位置”蓝点改为由虚拟坐标驱动，不再显示真实定位。 */
    private static void hookMapLocation(ClassLoader cl) throws Throwable {
        Class<?> amap = XposedHelpers.findClass("com.amap.api.maps.AMap", cl);
        XposedBridge.hookAllMethods(amap, "setMyLocationEnabled", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    boolean on = param.args != null && param.args.length > 0
                            && Boolean.TRUE.equals(param.args[0]);
                    if (on) SpoofEngine.attachFakeMapSource(param.thisObject, cl);
                } catch (Throwable t) {
                    log("map location hook fail " + t);
                }
            }
        });
        // App 默认 myLocationType=4 会用罗盘旋转；自带蓝点内部还有 1s 位置动画，
        // 20Hz 推流会让它的动画不断被重置而明显落后路线。
        // 处理：内置蓝点改成透明+仅首次居中(1)，真正的定位箭头和镜头由 fuck-sportWorld 自己的 Marker 以 20Hz 直接驱动。
        Object transparentIcon = null;
        try {
            Class<?> bdf = XposedHelpers.findClass("com.amap.api.maps.model.BitmapDescriptorFactory", cl);
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(1, 1,
                    android.graphics.Bitmap.Config.ARGB_8888);
            transparentIcon = XposedHelpers.callStaticMethod(bdf, "fromBitmap", bmp);
        } catch (Throwable t) {
            log("make transparent icon fail " + t);
        }
        final Object trans = transparentIcon;
        try {
            XposedBridge.hookAllMethods(amap, "setMyLocationStyle", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                            XposedHelpers.callMethod(param.args[0], "myLocationType", 1);
                            if (trans != null) XposedHelpers.callMethod(param.args[0], "myLocationIcon", trans);
                        }
                    } catch (Throwable t) {
                        log("force myLocationStyle fail " + t);
                    }
                }
            });
            log("hooked AMap my-location style -> hidden builtin + own 20Hz marker");
        } catch (Throwable t) {
            log("hook setMyLocationStyle fail " + t);
        }
        log("hooked AMap my-location source");
    }

    /** 点击开跑后的倒计时结束点：等路线初始化完成再放行真正的开跑动作。 */
    private static void hookStartGate(ClassLoader cl) {
        for (String cn : new String[]{
                "com.zjwh.android_wh_physicalfitness.mvi.sport.CreditRunPIml",
                "com.zjwh.android_wh_physicalfitness.mvi.sport.RunFreePImpl"}) {
            try {
                Class<?> c = XposedHelpers.findClass(cn, cl);
                XposedBridge.hookAllMethods(c, "setStartAndFivePoint", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            if (SpoofEngine.deferStartIfNeeded(param.method, param.thisObject, param.args)) {
                                param.setResult(null);
                            }
                        } catch (Throwable t) {
                            log("start gate hook fail " + t);
                        }
                    }
                });
                log("hooked start gate " + cn.substring(cn.lastIndexOf('.') + 1));
            } catch (Throwable t) {
                log("hook start gate " + cn + " fail " + t);
            }
        }
    }

    private static android.view.View precomputeOverlay;
    private static android.view.ViewGroup precomputeOverlayParent;

    /** 计算路线时显示全屏遮罩 loading，告诉用户正在准备。 */
    static void showPrecomputeOverlay(final Object fragment) {
        try {
            Object act = null;
            for (String gm : new String[]{"getActivity", "requireActivity"}) {
                try { act = XposedHelpers.callMethod(fragment, gm); } catch (Throwable ignored) {}
                if (act instanceof android.app.Activity) break;
                act = null;
            }
            if (!(act instanceof android.app.Activity)) return;
            final android.app.Activity activity = (android.app.Activity) act;
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (precomputeOverlay != null) return;
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        android.content.Context ctx = activity;
                        android.widget.FrameLayout root = new android.widget.FrameLayout(ctx);
                        root.setBackgroundColor(0xCC000000);
                        root.setClickable(true);
                        root.setFocusable(true);
                        android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
                        box.setOrientation(android.widget.LinearLayout.VERTICAL);
                        box.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
                        android.widget.ProgressBar pb = new android.widget.ProgressBar(ctx);
                        pb.setIndeterminate(true);
                        android.widget.TextView tv = new android.widget.TextView(ctx);
                        tv.setText("正在规划路线，请稍候…");
                        tv.setTextColor(0xFFFFFFFF);
                        tv.setTextSize(18f);
                        tv.setGravity(android.view.Gravity.CENTER);
                        box.addView(pb, new android.widget.LinearLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
                        box.addView(tv, new android.widget.LinearLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
                        root.addView(box, new android.widget.FrameLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.Gravity.CENTER));
                        android.view.ViewGroup decor = (android.view.ViewGroup) activity.getWindow().getDecorView();
                        decor.addView(root, new android.view.ViewGroup.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
                        precomputeOverlay = root;
                        precomputeOverlayParent = decor;
                        log("precompute overlay shown");
                    } catch (Throwable t) {
                        log("show overlay fail " + t);
                    }
                }
            });
        } catch (Throwable t) {
            log("showPrecomputeOverlay fail " + t);
        }
    }

    /** 路线算完、放行开跑前移除全屏遮罩。 */
    public static void hidePrecomputeOverlay() {
        try {
            final android.view.View v = precomputeOverlay;
            final android.view.ViewGroup parent = precomputeOverlayParent;
            precomputeOverlay = null;
            precomputeOverlayParent = null;
            if (v != null && parent != null) {
                parent.post(new Runnable() {
                    @Override public void run() { try { parent.removeView(v); } catch (Throwable ignored) {} }
                });
            }
        } catch (Throwable ignored) {}
    }

    /** 点击“开始跑步”后、真正拉起跑步页/开始跑步动作之前，先预先把路线算好。 */
    private static void hookPrecompute(ClassLoader cl) {
        try {
            Class<?> frag = XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.mvi.home.run.RunCreditFragment", cl);
            StringBuilder names = new StringBuilder();
            for (Method m : frag.getDeclaredMethods()) {
                if (m.getName().contains("jump") || m.getName().contains("preposition")
                        || m.getName().contains("startSport") || m.getName().contains("Policy")) {
                    names.append(m.getName()).append('(').append(m.getParameterTypes().length).append(") ");
                }
            }
            log("creditFrag methods: " + names);
            for (final String name : new String[]{"jump2Sport", "prepositionService"}) {
                try {
                    XposedBridge.hookAllMethods(frag, name, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object[] a = param.args;
                                String sp = null, fp = null;
                                int policy = 0;
                                if (a != null) {
                                    if (a.length > 0 && a[0] instanceof Integer) policy = (Integer) a[0];
                                    for (Object o : a) {
                                        if (!(o instanceof String)) continue;
                                        String str = (String) o;
                                        String t = str.trim();
                                        if (t.startsWith("{") && t.contains("lat") && sp == null) sp = str;
                                        else if (t.startsWith("[") && fp == null) fp = str;
                                    }
                                    // jump2Sport(int policy, String runes, String startPoint, String fivePoints,...)
                                    if ((sp == null || fp == null) && a.length >= 4
                                            && a[2] instanceof String && a[3] instanceof String) {
                                        sp = (String) a[2];
                                        fp = (String) a[3];
                                    }
                                }
                                if (sp != null && fp != null && sp.trim().startsWith("{")) {
                                    SpoofEngine.prefetchRoute(sp, fp, policy);
                                    if (SpoofEngine.deferStartIfNeeded(param.method, param.thisObject, param.args)) {
                                        log("precompute: holding " + name + " until route ready");
                                        showPrecomputeOverlay(param.thisObject);
                                        param.setResult(null);
                                    }
                                } else {
                                    log("precompute: " + name + " args without start/fivePoints");
                                }
                            } catch (Throwable t) {
                                log("precompute hook fail " + t);
                            }
                        }
                    });
                    log("hooked precompute " + name);
                } catch (Throwable t) {
                    log("hook precompute " + name + " fail " + t);
                }
            }
        } catch (Throwable t) {
            log("hookPrecompute fail " + t);
        }
    }

    private static void hookInitExtra(ClassLoader cl) throws Throwable {
        Class<?> credit = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.mvi.sport.CreditRunPIml", cl);
        XposedBridge.hookAllMethods(credit, "initExtra", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                SpoofEngine.onPresenterInit(param.thisObject, "credit");
            }
        });
        try {
            Class<?> free = XposedHelpers.findClass(
                    "com.zjwh.android_wh_physicalfitness.mvi.sport.RunFreePImpl", cl);
            XposedBridge.hookAllMethods(free, "initExtra", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    SpoofEngine.onPresenterInit(param.thisObject, "free");
                }
            });
        } catch (Throwable t) {
            log("hook RunFreePImpl initExtra fail " + t);
        }
        log("hooked initExtra");
    }

    private static void hookStartRun(ClassLoader cl) throws Throwable {
        Class<?> creditVm = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.mvi.sport.credit.CreditRunViewModel", cl);
        XposedBridge.hookAllMethods(creditVm, "startRun", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Object[] a = param.args;
                if (a != null && a.length == 7) {
                    try {
                        SpoofEngine.onStartRun(
                                (Integer) a[0], (String) a[1], (String) a[2],
                                (Integer) a[5], (Integer) a[6]);
                    } catch (Throwable t) {
                        log("onStartRun parse fail " + t);
                    }
                }
            }
        });

        Class<?> outdoorVm = XposedHelpers.findClass(
                "com.zjwh.android_wh_physicalfitness.mvi.sport.outdoor.OutdoorRunViewModel", cl);
        XposedBridge.hookAllMethods(outdoorVm, "startRun", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Object[] a = param.args;
                if (a != null && a.length == 1 && a[0] instanceof String) {
                    SpoofEngine.onOutdoorStart((String) a[0]);
                }
            }
        });
        log("hooked startRun");
    }
}
