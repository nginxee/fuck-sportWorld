// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.runmod.xposed;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 虚拟跑步数据引擎（新引擎 utils.sport.OooO*）。
 *
 * 路线：
 *   1. 从本人起点出发；
 *   2. 随机跑：每次先看离当前位置最近的未完成点，用步行路网算真实路线长度并挑最小的；
 *      若 OSRM 把某个点吸到不可达的路段（极近的点却绕几百米），就在点位附近
 *      20/40/60m 找可达的路侧吸附点，路侧路线 + 短连接线，拒绝离谱绕路；
 *      直到 5 个点全部经过（路网 sane 的最先选，绝不会漏点）；
 *   3. 顺序跑仍按 position；
 *   4. 每段走 OSM 步行路网折线，绝不直线连点；
 *   5. 五个点都跑完后里程不够再沿原路网折返；
 *   6. 配速/步频落在正常人区间（约 5'30"~7'00"/km，步频约 160~175），
 *      横向自然摆动 + 小抖动 + 平滑起伏，像人跑的轨迹。
 */
public final class SpoofEngine {
    private static final String TAG = "fuck-sportWorld";
    private static final long TICK_MS = 50L;

    // 正常人配速/步频区间
    private static final double TARGET_PACE = 5.85;   // min/km，约 5'51"
    private static final double FAST_PACE = 5.33;     // 约 5'20"（上限，不追 4 分配）
    private static final double SLOW_PACE = 7.5;      // 约 7'30"（下限）
    private static final double TARGET_CADENCE = 160.0;
    private static final double MIN_CADENCE = 145.0;
    private static final double MAX_CADENCE = 180.0;

    private static Context appCtx;
    private static Handler handler;
    private static Object manager;
    private static Method injectMethod;
    private static volatile boolean injecting = false;
    private static volatile boolean active = false;
    private static volatile boolean routeReady = false;
    private static volatile boolean routeBuilding = false;
    private static volatile boolean routeRebuildPending = false;
    private static long lastStepInjectMs = 0L;
    private static volatile Object stepCalcObj = null;
    private static String routeKey = null;
    private static double speedWavePhase = 0.0;
    private static long slowUntilMs = 0L;
    private static long fastUntilMs = 0L;
    private static double baseCadence = 160.0;
    private static double reportedCadence = 160.0;
    private static double cadenceNoise = 0.0;
    private static double cadenceWavePhase = 0.0;
    // 高级运动模型状态：OU 均值回复过程、加速度限制、坡道/过弯减速、相关 GPS 误差
    private static double effortOU = 0.0;
    private static double effortAccel = 0.0;
    private static double surgeLevel = 0.0;
    private static double gpsN = 0.0, gpsE = 0.0;
    private static double multipathLevel = 0.0, mpAngle = 0.0;
    private static double routeDist = 0.0;
    private static double hillPhase1 = 0.0, hillPhase2 = 0.0;
    private static double cadOU = 0.0;
    // ── 生理/生物力学模型 + 20Hz 实时状态 ──
    private static double modelT = 0.0;
    private static double routeLengthM = 0.0;
    private static double csSpeed = 2.85;
    private static double cpPower = 10.26;
    private static double wPrimeCap = 85.0;
    private static double wBalance = 85.0;
    private static double vo2Slow = 0.0;
    private static double speedIntegral = 0.0;
    private static double effortFast = 0.0;
    private static double speedWavePhase2 = 0.0;
    private static double fartlekOU = 0.0;
    private static int pacingProfile = 0;
    private static double cornerCut = 0.0;
    private static double swayPhase = 0.0;
    private static double gpsSlowN = 0.0, gpsSlowE = 0.0;
    private static double gpsFastN = 0.0, gpsFastE = 0.0;
    private static double gpsAcc = 6.0;
    private static double obsLat = 0.0, obsLng = 0.0;
    private static double officialLat = 0.0, officialLng = 0.0;
    private static long lastEmitSec = -1L;
    private static long prevTickMs = 0L;
    private static double prevOfficialLat = 0.0, prevOfficialLng = 0.0;
    private static android.graphics.Bitmap ownArrowBmp = null;
    private static int ownMarkerW = 240, ownMarkerH = 160, ownArrowH = 96;
    private static Class<?> ownBdfCls = null;
    private static float ownLastDrawBearing = -9999f;
    private static String ownLastLabel = "";
    private static long ownLastIconMs = 0L;
    // 自己维护的高频率定位箭头（绕开高德内置蓝点的 1s 动画，避免 20Hz 推流时落后路线）
    private static Object ownMarker = null;
    private static Object ownMarkerMap = null;
    private static final java.util.List<Object[]> ownMarkerList = new java.util.ArrayList<>();
    private static Class<?> ownLatLngCls = null;
    private static Class<?> ownCamCls = null;
    private static float ownLastRot = -9999f;
    private static boolean ownMarkerWarned = false;
    private static long lastVisualMs = 0L;
    private static long lastEmitMs = 0L;
    private static long lastModelLogMs = 0L;
    private static double modelGrade = 0.0;
    private static double modelTurn = 0.0;
    private static double modelFatigue = 0.0;
    private static double modelVo2 = 0.0;

    private static String startPointJson;
    private static String fivePointsJson;
    private static int serviceType = 7;
    private static int selDistance = 2000;
    private static int selMinRunTime = 0;
    private static boolean randomMode = true;

    // 规则区间（app 下发）
    private static double paceTop = 3.0;
    private static double paceBottom = 15.0;
    private static int stepTop = 200;
    private static int stepBottom = 120;
    private static volatile double stepRate = 2.67;   // steps/sec（可小数，累积）
    private static double stepAcc = 0.0;
    // 7.4.31 动态步频注入：manager 字段反射找到 fusion，按字段结构(类型序)定位 count/detector/total
    private static Object fusionObj;
    private static Field fusionCountField, fusionDetectorField, fusionTotalField;
    private static int stepDynTicks = 0;
    private static boolean stepDynWarned = false;
    private static final long STEP_DYN_MS = 1000L;
    private static final Runnable stepRunnable = new Runnable() {
        @Override public void run() {
            if (!active) return;
            if (!userPaused) stepDynTick();
            Handler h = handler;
            if (h != null && active) h.postDelayed(this, STEP_DYN_MS);
        }
    };

    // 路线状态
    private static volatile List<double[]> waypoints = new ArrayList<>();
    private static int segIdx = 0;
    private static double pathLat, pathLng;
    private static double lastInjLat, lastInjLng;
    private static boolean hasLast = false;
    private static long lastInjectMs = 0L;
    private static long lastInjectSaveMs = 0L;
    // 开跑门控：引擎初始化（路线）未就绪时先扣住 setStartAndFivePoint
    private static volatile boolean startGateHeld = false;
    private static volatile long startGateSince = 0L;
    private static volatile boolean routeFailed = false;
    // 地图“我的位置”图层：改为由虚拟点驱动，屏蔽真实定位显示
    private static Object mapLocationSource;
    private static Object mapLocationListener;
    private static Method mapListenerOnChanged;
    private static boolean mapLocWarned = false;
    private static final java.util.Set<Class<?>> locBlockHooked = new java.util.HashSet<>();
    private static double baseSpeed = 2.85;
    private static double reportedSpeed = 2.85;   // 对外上报的平滑速度（配速显示用）
    private static double speedNoise = 0.0;
    private static double drift = 0.0;
    private static double altitude = 48.0;
    private static double lastHeading = 0.0;
    private static int emitted = 0;
    private static boolean stepWarned = false;
    private static boolean endLogged = false;

    // 断跑续传
    private static boolean userPaused = false;
    private static boolean routeExhausted = false;
    private static boolean resuming = false;
    private static int runSportType = 1;
    private static final long STATE_MAX_AGE_MS = 12L * 3600_000L;

    private static final Random RND = new Random();
    private static final SimpleDateFormat TIME_FMT =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
    private static final SimpleDateFormat LOG_TIME =
            new SimpleDateFormat("HH:mm:ss", Locale.US);

    private SpoofEngine() {}

    public static void setContext(Context c) { appCtx = c; }

    private static void log(String m) {
        String s = LOG_TIME.format(new Date()) + " " + m;
        XposedBridge.log(TAG + ": " + m);
        Context ctx = appCtx;
        if (ctx == null) return;
        try {
            synchronized (SpoofEngine.class) {
                File f = new File(ctx.getFilesDir(), "runmod.log");
                if (f.length() > 400_000L) {
                    try (FileOutputStream t = new FileOutputStream(f, false)) { t.write('\n'); }
                }
                try (FileOutputStream os = new FileOutputStream(f, true)) {
                    os.write((s + "\n").getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Throwable ignored) {}
    }

    private static String f6(double v) { return String.format(Locale.US, "%.6f", v); }
    private static String f2(double v) { return String.format(Locale.US, "%.2f", v); }

    public static boolean isInjecting() { return injecting; }

    // ───────────────────── 启动参数 ─────────────────────

    public static void onPresenterInit(Object presenter, String tag) {
        try {
            String sp = (String) XposedHelpers.getObjectField(presenter, "mStartPointStr");
            String fp = (String) XposedHelpers.getObjectField(presenter, "mFivePointsStr");
            int sd = XposedHelpers.getIntField(presenter, "mSelDistance");
            int sm = XposedHelpers.getIntField(presenter, "mSelMinRunTime");
            int st = XposedHelpers.getIntField(presenter, "mServiceType");
            int sportT = XposedHelpers.getIntField(presenter, "mSportType");
            runSportType = sportT;
            try { paceTop = XposedHelpers.getDoubleField(presenter, "mSpeedTop"); } catch (Throwable ignored) {}
            try { paceBottom = XposedHelpers.getDoubleField(presenter, "mSpeedBottom"); } catch (Throwable ignored) {}
            try { stepTop = XposedHelpers.getIntField(presenter, "mStepTop"); } catch (Throwable ignored) {}
            try { stepBottom = XposedHelpers.getIntField(presenter, "mStepBottom"); } catch (Throwable ignored) {}

            String cn = presenter.getClass().getSimpleName();
            randomMode = !cn.contains("Sequence");
            if (paceTop <= 0.5 || paceTop > 20) paceTop = 3.0;
            if (paceBottom <= paceTop) paceBottom = 15.0;
            if (stepTop <= 0) stepTop = 200;
            if (stepBottom <= 0) stepBottom = 120;

            double cad = (stepBottom + stepTop) / 2.0;
            cad = Math.max(MIN_CADENCE, Math.min(MAX_CADENCE, cad));
            if (cad < stepBottom) cad = stepBottom;
            if (cad > stepTop) cad = stepTop;
            baseCadence = cad;
            reportedCadence = cad;
            cadenceNoise = 0.0;
            cadenceWavePhase = RND.nextDouble() * Math.PI * 2.0;
            stepRate = cad / 60.0;
            stepAcc = 0.0;

            log("presenter init (" + tag + ") cls=" + cn + " st=" + st + " sportType=" + sportT
                    + " selDist=" + sd + " selMin=" + sm
                    + " paceRule=[" + f2(paceTop) + "," + f2(paceBottom) + "]"
                    + " cadenceRule=[" + stepBottom + "," + stepTop + "]"
                    + " stepRate=" + f2(stepRate) + "/s (" + Math.round(stepRate * 60) + "/min)"
                    + " spLen=" + (sp != null ? sp.length() : -1)
                    + " fpLen=" + (fp != null ? fp.length() : -1));

            if (sp == null || sp.isEmpty()) {
                log("presenter init: startPoint empty, skip route");
                return;
            }
            int sdEffRaw = sd > 0 ? sd : 2000;
            int smEffRaw = Math.max(0, sm);
            serviceType = st > 0 ? st : 7;
            String key = makeRouteKey(sp, fp, sdEffRaw, smEffRaw, randomMode);
            startPointJson = sp;
            fivePointsJson = fp;
            selDistance = sdEffRaw;
            selMinRunTime = smEffRaw;
            if (routeKey != null && key.equals(routeKey)) {
                if (routeReady && !routeExhausted) {
                    log("presenter init reuse route (prefetched/current) seg=" + segIdx);
                    return;
                }
                if (routeBuilding) {
                    log("presenter init waits for building prefetched route");
                    return;
                }
            }
            // 断跑续传：参数/点位一致且状态新鲜时，直接恢复上次的路线与进度，不重新算路
            if (tryResume(sp, fp, sdEffRaw, smEffRaw)) { routeKey = key; return; }
            routeKey = key;
            routeExhausted = false;
            userPaused = false;
            resuming = false;
            startRouteBuildAsync();
        } catch (Throwable t) {
            log("onPresenterInit fail " + t);
        }
    }

    public static void onStartRun(int st, String sp, String fp, int selDist, int selMin) {
        serviceType = st;
        startPointJson = sp;
        fivePointsJson = fp;
        selDistance = selDist > 0 ? selDist : 2000;
        selMinRunTime = Math.max(0, selMin);
        routeKey = makeRouteKey(sp, fp, selDistance, selMinRunTime, randomMode);
        log("onStartRun type=" + st + " selDist=" + selDistance + " selMin=" + selMinRunTime);
        startRouteBuildAsync();
    }

    public static void onOutdoorStart(String sp) {
        serviceType = 7;
        startPointJson = sp;
        fivePointsJson = null;
        selDistance = 2000;
        selMinRunTime = 0;
        routeKey = makeRouteKey(sp, null, selDistance, selMinRunTime, randomMode);
        log("onOutdoorStart");
        startRouteBuildAsync();
    }

    // ───────────────────── manager / step 生命周期 ─────────────────────

    public static void onManagerCreated(Object m) {
        manager = m;
        injectMethod = findInjectMethod(m.getClass());
        hookLocationCallbackBlockers(m.getClass());
        log("manager captured cls=" + m.getClass().getSimpleName()
                + " injectMethod=" + (injectMethod != null));
        if (injectMethod == null) return;
        active = true;
        endLogged = false;
        lastStepInjectMs = 0L;
        stepAcc = 0.0;
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        discoverFusion(m);
        handler.removeCallbacks(stepRunnable);
        stepAcc = 0.0;
        handler.postDelayed(stepRunnable, STEP_DYN_MS);
        handler.removeCallbacks(tickRunnable);
        handler.postDelayed(tickRunnable, TICK_MS);
    }

    public static void onManagerDestroyed(Object m) {
        if (m == manager) {
            if (routeReady && !routeExhausted) saveState("mgrDestroy");
            active = false;
            manager = null;
            if (handler != null) { handler.removeCallbacks(tickRunnable); handler.removeCallbacks(stepRunnable); }
            hideOwnMarkers();
            log("manager destroyed, stop injection");
        }
    }

    /** 沿 manager 类继承链屏蔽外部真实定位回调（仅放行本模块自己注入的 21 参调用）。 */
    private static void hookLocationCallbackBlockers(Class<?> cls) {
        try {
            Class<?> k = cls;
            while (k != null && k != Object.class && k.getName().startsWith("com.zjwh")) {
                boolean fresh;
                synchronized (locBlockHooked) {
                    fresh = locBlockHooked.add(k);
                }
                if (fresh) {
                    try {
                        XposedBridge.hookAllMethods(k, "OooOo0o", new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (param.args != null && param.args.length == 21 && !isInjecting()) {
                                    param.setResult(null);
                                }
                            }
                        });
                    } catch (Throwable t) { log("block real loc " + k.getSimpleName() + " fail " + t); }
                }
                k = k.getSuperclass();
            }
        } catch (Throwable t) {
            log("hookLocationCallbackBlockers fail " + t);
        }
    }

    // ───────────── 开跑门控：等程序（路线）初始化完成再放行 setStartAndFivePoint ─────────────

    public static boolean isRouteReadyNow() {
        return routeReady;
    }

    /**
     * 若路线还未准备好，则扣住本次 setStartAndFivePoint，等 routeReady（或超时/失败）后在主线程补执行原方法。
     * 返回 true 表示调用方需要跳过原方法（已接管）。
     */
    public static boolean deferStartIfNeeded(Object methodObj, Object presenter, Object[] args) {
        if (routeReady) return false;
        if (startGateHeld) {
            log("start gate: already holding, drop duplicate start call");
            return true;
        }
        startGateHeld = true;
        startGateSince = System.currentTimeMillis();
        final long t0 = startGateSince;
        final java.lang.reflect.Member m = (java.lang.reflect.Member) methodObj;
        final Object p = presenter;
        final Object[] a = args;
        log("start gate: hold start; route not ready (building=" + routeBuilding + ")");
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (true) {
                        long waited = System.currentTimeMillis() - t0;
                        if (routeReady && !routeBuilding) break;
                        if (waited > 45000L) {
                            log("start gate: timeout after " + waited + "ms, release anyway");
                            break;
                        }
                        if (routeFailed && waited > 1500L) {
                            log("start gate: route build failed, release after " + waited + "ms");
                            break;
                        }
                        if (!routeBuilding && !routeReady && waited > 8000L) {
                            log("start gate: no route build running, release after " + waited + "ms");
                            break;
                        }
                        Thread.sleep(100L);
                    }
                    final long waited = System.currentTimeMillis() - t0;
                    final boolean ready = routeReady;
                    log("start gate: release start after " + waited + "ms ready=" + ready);
                    postMain(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Hooks.hidePrecomputeOverlay();
                                XposedBridge.invokeOriginalMethod(m, p, a);
                            } catch (Throwable e) {
                                log("start gate invoke original fail " + e);
                            } finally {
                                startGateHeld = false;
                            }
                        }
                    });
                } catch (Throwable e) {
                    log("start gate wait fail " + e);
                }
            }
        }, "fuckSportWorldStartGate");
        t.setDaemon(true);
        t.start();
        return true;
    }

    private static void postMain(Runnable r) {
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        handler.post(r);
    }

    // ───────────── 地图“我的位置”图层：虚拟定位驱动，屏蔽真实位置 ─────────────

    public static void attachFakeMapSource(Object aMap, ClassLoader cl) {
        try {
            if (mapLocationSource == null) {
                Class<?> srcCls = Class.forName("com.amap.api.maps.LocationSource", false, cl);
                Class<?> listenerCls = Class.forName(
                        "com.amap.api.maps.LocationSource$OnLocationChangedListener", false, cl);
                mapListenerOnChanged = listenerCls.getMethod(
                        "onLocationChanged", android.location.Location.class);
                mapLocationSource = java.lang.reflect.Proxy.newProxyInstance(
                        cl, new Class<?>[]{srcCls}, new java.lang.reflect.InvocationHandler() {
                            @Override
                            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                                String n = method.getName();
                                if ("activate".equals(n)) {
                                    mapLocationListener = (args != null && args.length > 0) ? args[0] : null;
                                    log("map my-location source activated");
                                    if (hasLast && mapLocationListener != null) {
                                        pushMapLocation(lastInjLat, lastInjLng, (float) lastHeading,
                                                reportedSpeed, altitude, 6f);
                                    }
                                    return null;
                                }
                                if ("deactivate".equals(n)) {
                                    mapLocationListener = null;
                                    return null;
                                }
                                if ("toString".equals(n)) return "FuckSportWorldFakeLocationSource";
                                if ("hashCode".equals(n)) return System.identityHashCode(proxy);
                                if ("equals".equals(n)) return args != null && args.length > 0 && proxy == args[0];
                                return null;
                            }
                        });
            }
            XposedHelpers.callMethod(aMap, "setLocationSource", mapLocationSource);
            initOwnMarker(aMap, cl);
        } catch (Throwable t) {
            if (!mapLocWarned) { mapLocWarned = true; log("attachFakeMapSource fail " + t); }
        }
    }

    public static void pushMapLocation(double lat, double lng, float bearing, double speed,
                                       double alt, float acc) {
        Object listener = mapLocationListener;
        Method mm = mapListenerOnChanged;
        if (listener == null || mm == null) return;
        try {
            android.location.Location loc = new android.location.Location("gps");
            loc.setLatitude(lat);
            loc.setLongitude(lng);
            loc.setTime(System.currentTimeMillis());
            loc.setSpeed((float) speed);
            loc.setBearing(bearing);
            loc.setAltitude(alt);
            loc.setAccuracy(acc);
            try { loc.setElapsedRealtimeNanos(android.os.SystemClock.elapsedRealtimeNanos()); } catch (Throwable ignored) {}
            mm.invoke(listener, loc);
        } catch (Throwable t) {
            if (!mapLocWarned) { mapLocWarned = true; log("pushMapLocation fail " + t); }
        }
    }

    /** 创建一个由 fuck-sportWorld 直接驱动的 Marker（20Hz setPosition + moveCamera，无内部动画滞后）。 */
    private static void initOwnMarker(Object aMap, ClassLoader cl) {
        for (Object[] ent : ownMarkerList) {
            if (ent[0] == aMap) return;
        }
        try {
            Class<?> optCls = Class.forName("com.amap.api.maps.model.MarkerOptions", false, cl);
            Class<?> llCls = Class.forName("com.amap.api.maps.model.LatLng", false, cl);
            Class<?> camCls = Class.forName("com.amap.api.maps.CameraUpdateFactory", false, cl);
            Class<?> bdfCls = Class.forName("com.amap.api.maps.model.BitmapDescriptorFactory", false, cl);
            Object opts = XposedHelpers.newInstance(optCls);
            XposedHelpers.callMethod(opts, "visible", false);
            try { XposedHelpers.callMethod(opts, "zIndex", 1000f); } catch (Throwable ignored) {}
            Object icon = null;
            try {
                Object app = null;
                try {
                    app = XposedHelpers.callStaticMethod(
                            XposedHelpers.findClass("android.app.ActivityThread", cl), "currentApplication");
                } catch (Throwable t1) { /* ignore */ }
                if (app == null) {
                    Class<?> aah = Class.forName("android.app.AndroidAppHelper", false, cl);
                    app = aah.getMethod("currentApplication").invoke(null);
                }
                android.content.Context ctx = (android.content.Context) app;
                int resId = ctx.getResources().getIdentifier("navi_arrow", "drawable", ctx.getPackageName());
                if (resId != 0) icon = XposedHelpers.callStaticMethod(bdfCls, "fromResource", resId);
                log("own marker icon navi_arrow resId=" + resId);
            } catch (Throwable t) { log("own marker icon resource fail " + t); }
            if (icon == null) {
                try { icon = XposedHelpers.callStaticMethod(bdfCls, "defaultMarker"); } catch (Throwable ignored) {}
            }
            if (icon != null) XposedHelpers.callMethod(opts, "icon", icon);
            // 从 navi_arrow 位图得到尺寸，自己绘制「旋转箭头 + 下方速度文字」的组合图标。
            try {
                if (icon != null) {
                    ownArrowBmp = (android.graphics.Bitmap) XposedHelpers.callMethod(icon, "getBitmap");
                    int aw = ownArrowBmp.getWidth();
                    int ah = ownArrowBmp.getHeight();
                    ownArrowH = ah;
                    ownMarkerW = Math.max(aw + 80, 260);
                    ownMarkerH = ah + 76;
                    ownBdfCls = bdfCls;
                    float anchorV = (ah / 2f) / (float) ownMarkerH;
                    XposedHelpers.callMethod(opts, "anchor", 0.5f, anchorV);
                }
            } catch (Throwable t) { log("prepare arrow bitmap fail " + t); }
            if (ownArrowBmp == null) {
                try { XposedHelpers.callMethod(opts, "anchor", 0.5f, 0.5f); } catch (Throwable ignored) {}
            }
            Object ll0 = XposedHelpers.newInstance(llCls, 0.0d, 0.0d);
            XposedHelpers.callMethod(opts, "position", ll0);
            Object marker = XposedHelpers.callMethod(aMap, "addMarker", opts);
            ownLatLngCls = llCls;
            ownCamCls = camCls;
            ownMarker = marker;
            ownMarkerMap = aMap;
            ownMarkerList.add(new Object[]{aMap, marker});
            ownLastRot = -9999f;
            log("own 20Hz marker ready, total maps=" + ownMarkerList.size());
        } catch (Throwable t) {
            log("initOwnMarker fail " + t);
            ownMarker = null;
            ownMarkerMap = null;
        }
    }

    /** 20Hz 视觉更新：直接 setPosition / setRotateAngle / moveCamera，不等高德内置动画。 */
    private static Object buildArrowLabelIcon(float bearing, double speed) {
        if (ownArrowBmp == null || ownBdfCls == null) return null;
        int W = ownMarkerW, H = ownMarkerH, ah = ownArrowH;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(W, H,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(bmp);
        int cx = W / 2, cy = ah / 2;
        c.save();
        c.translate(cx, cy);
        c.rotate(bearing);
        c.drawBitmap(ownArrowBmp, -ownArrowBmp.getWidth() / 2f, -ownArrowBmp.getHeight() / 2f, null);
        c.restore();
        String label = "v=" + String.format(java.util.Locale.US, "%.2f", speed) + "m/s";
        android.graphics.Paint txt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        txt.setTextAlign(android.graphics.Paint.Align.CENTER);
        txt.setTextSize(30f);
        txt.setFakeBoldText(true);
        txt.setColor(0xFFFFFFFF);
        android.graphics.Paint outline = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        outline.setTextAlign(android.graphics.Paint.Align.CENTER);
        outline.setTextSize(30f);
        outline.setFakeBoldText(true);
        outline.setStyle(android.graphics.Paint.Style.STROKE);
        outline.setStrokeWidth(7f);
        outline.setColor(0xE6000000);
        float tx = W / 2f, ty = ah + 8f + 30f;
        c.drawText(label, tx, ty, outline);
        c.drawText(label, tx, ty, txt);
        return XposedHelpers.callStaticMethod(ownBdfCls, "fromBitmap", bmp);
    }

    /** 20Hz 视觉更新：组合图标（随航向旋转的箭头 + 下方 v=..m/s 标签），直接 setPosition + moveCamera。 */
    public static void pushVisualMap(double lat, double lng, float bearing, double speed,
                                     double alt, float acc) {
        Class<?> llCls = ownLatLngCls;
        if (ownMarkerList.isEmpty() || llCls == null) return;
        Object ll = null, cu = null;
        try {
            ll = XposedHelpers.newInstance(llCls, lat, lng);
            if (ownCamCls != null) cu = XposedHelpers.callStaticMethod(ownCamCls, "newLatLng", ll);
        } catch (Throwable t) {
            if (!ownMarkerWarned) { ownMarkerWarned = true; log("pushVisualMap ll fail " + t); }
            return;
        }
        long now = System.currentTimeMillis();
        String label = "v=" + String.format(java.util.Locale.US, "%.2f", speed) + "m/s";
        boolean bearingChanged = Math.abs(bearing - ownLastDrawBearing) > 4.0f;
        boolean labelChanged = !label.equals(ownLastLabel);
        Object newIcon = null;
        if (ownArrowBmp != null && (bearingChanged || (labelChanged && now - ownLastIconMs >= 180L) || ownLastIconMs == 0L)) {
            try {
                newIcon = buildArrowLabelIcon(bearing, speed);
                ownLastDrawBearing = bearing;
                ownLastLabel = label;
                ownLastIconMs = now;
            } catch (Throwable t) {
                if (!ownMarkerWarned) { ownMarkerWarned = true; log("buildArrowLabelIcon fail " + t); }
            }
        }
        for (Object[] ent : ownMarkerList) {
            Object aMap = ent[0], marker = ent[1];
            try {
                XposedHelpers.callMethod(marker, "setVisible", true);
                XposedHelpers.callMethod(marker, "setPosition", ll);
                if (newIcon != null) XposedHelpers.callMethod(marker, "setIcon", newIcon);
                if (cu != null) XposedHelpers.callMethod(aMap, "moveCamera", cu);
            } catch (Throwable t) {
                if (!ownMarkerWarned) { ownMarkerWarned = true; log("pushVisualMap fail " + t); }
            }
        }
    }

    /** 离开跑步状态/回到大厅时，隐藏我们自绘的定位箭头和速度标签。 */
    public static void hideOwnMarkers() {
        for (Object[] ent : ownMarkerList) {
            Object marker = ent[1];
            try {
                XposedHelpers.callMethod(marker, "setVisible", false);
            } catch (Throwable ignored) {}
        }
    }

    public static void onStepManagerCreated(Object fusion) {
        // 步数注入统一在 beforeStepTick 里做
    }

    public static void beforeStepTick(Object fusion) {
        if (!active || fusion == null) return;
        try {
            stepAcc += stepRate;
            int inc = (int) stepAcc;
            stepAcc -= inc;
            if (inc > 0) {
                int c = XposedHelpers.getIntField(fusion, "OooO");
                int d = XposedHelpers.getIntField(fusion, "OooOO0");
                XposedHelpers.setIntField(fusion, "OooO", c + inc);
                XposedHelpers.setIntField(fusion, "OooOO0", d + inc);
            }
        } catch (Throwable t) {
            if (!stepWarned) {
                stepWarned = true;
                log("step inject fail " + t);
            }
        }
    }


    /** 在 manager 字段里反射找 fusion（含 10s 记录方法 (int,double,int,long)），并按字段类型序定位计数/total。 */
    private static long lastFusionScan = 0;

    private static void discoverFusion(Object m) {
        try {
            if (m == null) return;
            Class<?> k = m.getClass();
            while (k != null && k != Object.class) {
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    Object v = null;
                    try { f.setAccessible(true); v = f.get(m); } catch (Throwable t) { continue; }
                    if (v == null) continue;
                    if (tryBindFusion(v)) return;
                }
                k = k.getSuperclass();
            }
            long now = System.currentTimeMillis();
            if (now - lastFusionScan > 10000) {
                lastFusionScan = now;
                StringBuilder dbg = new StringBuilder();
                Class<?> kk = m.getClass();
                while (kk != null && kk != Object.class) {
                    for (Field f : kk.getDeclaredFields()) {
                        if (Modifier.isStatic(f.getModifiers())) continue;
                        Object v = null;
                        try { f.setAccessible(true); v = f.get(m); } catch (Throwable t) { }
                        if (dbg.length() < 600) {
                            dbg.append(f.getName()).append(':').append(f.getType().getName())
                                    .append(v == null ? "=null" : "->" + v.getClass().getName()).append(" | ");
                        }
                        if (v != null) describeCandidate(v, dbg);
                    }
                    kk = kk.getSuperclass();
                }
                log("fusionDyn scan: " + dbg);
            }
        } catch (Throwable t) {
            log("fusionDyn fail " + t);
        }
    }

    private static void describeCandidate(Object v, StringBuilder dbg) {
        try {
            Class<?> vc = v.getClass();
            String vn = vc.getName();
            if (vn.startsWith("java.") || vn.startsWith("android.") || vn.startsWith("kotlin.")) return;
            int ic = 0, lc = 0;
            for (Field of : vc.getDeclaredFields()) {
                if (of.getType() == int.class) ic++;
                else if (of.getType() == long.class) lc++;
            }
            if (ic < 3) return;
            StringBuilder m4 = new StringBuilder();
            for (Method mm : vc.getDeclaredMethods()) {
                Class<?>[] pt = mm.getParameterTypes();
                if (pt.length == 4) {
                    m4.append(mm.getName()).append('(');
                    for (Class<?> p : pt) m4.append(p.getSimpleName()).append(',');
                    m4.append(") ");
                }
            }
            dbg.append(" CAND ").append(vn).append(" int=").append(ic).append(" long=").append(lc)
                    .append(" m4=").append(m4);
        } catch (Throwable ignored) { }
    }

    private static boolean tryBindFusion(Object v) {
        try {
            Class<?> vc = v.getClass();
            String vn = vc.getName();
            if (vn.startsWith("java.") || vn.startsWith("android.") || vn.startsWith("kotlin.")) return false;
            Field[] fs = vc.getDeclaredFields();
            int intCount = 0, longIdx = -1;
            for (int i = 0; i < fs.length; i++) {
                if (fs[i].getType() == int.class) intCount++;
                if (fs[i].getType() == long.class && longIdx < 0) longIdx = i;
            }
            if (intCount < 6 || longIdx < 0 || longIdx + 2 >= fs.length) return false;
            boolean has4 = false;
            StringBuilder m4 = new StringBuilder();
            for (Method mm : vc.getDeclaredMethods()) {
                Class<?>[] pt = mm.getParameterTypes();
                if (pt.length == 4 && pt[0] == int.class && pt[1] == double.class) {
                    has4 = true;
                    m4.append(mm.getName()).append(' ');
                }
            }
            if (!has4) return false;
            Field countF = fs[0], totalF = fs[longIdx + 1], detF = fs[longIdx + 2];
            if (countF.getType() != int.class || totalF.getType() != int.class || detF.getType() != int.class) return false;
            countF.setAccessible(true); totalF.setAccessible(true); detF.setAccessible(true);
            fusionObj = v; fusionCountField = countF; fusionDetectorField = detF; fusionTotalField = totalF;
            StringBuilder sb = new StringBuilder();
            for (Field of : fs) sb.append(of.getName()).append(':').append(of.getType().getSimpleName()).append(' ');
            StringBuilder meths = new StringBuilder();
            for (Method mm : vc.getDeclaredMethods()) {
                Class<?>[] pt = mm.getParameterTypes();
                if (pt.length == 1 && pt[0] == int.class) meths.append(mm.getName()).append(' ');
            }
            log("fusionDyn cls=" + vn + " count=" + countF.getName() + " det=" + detF.getName()
                    + " total=" + totalF.getName() + " m4=" + m4 + " intMeths=" + meths + " layout=" + sb);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void stepDynTick() {
        try {
            if (stepCalcObj == null && manager != null) discoverFusion(manager);
            injectStepTimer();
        } catch (Throwable t) {
            if (!stepDynWarned) { stepDynWarned = true; log("stepDyn fail " + t); }
        }
    }

    /** 步数计算的真实 sensor 回调是否要屏蔽（屏蔽真实计步，只留本模块注入的步数）。 */
    public static boolean blockRealStepCallback() {
        return true;
    }

    /** 步数计算对象每次创建/被调用时记录当前实例（App 可能在每次开跑时 new 一个新的）。 */
    public static void onStepCalcSeen(Object calc) {
        if (calc != null && calc != stepCalcObj) {
            stepCalcObj = calc;
            lastStepInjectMs = 0L;
            stepAcc = 0.0;
            log("stepCalc instance bound: " + calc.getClass().getName());
        }
    }

    /** 1s 定时器注入：直接累加当前步数计算对象的 count / detector 累计值，由 App 每秒自行差分算步频。 */
    private static void injectStepTimer() {
        if (!active) return;
        Object calc = stepCalcObj;
        if (calc == null) return;
        long now = System.currentTimeMillis();
        double dt = lastStepInjectMs == 0L ? 1.0 : (now - lastStepInjectMs) / 1000.0;
        if (dt < 0.2) dt = 0.2;
        if (dt > 3.0) dt = 3.0;
        lastStepInjectMs = now;
        stepAcc += stepRate * dt;
        int inc = (int) stepAcc;
        stepAcc -= inc;
        if (inc <= 0) return;
        try {
            int c = XposedHelpers.getIntField(calc, "OooO");
            int d = XposedHelpers.getIntField(calc, "OooOO0");
            XposedHelpers.setIntField(calc, "OooO", c + inc);
            XposedHelpers.setIntField(calc, "OooOO0", d + inc);
            stepDynTicks++;
            if (stepDynTicks % 30 == 0) {
                log("stepTimer #" + stepDynTicks + " inc=" + inc
                        + " count=" + (c + inc) + " detector=" + (d + inc)
                        + " rate=" + f2(stepRate));
            }
        } catch (Throwable t) {
            if (!stepDynWarned) { stepDynWarned = true; log("step timer inject fail " + t); }
        }
    }

    /** 用解析后的坐标生成稳定 key：JSON 字符串格式细微差异（多一个空格等）不触发重算。 */
    private static String makeRouteKey(String sp, String fp, int sd, int sm, boolean rnd) {
        try {
            double[] s = parseStartPoint(sp);
            List<double[]> f = parseFivePointsRaw(fp);
            StringBuilder sb = new StringBuilder();
            sb.append(sd).append('|').append(sm).append('|').append(rnd ? 'R' : 'S').append('|');
            if (s != null) sb.append(String.format(Locale.US, "%.7f,%.7f", s[0], s[1]));
            sb.append('|');
            if (f != null) {
                List<String> pts = new ArrayList<>();
                for (double[] p : f) pts.add(String.format(Locale.US, "%.6f,%.6f", p[0], p[1]));
                Collections.sort(pts);
                sb.append(pts);
            }
            return sb.toString();
        } catch (Throwable t) {
            return sd + "|" + sm + "|" + rnd + "|" + sp + "|" + fp;
        }
    }

    /** 点击开始跑步时，提前把路线算好（放到 App 启动跑步页/开始动作之前）。 */
    public static void prefetchRoute(String sp, String fp, int policy) {
        try {
            if (sp == null || sp.isEmpty() || fp == null || fp.isEmpty()) return;
            int sd = selDistance > 0 ? selDistance : 2000;
            int sm = Math.max(0, selMinRunTime);
            boolean rnd = policy != 1;
            String key = makeRouteKey(sp, fp, sd, sm, rnd);
            if (routeKey != null && key.equals(routeKey) && (routeBuilding || routeReady)) {
                log("prefetch: same route already ready=" + routeReady + " building=" + routeBuilding);
                return;
            }
            if (routeBuilding) {
                log("prefetch: another route is building, keep it");
                return;
            }
            startPointJson = sp;
            fivePointsJson = fp;
            selDistance = sd;
            selMinRunTime = sm;
            randomMode = rnd;
            routeKey = key;
            routeExhausted = false;
            userPaused = false;
            resuming = false;
            log("prefetch route ahead policy=" + policy + " keyMatchPending routeKey set");
            startRouteBuildAsync();
        } catch (Throwable t) {
            log("prefetchRoute fail " + t);
        }
    }

    private static Method findInjectMethod(Class<?> c) {
        for (Method mm : c.getMethods()) {
            if ("OooOo0o".equals(mm.getName()) && mm.getParameterTypes().length == 21) return mm;
        }
        for (Method mm : c.getDeclaredMethods()) {
            if ("OooOo0o".equals(mm.getName()) && mm.getParameterTypes().length == 21) {
                try { mm.setAccessible(true); } catch (Throwable ignored) {}
                return mm;
            }
        }
        return null;
    }

    // ───────────────────── 路线生成 ─────────────────────

    // ───────────────────── 断跑续传（状态持久化） ─────────────────────

    private static File stateFile() {
        Context c = appCtx;
        return c == null ? null : new File(c.getFilesDir(), "runmod_resume.json");
    }

    private static String readFileText(File f) {
        try {
            FileInputStream is = new FileInputStream(f);
            try {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            } finally { try { is.close(); } catch (Throwable ignored) { } }
        } catch (Throwable t) { return null; }
    }

    /** 把当前 run 的路线/进度/参数写盘，进程被杀或断跑后可用于续传。 */
    private static void saveState(String reason) {
        lastInjectSaveMs = System.currentTimeMillis();
        try {
            File f = stateFile();
            if (f == null || !routeReady) return;
            List<double[]> wps = waypoints;
            if (wps == null || wps.size() < 2) return;
            JSONObject o = new JSONObject();
            o.put("savedAt", System.currentTimeMillis());
            o.put("start", startPointJson == null ? "" : startPointJson);
            o.put("five", fivePointsJson == null ? "" : fivePointsJson);
            o.put("serviceType", serviceType);
            o.put("sportType", runSportType);
            o.put("randomMode", randomMode);
            o.put("selDistance", selDistance);
            o.put("selMinRunTime", selMinRunTime);
            o.put("baseSpeed", baseSpeed);
            o.put("paceTop", paceTop);
            o.put("paceBottom", paceBottom);
            o.put("stepTop", stepTop);
            o.put("stepBottom", stepBottom);
            o.put("stepRate", stepRate);
            o.put("routeExhausted", routeExhausted);
            o.put("segIdx", segIdx);
            o.put("pathLat", pathLat);
            o.put("pathLng", pathLng);
            o.put("lastInjLat", lastInjLat);
            o.put("lastInjLng", lastInjLng);
            o.put("hasLast", hasLast);
            o.put("emitted", emitted);
            o.put("drift", drift);
            o.put("altitude", altitude);
            o.put("speedNoise", speedNoise);
            o.put("lastHeading", lastHeading);
            o.put("reportedSpeed", reportedSpeed);
            o.put("reportedCadence", reportedCadence);
            o.put("baseCadence", baseCadence);
            o.put("cadenceNoise", cadenceNoise);
            o.put("cadenceWavePhase", cadenceWavePhase);
            o.put("effortOU", effortOU);
            o.put("effortAccel", effortAccel);
            o.put("surgeLevel", surgeLevel);
            o.put("gpsN", gpsN);
            o.put("gpsE", gpsE);
            o.put("multipathLevel", multipathLevel);
            o.put("mpAngle", mpAngle);
            o.put("routeDist", routeDist);
            o.put("hillPhase1", hillPhase1);
            o.put("hillPhase2", hillPhase2);
            o.put("cadOU", cadOU);
            o.put("modelT", modelT);
            o.put("routeLengthM", routeLengthM);
            o.put("csSpeed", csSpeed);
            o.put("cpPower", cpPower);
            o.put("wPrimeCap", wPrimeCap);
            o.put("wBalance", wBalance);
            o.put("pacingProfile", pacingProfile);
            o.put("speedIntegral", speedIntegral);
            o.put("cornerCut", cornerCut);
            o.put("swayPhase", swayPhase);
            o.put("gpsSlowN", gpsSlowN);
            o.put("gpsSlowE", gpsSlowE);
            o.put("gpsFastN", gpsFastN);
            o.put("gpsFastE", gpsFastE);
            o.put("gpsAcc", gpsAcc);
            o.put("vo2", modelVo2);
            o.put("vo2Slow", vo2Slow);
            o.put("stepAcc", stepAcc);
            JSONArray w = new JSONArray();
            for (double[] pt : wps) {
                JSONArray a = new JSONArray();
                a.put(pt[0]); a.put(pt[1]);
                w.put(a);
            }
            o.put("wps", w);
            String txt = o.toString();
            File tmp = new File(f.getAbsolutePath() + ".tmp");
            FileOutputStream os = new FileOutputStream(tmp);
            try {
                os.write(txt.getBytes(StandardCharsets.UTF_8));
                os.flush();
            } finally { try { os.close(); } catch (Throwable ignored) { } }
            if (!tmp.renameTo(f)) {
                FileOutputStream os2 = new FileOutputStream(f);
                try { os2.write(txt.getBytes(StandardCharsets.UTF_8)); }
                finally { try { os2.close(); } catch (Throwable ignored) { } }
                tmp.delete();
            }
            if (reason != null) log("state saved (" + reason + ") seg=" + segIdx + "/" + wps.size());
        } catch (Throwable t) {
            log("saveState fail " + t);
        }
    }

    private static void clearState(String reason) {
        try {
            File f = stateFile();
            boolean ok = false;
            if (f != null) {
                File tmp = new File(f.getAbsolutePath() + ".tmp");
                if (tmp.exists()) tmp.delete();
                if (f.exists()) ok = f.delete();
            }
            if (ok) log("state cleared (" + reason + ")");
        } catch (Throwable ignored) { }
    }

    /** 断跑续传：参数与点位库一致、状态新鲜、路线没跑到头时恢复 wps + 进度。 */
    private static boolean tryResume(String sp, String fp, int sd, int sm) {
        try {
            File f = stateFile();
            if (f == null || !f.exists()) return false;
            String txt = readFileText(f);
            if (txt == null || txt.isEmpty()) return false;
            JSONObject o = new JSONObject(txt);
            long savedAt = o.optLong("savedAt", 0L);
            if (System.currentTimeMillis() - savedAt > STATE_MAX_AGE_MS) {
                log("resume ignored: state stale");
                clearState("stale");
                return false;
            }
            if (o.optBoolean("routeExhausted", false)) {
                log("resume ignored: previous route already finished");
                return false;
            }
            boolean fiveMatch = fp != null && fp.equals(o.optString("five", ""));
            boolean sdMatch = sd == o.optInt("selDistance", -1) && sm == o.optInt("selMinRunTime", -1);
            boolean typeMatch = runSportType == o.optInt("sportType", -1)
                    && serviceType == o.optInt("serviceType", -1);
            boolean startMatch = sp != null && sp.equals(o.optString("start", ""));
            if (!(fiveMatch && sdMatch && typeMatch)) {
                log("resume ignored: params differ (five=" + fiveMatch + " sd=" + sdMatch
                        + " type=" + typeMatch + " start=" + startMatch + ")");
                return false;
            }
            JSONArray w = o.optJSONArray("wps");
            if (w == null || w.length() < 2) {
                log("resume ignored: no wps");
                return false;
            }
            List<double[]> list = new ArrayList<>();
            for (int i = 0; i < w.length(); i++) {
                JSONArray a = w.optJSONArray(i);
                if (a != null && a.length() >= 2) list.add(new double[]{a.getDouble(0), a.getDouble(1)});
            }
            if (list.size() < 2) { log("resume ignored: bad wps"); return false; }
            waypoints = list;
            segIdx = Math.max(1, Math.min(list.size(), o.optInt("segIdx", 1)));
            pathLat = o.optDouble("pathLat", list.get(0)[0]);
            pathLng = o.optDouble("pathLng", list.get(0)[1]);
            lastInjLat = o.optDouble("lastInjLat", pathLat);
            lastInjLng = o.optDouble("lastInjLng", pathLng);
            hasLast = o.optBoolean("hasLast", false);
            emitted = o.optInt("emitted", 0);
            drift = o.optDouble("drift", 0.0);
            altitude = o.optDouble("altitude", 48.0);
            speedNoise = o.optDouble("speedNoise", 0.0);
            lastHeading = o.optDouble("lastHeading", 0.0);
            stepAcc = o.optDouble("stepAcc", 0.0);
            baseSpeed = o.optDouble("baseSpeed", baseSpeed);
            reportedSpeed = o.optDouble("reportedSpeed", baseSpeed);
            routeExhausted = false;
            userPaused = false;
            resuming = true;
            endLogged = false;
            lastInjectMs = System.currentTimeMillis();
            routeFailed = false;
            routeReady = true;
            initPhysiologyModel();
            modelT = o.optDouble("modelT", 0.0);
            routeDist = o.optDouble("routeDist", routeDist);
            routeLengthM = o.optDouble("routeLengthM", routeLengthM);
            csSpeed = o.optDouble("csSpeed", csSpeed);
            cpPower = o.optDouble("cpPower", cpPower);
            wPrimeCap = o.optDouble("wPrimeCap", wPrimeCap);
            wBalance = o.optDouble("wBalance", wPrimeCap);
            pacingProfile = o.optInt("pacingProfile", pacingProfile);
            speedIntegral = o.optDouble("speedIntegral", 0.0);
            cornerCut = o.optDouble("cornerCut", 0.0);
            swayPhase = o.optDouble("swayPhase", 0.0);
            gpsSlowN = o.optDouble("gpsSlowN", 0.0);
            gpsSlowE = o.optDouble("gpsSlowE", 0.0);
            gpsFastN = o.optDouble("gpsFastN", 0.0);
            gpsFastE = o.optDouble("gpsFastE", 0.0);
            gpsAcc = o.optDouble("gpsAcc", gpsAcc);
            modelVo2 = o.optDouble("vo2", 0.0);
            vo2Slow = o.optDouble("vo2Slow", 0.0);
            log("RESUME ok seg=" + segIdx + "/" + list.size() + " emitted=" + emitted
                    + " pos=" + f6(pathLat) + "," + f6(pathLng) + " haveLast=" + hasLast
                    + " startMatch=" + startMatch + " savedAgo=" + ((System.currentTimeMillis() - savedAt) / 1000) + "s");
            return true;
        } catch (Throwable t) {
            log("tryResume fail " + t);
            return false;
        }
    }

    public static void onPauseChanged(boolean paused) {
        if (!routeReady) return;
        boolean was = userPaused;
        userPaused = paused;
        if (paused) {
            log("app pause -> injection suspended");
            saveState("pause");
        } else if (was) {
            log("app resume -> injection continues seg=" + segIdx + "/" + waypoints.size());
            lastInjectMs = System.currentTimeMillis();
        }
    }

    public static void onRunUploaded() {
        log("uploadSuccess -> clear resume state");
        clearState("uploadSuccess");
        routeExhausted = false;
        resuming = false;
    }

    public static void onRunAborted(String reason) {
        log("run aborted (" + reason + ") -> clear resume state");
        clearState(reason);
        routeExhausted = false;
        userPaused = false;
        resuming = false;
    }

    public static void onDrawOldLocus(Object presenter, Object result) {
        try {
            double appDis = XposedHelpers.getDoubleField(presenter, "mTotalDis");
            boolean restart = false;
            try { restart = XposedHelpers.getBooleanField(presenter, "mIsReStart"); } catch (Throwable ignored) { }
            log("drawOldLocus result=" + result + " appTotalDis=" + f2(appDis)
                    + " isRestart=" + restart + " moduleSeg=" + segIdx + "/" + waypoints.size());
        } catch (Throwable t) {
            log("drawOldLocus log fail " + t);
        }
    }

    private static void startRouteBuildAsync() {
        if (routeBuilding) { routeRebuildPending = true; return; }
        routeBuilding = true;
        routeReady = false;
        routeFailed = false;
        final String sp = startPointJson;
        final String fp = fivePointsJson;
        final int sd = selDistance;
        final int sm = selMinRunTime;
        final boolean rnd = randomMode;
        final double vFast = 1000.0 / (Math.max(0.5, paceTop) * 60.0);
        final double vSlow = 1000.0 / (Math.max(0.5, paceBottom) * 60.0);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    buildRouteBlocking(sp, fp, sd, sm, rnd, vFast, vSlow);
                    if (!routeReady) routeFailed = true;
                } catch (Throwable e) {
                    log("buildRoute error " + e);
                    routeReady = false;
                    routeFailed = true;
                } finally {
                    routeBuilding = false;
                    if (routeRebuildPending) {
                        routeRebuildPending = false;
                        log("route rebuild pending -> build again with latest params");
                        startRouteBuildAsync();
                    }
                }
            }
        }, "FuckSportWorldRoute");
        t.start();
    }

    private static java.util.concurrent.ExecutorService routePool;
    private static java.util.concurrent.ExecutorService snapPool;

    private static synchronized java.util.concurrent.ExecutorService pool() {
        if (routePool == null || routePool.isShutdown()) {
            routePool = java.util.concurrent.Executors.newFixedThreadPool(3,
                    new java.util.concurrent.ThreadFactory() {
                        @Override public Thread newThread(Runnable r) {
                            Thread t = new Thread(r, "FuckSportWorldLeg");
                            t.setDaemon(true);
                            return t;
                        }
                    });
        }
        return routePool;
    }

    private static synchronized java.util.concurrent.ExecutorService snapPool() {
        if (snapPool == null || snapPool.isShutdown()) {
            snapPool = java.util.concurrent.Executors.newFixedThreadPool(4,
                    new java.util.concurrent.ThreadFactory() {
                        @Override public Thread newThread(Runnable r) {
                            Thread t = new Thread(r, "FuckSportWorldSnap");
                            t.setDaemon(true);
                            return t;
                        }
                    });
        }
        return snapPool;
    }

    private static final class Leg {
        List<double[]> pts;
        double len;
        double conn;
        double cost;
        boolean snapped;
        boolean sane;
    }

    private static Leg makeLeg(List<double[]> poly, double dstLat, double dstLng, double straight) {
        if (poly == null || poly.size() < 2) return null;
        Leg l = new Leg();
        l.pts = poly;
        double plen = pathLength(poly);
        double[] last = poly.get(poly.size() - 1);
        l.conn = distMeters(last[0], last[1], dstLat, dstLng);
        l.len = plen + l.conn;
        l.cost = plen + l.conn * 1.25;   // 偏向少走直线连接段
        l.snapped = l.conn > 8.0;
        l.sane = l.len <= straight * 2.2 + 100.0;
        return l;
    }

    private static boolean betterLeg(Leg c, Leg b) {
        if (c == null) return false;
        if (b == null) return true;
        if (c.sane != b.sane) return c.sane;
        return c.cost < b.cost;
    }

    /** 从 from 到 dst 取步行路网折线；原始路线明显绕路时，在 dst 附近并行试可达路侧吸附点。 */
    /** 只走真正的步行路网：失败就重试，绝不拿直线/斜穿建筑凑数（道路是第一优先级）。 */
    private static Leg routeLeg(double fromLat, double fromLng, double dstLat, double dstLng) {
        double straight = distMeters(fromLat, fromLng, dstLat, dstLng);
        List<double[]> raw = null;
        for (int attempt = 0; attempt < 4 && raw == null; attempt++) {
            raw = FootRouter.route(fromLat, fromLng, dstLat, dstLng);
            if (raw == null) {
                try { Thread.sleep(250L * (attempt + 1)); } catch (Throwable ignored) {}
            }
        }
        return makeLeg(raw, dstLat, dstLng, straight);
    }

    /** 仅作为 4 次路网请求都失败时的最后兜底；正常情况不会走到这里。 */
    private static void addCurvedConnector(List<double[]> wps, double[] from, double[] dst) {
        double d = distMeters(from[0], from[1], dst[0], dst[1]);
        if (d < 1.0) return;
        double heading = bearingDeg(from[0], from[1], dst[0], dst[1]);
        int n = Math.max(2, (int) Math.ceil(d / 12.0));
        double amp = Math.min(9.0, d * 0.10) * (RND.nextBoolean() ? 1.0 : -1.0);
        for (int i = 1; i <= n; i++) {
            double f = (double) i / n;
            double lat = from[0] + (dst[0] - from[0]) * f;
            double lng = from[1] + (dst[1] - from[1]) * f;
            double off = Math.sin(Math.PI * f) * amp;
            addPoint(wps, offsetMeters(lat, lng, heading + 90.0, off));
        }
    }

    private static void appendLeg(List<double[]> wps, Leg leg, double[] dst,
                                  double fromLat, double fromLng, int seq) {
        if (leg != null && leg.pts != null && leg.pts.size() >= 2) {
            appendPoly(wps, leg.pts);
            double[] last = wps.get(wps.size() - 1);
            double conn = distMeters(last[0], last[1], dst[0], dst[1]);
            if (conn > 8.0) addPoint(wps, dst);   // 路网端点离点位很近时才补一小段，确保经过点位
            log("leg " + seq + " -> " + f6(dst[0]) + "," + f6(dst[1])
                    + " len=" + Math.round(leg.len) + " poly=" + leg.pts.size()
                    + " conn=" + Math.round(conn) + " snapped=" + leg.snapped
                    + " sane=" + leg.sane + " straight=" + Math.round(distMeters(fromLat, fromLng, dst[0], dst[1])));
        } else {
            log("leg " + seq + " route FAILED after 4 retries -> curved connector (last resort) " + f6(dst[0]) + "," + f6(dst[1]));
            double[] from = wps.isEmpty() ? new double[]{fromLat, fromLng} : wps.get(wps.size() - 1);
            addCurvedConnector(wps, from, dst);
        }
    }

    private static void buildRouteBlocking(String spJson, String fpJson, int sd, int sm,
                                           boolean randomOrder, double vFast, double vSlow) {
        long t0 = System.currentTimeMillis();
        double[] start = parseStartPoint(spJson);
        List<double[]> fiveRaw = parseFivePointsRaw(fpJson);
        List<double[]> ordered = new ArrayList<>();
        List<double[]> wps = new ArrayList<>();
        double cLat = 0, cLng = 0;
        boolean haveAnchor = false;

        if (start != null) {
            wps.add(new double[]{start[0], start[1]});
            cLat = start[0]; cLng = start[1];
            haveAnchor = true;
            log("start anchor " + f6(cLat) + "," + f6(cLng) + " fiveCount=" + fiveRaw.size()
                    + " mode=" + (randomOrder ? "random" : "seq"));
        }

        if (!fiveRaw.isEmpty()) {
            boolean anchorIsFirstPoint = false;
            if (randomOrder) {
                // 从起点出发每次选直线最近的未完成点 —— 严格的"从近到远"访问顺序
                List<double[]> remain = new ArrayList<>(fiveRaw);
                double curLat = haveAnchor ? cLat : remain.get(0)[0];
                double curLng = haveAnchor ? cLng : remain.get(0)[1];
                if (!haveAnchor) {
                    double[] f = remain.remove(0);
                    ordered.add(new double[]{f[0], f[1]});
                    curLat = f[0]; curLng = f[1];
                    cLat = curLat; cLng = curLng;
                    wps.add(new double[]{cLat, cLng});
                    haveAnchor = true;
                    anchorIsFirstPoint = true;
                }
                while (!remain.isEmpty()) {
                    int bi = 0;
                    double bd = Double.MAX_VALUE;
                    for (int i = 0; i < remain.size(); i++) {
                        double d = distMeters(curLat, curLng, remain.get(i)[0], remain.get(i)[1]);
                        if (d < bd) { bd = d; bi = i; }
                    }
                    double[] p = remain.remove(bi);
                    ordered.add(new double[]{p[0], p[1]});
                    curLat = p[0]; curLng = p[1];
                }
            } else {
                Collections.sort(fiveRaw, new Comparator<double[]>() {
                    @Override public int compare(double[] a, double[] b) {
                        int pa = (int) a[2], pb = (int) b[2];
                        if (pa != pb) return pa < pb ? -1 : 1;
                        return Double.compare(a[3], b[3]);
                    }
                });
                for (double[] it : fiveRaw) ordered.add(new double[]{it[0], it[1]});
                if (!haveAnchor) {
                    double[] f = ordered.get(0);
                    cLat = f[0]; cLng = f[1];
                    wps.add(new double[]{cLat, cLng});
                    haveAnchor = true;
                    anchorIsFirstPoint = true;
                }
            }

            final double anchorLat = cLat, anchorLng = cLng;
            List<double[]> targets = new ArrayList<>();
            if (anchorIsFirstPoint && !ordered.isEmpty()) targets.addAll(ordered.subList(1, ordered.size()));
            else targets.addAll(ordered);

            // 所有 leg 并行构建（原始请求 + 吸附搜索都在线程池里并行）
            final List<double[]> tg = targets;
            List<java.util.concurrent.Future<Leg>> fs = new ArrayList<>();
            for (int i = 0; i < tg.size(); i++) {
                final double fLat = i == 0 ? anchorLat : tg.get(i - 1)[0];
                final double fLng = i == 0 ? anchorLng : tg.get(i - 1)[1];
                final double[] to = tg.get(i);
                fs.add(pool().submit(new java.util.concurrent.Callable<Leg>() {
                    @Override public Leg call() { return routeLeg(fLat, fLng, to[0], to[1]); }
                }));
            }
            for (int i = 0; i < tg.size(); i++) {
                Leg leg = null;
                try {
                    leg = fs.get(i).get(20, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Throwable t) {
                    log("leg " + (i + 1) + " wait timeout " + t);
                    try { fs.get(i).cancel(true); } catch (Throwable ignored) {}
                }
                double[] dst = tg.get(i);
                double fromLat = i == 0 ? anchorLat : tg.get(i - 1)[0];
                double fromLng = i == 0 ? anchorLng : tg.get(i - 1)[1];
                appendLeg(wps, leg, dst, fromLat, fromLng, i + 1);
            }

            for (int i = 0; i < ordered.size(); i++) {
                log("order#" + (i + 1) + " " + f6(ordered.get(i)[0]) + "," + f6(ordered.get(i)[1]));
            }
            log("nearest-first order planned, total points " + ordered.size() + "/" + fiveRaw.size());
        } else if (wps.size() == 1) {
            // 自由跑：沿路网拉一条往返线
            double[] s = wps.get(0);
            double[] anchor = offsetMeters(s[0], s[1], RND.nextDouble() * 360.0, 320.0 + RND.nextDouble() * 120.0);
            Leg leg = routeLeg(s[0], s[1], anchor[0], anchor[1]);
            if (leg != null && leg.pts != null && leg.pts.size() >= 2) {
                wps.clear();
                appendPoly(wps, leg.pts);
                addPoint(wps, anchor);
                List<double[]> rev = new ArrayList<>(wps);
                Collections.reverse(rev);
                appendAllExceptFirst(wps, rev);
            } else {
                log("free loop route failed");
                return;
            }
        }

        if (wps.size() < 2) { log("no waypoints, abort"); return; }
        double lenAfterPoints = pathLength(wps);

        // 所有点位跑完后若还没到目标公里：从最后一个点“向前”沿路继续跑，
        // 不折返、不重叠、不绕路；跑到目标公里即截断停止。
        // 若 5 个点的总路程已经 >= 目标，就在最后一个点直接结束。
        // 随机/最低里程兜底：保证目标距离不 <=2km，且给 app 的计距误差留出余量（app 实测约少 3%）
        int sdEff = Math.max(sd, 2000);
        double margin = Math.max(100.0, sdEff * 0.05);
        double target = sdEff + margin;
        double needed = target;
        // 配速上下限：正常人 5'20"~7'30" 与 app 规则的区间交集
        double loSpeed = Math.max(vSlow * 1.05, 1000.0 / (SLOW_PACE * 60.0));
        double hiSpeed = Math.min(vFast * 0.95, 1000.0 / (FAST_PACE * 60.0));
        if (loSpeed > hiSpeed) {
            loSpeed = vSlow * 1.02;
            hiSpeed = Math.max(loSpeed + 0.05, vFast * 0.98);
        }
        if (sm > 0) needed = Math.max(needed, loSpeed * sm * 1.05);
        double total = pathLength(wps);
        if (total < needed) {
            extendForward(wps, needed);
            total = pathLength(wps);
        }

        // 圆角化（随机回缩/弧段，杜绝 90° 尖角）+ 长直段去直线化（轻微自然弯曲）
        List<double[]> human = humanizePath(wps);
        double htotal = pathLength(human);
        if (htotal < needed) {
            extendForward(human, needed);
            htotal = pathLength(human);
        }
        if (htotal > needed + 2.0 && lenAfterPoints < needed - 2.0) {
            trimToLength(human, needed);
            htotal = pathLength(human);
        }
        total = htotal;

        // 配速：正常人约 5'50"/km，落在 [5'20",7'30"] 与 app 规则的交集
        double v = 1000.0 / (TARGET_PACE * 60.0);
        if (sm > 0) v = Math.min(v, total / (sm * 1.02));
        v = Math.max(loSpeed, Math.min(hiSpeed, v));
        baseSpeed = v;
        reportedSpeed = v;
        routeLengthM = total;
        initPhysiologyModel();

        List<double[]> published = new ArrayList<>(human);
        waypoints = published;
        segIdx = 1;
        pathLat = published.get(0)[0];
        pathLng = published.get(0)[1];
        hasLast = false;
        emitted = 0;
        speedNoise = 0.0;
        drift = 0.0;
        altitude = 48.0;
        speedWavePhase = RND.nextDouble() * Math.PI * 2.0;
        slowUntilMs = 0L;
        fastUntilMs = 0L;
        cadenceNoise = 0.0;
        cadenceWavePhase = RND.nextDouble() * Math.PI * 2.0;
        effortOU = 0.0;
        effortAccel = 0.0;
        surgeLevel = 0.0;
        gpsN = 0.0; gpsE = 0.0;
        multipathLevel = 0.0; mpAngle = 0.0;
        routeDist = 0.0;
        hillPhase1 = RND.nextDouble() * Math.PI * 2.0;
        hillPhase2 = RND.nextDouble() * Math.PI * 2.0;
        cadOU = 0.0;
        lastStepInjectMs = 0L;
        lastHeading = published.size() > 1
                ? bearingDeg(published.get(0)[0], published.get(0)[1],
                        published.get(1)[0], published.get(1)[1]) : 0.0;
        endLogged = false;
        lastInjectMs = System.currentTimeMillis();
        routeReady = true;
        routeExhausted = false;
        userPaused = false;
        resuming = false;
        saveState("routeReady");

        log("route built mode=" + (randomOrder ? "random" : "seq")
                + " wps=" + published.size() + " len=" + Math.round(total)
                + " target=" + Math.round(target) + " baseSpd=" + f2(v)
                + " pace=" + f2(1000.0 / (v * 60.0)) + "/km"
                + " paceRule=[" + f2(paceTop) + "," + f2(paceBottom) + "]"
                + " points=" + ordered.size()
                + " buildMs=" + (System.currentTimeMillis() - t0));

        // 抽样验证：5s 间隔 + 允许抖动，确保每个点位都能被 ≤25m 判定经过
        double probe = Math.max(2.5, v * 5.0);
        for (int i = 0; i < ordered.size(); i++) {
            double md = minDistanceAlongSampled(published, ordered.get(i), probe);
            log("verify#" + (i + 1) + " minDist=" + String.format(Locale.US, "%.1f", md) + "m "
                    + (md <= 24.0 ? "OK" : "WARN"));
        }
    }

    /** 新路线前缀（最多 maxLen 米）与已走路线重叠的近似长度（米）；跳过起点附近 20m。 */
    private static double overlapLength(List<double[]> oldPath, List<double[]> poly,
                                        double thresh, double maxLen) {
        if (oldPath == null || oldPath.isEmpty() || poly == null || poly.size() < 2) return 0;
        double[] start = poly.get(0);
        double[] prev = start;
        double used = 0;
        double overlap = 0;
        for (int i = 1; i < poly.size() && used < maxLen; i++) {
            double[] p = poly.get(i);
            double seg = distMeters(prev[0], prev[1], p[0], p[1]);
            used += seg;
            if (used > maxLen) break;
            if (distMeters(start[0], start[1], p[0], p[1]) >= 20.0) {
                double minD = Double.MAX_VALUE;
                for (int j = 0; j < oldPath.size(); j += 2) {
                    double d = distMeters(p[0], p[1], oldPath.get(j)[0], oldPath.get(j)[1]);
                    if (d < minD) { minD = d; if (minD < thresh) break; }
                }
                if (minD < thresh) overlap += seg;
            }
            prev = p;
        }
        return overlap;
    }

    /** 把 poly 从当前路线末尾起追加 addLen 米（最后一点按距离插值），之后停止。 */
    private static void appendUntilLength(List<double[]> wps, List<double[]> poly, double addLen) {
        if (poly == null || poly.size() < 2 || addLen <= 0) return;
        double added = 0;
        double[] prev = wps.get(wps.size() - 1);
        for (int i = 1; i < poly.size(); i++) {
            double[] p = poly.get(i);
            double d = distMeters(prev[0], prev[1], p[0], p[1]);
            if (added + d >= addLen) {
                double f = (addLen - added) / Math.max(d, 1e-6);
                double lat = prev[0] + (p[0] - prev[0]) * f;
                double lng = prev[1] + (p[1] - prev[1]) * f;
                addPoint(wps, new double[]{lat, lng});
                return;
            }
            addPoint(wps, p);
            added += d;
            prev = p;
        }
    }

    /** 从路线末端沿“前向”道路继续延伸到 needed 米（截断停止）；避免重叠/折返/绕路。 */
    private static void extendForward(List<double[]> wps, double needed) {
        int guard = 0;
        while (guard++ < 6) {
            double total = pathLength(wps);
            double rem = needed - total;
            if (rem <= 1.0) return;
            double[] last = wps.get(wps.size() - 1);
            double[] prev = wps.get(Math.max(0, wps.size() - 5));
            double heading = bearingDeg(prev[0], prev[1], last[0], last[1]);
            double destDist = Math.max(rem * 1.5 + 80.0, rem + 150.0);
            double[] offsets = {0, 30, -30, 60, -60, 90, -90, 120, -120, 150, -150};
            List<double[]> bestPoly = null;
            double bestLen = 0, bestScore = Double.MAX_VALUE;
            double bestTurn = 0, bestDetour = 0, bestOverlap = 0;
            for (int oi = 0; oi < offsets.length; oi++) {
                double[] cand = offsetMeters(last[0], last[1], heading + offsets[oi], destDist);
                List<double[]> poly = FootRouter.route(last[0], last[1], cand[0], cand[1]);
                if (poly == null || poly.size() < 2) continue;
                double plen = pathLength(poly);
                if (plen < rem * 0.8) continue;
                double straight = distMeters(last[0], last[1], cand[0], cand[1]);
                double detour = plen / Math.max(1.0, straight);
                double[] s0 = poly.get(0);
                double[] s1 = poly.get(Math.min(poly.size() - 1, 2));
                double initHeading = bearingDeg(s0[0], s0[1], s1[0], s1[1]);
                double turn = angleDiff(initHeading, heading);
                if (turn > 100.0) continue;                    // 明显往回拐 → 折返，丢弃
                double ov = overlapLength(wps, poly, 8.0, rem); // 只看会用到的前 rem 米
                if (ov > Math.min(80.0, rem * 0.3)) continue;   // 明显与已走路线重叠，丢弃
                double score = detour * 100.0 + turn * 0.6 + ov * 0.5
                        + Math.abs(plen - rem - 80.0) * 0.01;
                if (score < bestScore) {
                    bestScore = score; bestPoly = poly; bestLen = plen;
                    bestTurn = turn; bestDetour = detour; bestOverlap = ov;
                }
            }
            if (bestPoly == null) {
                log("extendForward: no forward non-overlap route; stop at "
                        + Math.round(total) + "m (need " + Math.round(needed) + "m)");
                return;
            }
            double before = total;
            appendUntilLength(wps, bestPoly, rem);
            total = pathLength(wps);
            log("extendForward: +" + Math.round(total - before) + "m forward (routeLen=" + Math.round(bestLen)
                    + " detour=" + f2(bestDetour) + " turn=" + Math.round(bestTurn)
                    + "deg overlap=" + Math.round(bestOverlap) + "m) total="
                    + Math.round(total) + "/" + Math.round(needed));
            if (total >= needed - 1.0) return;
        }
    }

    private static double[] pointAlong(double[] p, double[] q, double distFromP) {
        double d = distMeters(p[0], p[1], q[0], q[1]);
        if (d < 1e-6) return new double[]{q[0], q[1]};
        double f = Math.max(0.0, Math.min(1.0, distFromP / d));
        return new double[]{p[0] + (q[0] - p[0]) * f, p[1] + (q[1] - p[1]) * f};
    }

    /** 合并近似共线的中间点，只保留真正的拐点，方便后面圆角与去直线化。 */
    private static List<double[]> simplifyPath(List<double[]> pts) {
        List<double[]> out = new ArrayList<>();
        if (pts == null || pts.isEmpty()) return out;
        out.add(pts.get(0));
        for (int i = 1; i < pts.size() - 1; i++) {
            double[] a = out.get(out.size() - 1);
            double[] b = pts.get(i);
            double[] c = pts.get(i + 1);
            if (distMeters(a[0], a[1], b[0], b[1]) < 0.3) continue;
            double h1 = bearingDeg(a[0], a[1], b[0], b[1]);
            double h2 = bearingDeg(b[0], b[1], c[0], c[1]);
            if (angleDiff(h1, h2) < 6.0) continue;
            out.add(b);
        }
        out.add(pts.get(pts.size() - 1));
        return out;
    }

    /** 切掉超过 len 的尾巴（只用于补里程段；调用方保证没切到必经点）。 */
    private static void trimToLength(List<double[]> pts, double len) {
        if (pts == null || pts.size() < 2) return;
        double acc = 0;
        for (int i = 1; i < pts.size(); i++) {
            double[] a = pts.get(i - 1), b = pts.get(i);
            double d = distMeters(a[0], a[1], b[0], b[1]);
            if (acc + d >= len) {
                double f = (len - acc) / Math.max(d, 1e-6);
                double[] cut = new double[]{a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f};
                while (pts.size() > i) pts.remove(pts.size() - 1);
                pts.add(cut);
                return;
            }
            acc += d;
        }
    }

    /** 圆角化 + 去直线化：随机回缩量的二次贝塞尔弧替代尖角，长直段加随机波长/相位弯曲。 */
    private static List<double[]> humanizePath(List<double[]> pts) {
        if (pts == null || pts.size() < 3) return new ArrayList<>(pts);
        List<double[]> simp = simplifyPath(pts);

        // 1) 圆角：明显拐点用二次贝塞尔弧替代尖角；回缩量 2~11m 随机、弧段 3~6 段随机
        List<double[]> rounded = new ArrayList<>();
        rounded.add(simp.get(0));
        for (int i = 1; i < simp.size() - 1; i++) {
            double[] p0 = simp.get(i - 1), p1 = simp.get(i), p2 = simp.get(i + 1);
            double dIn = distMeters(p0[0], p0[1], p1[0], p1[1]);
            double dOut = distMeters(p1[0], p1[1], p2[0], p2[1]);
            double hIn = bearingDeg(p0[0], p0[1], p1[0], p1[1]);
            double hOut = bearingDeg(p1[0], p1[1], p2[0], p2[1]);
            double turn = angleDiff(hIn, hOut);
            if (dIn < 1.5 || dOut < 1.5 || turn < 10.0) {
                addPoint(rounded, p1);
                continue;
            }
            double maxCut = Math.min(dIn, dOut) * 0.42;
            double cut = Math.min(maxCut, 2.0 + RND.nextDouble() * 9.0);
            if (cut < 0.6) { addPoint(rounded, p1); continue; }
            double[] a = pointAlong(p0, p1, dIn - cut);
            double[] b = pointAlong(p1, p2, cut);
            addPoint(rounded, a);
            int steps = 3 + RND.nextInt(4);
            for (int s = 1; s < steps; s++) {
                double t = (double) s / steps;
                double u = 1.0 - t;
                double la = u * u * a[0] + 2 * u * t * p1[0] + t * t * b[0];
                double lo = u * u * a[1] + 2 * u * t * p1[1] + t * t * b[1];
                addPoint(rounded, new double[]{la, lo});
            }
            addPoint(rounded, b);
        }
        addPoint(rounded, simp.get(simp.size() - 1));

        // 2) 去直线化：整条路线连续双频横向摆动（端点 10m 渐入渐出），保证不会时有时无
        return wobblePath(rounded);
    }

    /** 整条路线连续横向摆动：双频（20~42m + 55~95m）、随机相位，幅度约 0.4~1.2m，端点渐入渐出。 */
    private static List<double[]> wobblePath(List<double[]> pts) {
        if (pts == null || pts.size() < 2) return pts == null ? new ArrayList<double[]>() : new ArrayList<>(pts);
        double total = pathLength(pts);
        if (total < 4.0) return new ArrayList<>(pts);
        double a1 = 0.7 + RND.nextDouble() * 0.5;
        double a2 = 0.4 + RND.nextDouble() * 0.5;
        double l1 = 20.0 + RND.nextDouble() * 22.0;
        double l2 = 55.0 + RND.nextDouble() * 40.0;
        double p1 = RND.nextDouble() * Math.PI * 2.0;
        double p2 = RND.nextDouble() * Math.PI * 2.0;
        List<double[]> out = new ArrayList<>();
        out.add(pts.get(0));
        double s = 0.0;
        for (int i = 1; i < pts.size(); i++) {
            double[] a = pts.get(i - 1), b = pts.get(i);
            double segLen = distMeters(a[0], a[1], b[0], b[1]);
            if (segLen < 0.3) continue;
            double heading = bearingDeg(a[0], a[1], b[0], b[1]);
            int n = Math.max(1, (int) Math.ceil(segLen / 4.0));
            for (int k = 1; k <= n; k++) {
                double f = (double) k / n;
                double ss = s + segLen * f;
                double fade = Math.min(1.0, Math.min(ss / 10.0, (total - ss) / 10.0));
                if (fade < 0.0) fade = 0.0;
                double off = fade * (a1 * Math.sin(2.0 * Math.PI * ss / l1 + p1)
                        + a2 * Math.sin(2.0 * Math.PI * ss / l2 + p2));
                double la = a[0] + (b[0] - a[0]) * f;
                double lo = a[1] + (b[1] - a[1]) * f;
                double[] q = offsetMeters(la, lo, heading + 90.0, off);
                if (i == pts.size() - 1 && k == n) q = new double[]{b[0], b[1]};
                addPoint(out, q);
            }
            s += segLen;
        }
        return out;
    }

    private static double minDistanceAlongSampled(List<double[]> wps, double[] target, double step) {
        double best = Double.MAX_VALUE;
        double lat = wps.get(0)[0], lng = wps.get(0)[1];
        best = Math.min(best, distMeters(lat, lng, target[0], target[1]));
        for (int i = 1; i < wps.size(); i++) {
            double[] t = wps.get(i);
            double d = distMeters(lat, lng, t[0], t[1]);
            int n = Math.max(1, (int) Math.ceil(d / step));
            double dLat = (t[0] - lat) / n, dLng = (t[1] - lng) / n;
            for (int k = 1; k <= n; k++) {
                double la = lat + dLat * k, lo = lng + dLng * k;
                double dd = distMeters(la, lo, target[0], target[1]);
                if (dd < best) best = dd;
            }
            lat = t[0]; lng = t[1];
        }
        return best;
    }

    private static double[] parseStartPoint(String json) {
        if (json == null || json.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(json);
            double lat = optLat(o, "gLat", "glat", "lat");
            double lng = optLng(o, "gLng", "glng", "lng", "lon");
            if (validGcj(lat, lng)) return new double[]{lat, lng};
            log("parseStartPoint invalid: " + json.substring(0, Math.min(120, json.length())));
            return null;
        } catch (Throwable t) {
            log("parseStartPoint fail " + t);
            return null;
        }
    }

    private static List<double[]> parseFivePointsRaw(String json) {
        List<double[]> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                double lat = optLat(o, "glat", "gLat", "lat");
                double lng = optLng(o, "glon", "gLng", "lon", "lng");
                if (!validGcj(lat, lng)) continue;
                int pos = o.optInt("position", 999);
                out.add(new double[]{lat, lng, pos, i});
            }
        } catch (Throwable t) {
            log("parseFivePointsRaw fail " + t);
        }
        return out;
    }

    private static boolean validGcj(double lat, double lng) {
        return lat > 1.0 && lat < 90.0 && lng > 1.0 && lng < 180.0;
    }

    private static double optLat(JSONObject o, String... keys) {
        for (String k : keys) {
            if (!o.has(k) || o.isNull(k)) continue;
            double v = o.optDouble(k, Double.NaN);
            if (!Double.isNaN(v) && v > 1.0 && v < 90.0) return v;
        }
        return -1.0;
    }

    private static double optLng(JSONObject o, String... keys) {
        for (String k : keys) {
            if (!o.has(k) || o.isNull(k)) continue;
            double v = o.optDouble(k, Double.NaN);
            if (!Double.isNaN(v) && v > 1.0 && v < 180.0) return v;
        }
        return -1.0;
    }

    private static void addPoint(List<double[]> list, double[] p) {
        if (list.isEmpty()) { list.add(new double[]{p[0], p[1]}); return; }
        double[] last = list.get(list.size() - 1);
        if (distMeters(last[0], last[1], p[0], p[1]) > 0.2) {
            list.add(new double[]{p[0], p[1]});
        }
    }

    private static void appendPoly(List<double[]> list, List<double[]> poly) {
        for (double[] p : poly) addPoint(list, p);
    }

    private static void appendAllExceptFirst(List<double[]> list, List<double[]> seq) {
        for (int i = 1; i < seq.size(); i++) addPoint(list, seq.get(i));
    }

    private static double pathLength(List<double[]> pts) {
        double len = 0;
        for (int i = 1; i < pts.size(); i++) {
            len += distMeters(pts.get(i - 1)[0], pts.get(i - 1)[1], pts.get(i)[0], pts.get(i)[1]);
        }
        return len;
    }

    private static double distMeters(double lat1, double lng1, double lat2, double lng2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static double bearingDeg(double lat1, double lng1, double lat2, double lng2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lng2 - lng1);
        double y = Math.sin(dLon) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dLon);
        double deg = Math.toDegrees(Math.atan2(y, x));
        if (deg < 0) deg += 360.0;
        return deg;
    }

    private static double angleDiff(double a, double b) {
        double d = Math.abs(a - b) % 360.0;
        return d > 180.0 ? 360.0 - d : d;
    }

    private static double[] offsetMeters(double lat, double lng, double bearing, double meters) {
        double rad = Math.toRadians(bearing);
        double dLat = (meters * Math.cos(rad)) / 111320.0;
        double dLng = (meters * Math.sin(rad)) / (111320.0 * Math.cos(Math.toRadians(lat)));
        return new double[]{lat + dLat, lng + dLng};
    }

    // ───────────────────── 定时注入 ─────────────────────

    /** Minetti 等人(2002)的坡度能量消耗模型，J/(kg·m)，i 为坡度（小数）。 */
    private static double minettiCost(double g) {
        g = clamp(g, -0.30, 0.30);
        return 155.4 * g * g * g * g * g - 30.4 * g * g * g * g
                - 43.3 * g * g * g + 46.3 * g * g + 19.5 * g + 3.6;
    }

    private static double angleDiffSigned(double a, double b) {
        double d = ((a - b + 540.0) % 360.0) - 180.0;
        return d;
    }

    private static String profileName(int p) {
        switch (p) {
            case 0: return "even";
            case 1: return "negative";
            case 2: return "positive";
            default: return "fartlek";
        }
    }

    /** 每次开跑随机生成一位跑者的生理参数与配速策略。 */
    private static void initPhysiologyModel() {
        modelT = 0.0;
        modelVo2 = 0.0; vo2Slow = 0.0;
        speedIntegral = 0.0;
        double cs = baseSpeed * (1.01 + RND.nextDouble() * 0.03);
        csSpeed = cs;
        cpPower = cs * 3.6;
        wPrimeCap = 120.0 + RND.nextDouble() * 80.0;
        wBalance = wPrimeCap;
        pacingProfile = RND.nextInt(4);
        effortFast = 0.0;
        effortOU = 0.0;
        effortAccel = 0.0;
        surgeLevel = 0.0;
        fartlekOU = 0.0;
        cornerCut = 0.0;
        swayPhase = 0.0;
        gpsSlowN = 0.0; gpsSlowE = 0.0;
        gpsFastN = 0.0; gpsFastE = 0.0;
        gpsN = 0.0; gpsE = 0.0;
        multipathLevel = 0.0;
        gpsAcc = 5.0 + RND.nextDouble() * 2.0;
        speedWavePhase = RND.nextDouble() * Math.PI * 2.0;
        speedWavePhase2 = RND.nextDouble() * Math.PI * 2.0;
        cadOU = 0.0;
        cadenceWavePhase = RND.nextDouble() * Math.PI * 2.0;
        hillPhase1 = RND.nextDouble() * Math.PI * 2.0;
        hillPhase2 = RND.nextDouble() * Math.PI * 2.0;
        modelGrade = 0.0; modelTurn = 0.0; modelFatigue = 0.0; modelVo2 = 0.0;
        lastVisualMs = 0L; lastEmitMs = 0L; lastModelLogMs = 0L;
        lastEmitSec = -1L; prevTickMs = 0L;
        prevOfficialLat = 0.0; prevOfficialLng = 0.0;
        log("physiology init profile=" + profileName(pacingProfile)
                + " CS=" + f2(csSpeed) + "m/s CP=" + f2(cpPower) + "W/kg W'cap="
                + Math.round(wPrimeCap) + "J/kg");
    }

    private static double gaussClip() {
        double g = RND.nextGaussian();
        return Math.max(-3.5, Math.min(3.5, g));
    }

    private static double clamp(double v, double a, double b) {
        return Math.max(a, Math.min(b, v));
    }

    /** 向前看 lookDist 米的路段与当前航向的夹角（度），用于过弯前减速。 */
    private static double lookaheadTurn(List<double[]> wps, int idx, double lat, double lng, double lookDist) {
        if (wps == null || idx >= wps.size()) return 0.0;
        double cum = 0.0, pLat = lat, pLng = lng;
        boolean found = false;
        double farLat = lat, farLng = lng;
        for (int i = idx; i < wps.size() && i < idx + 60; i++) {
            double[] w = wps.get(i);
            double d = distMeters(pLat, pLng, w[0], w[1]);
            if (d < 0.2) continue;
            cum += d;
            pLat = w[0]; pLng = w[1];
            if (cum >= lookDist) { farLat = w[0]; farLng = w[1]; found = true; break; }
        }
        if (!found) return 0.0;
        double h = bearingDeg(lat, lng, farLat, farLng);
        return angleDiff(h, lastHeading);
    }

    private static final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (active && manager != null && injectMethod != null && routeReady && !userPaused) {
                try {
                    modelTick();
                } catch (Throwable t) {
                    log("tick error " + t);
                }
            }
            if (handler != null) handler.postDelayed(this, TICK_MS);
        }
    };

    /** 前瞻 lookDist 米处的转向角（带符号，右转为正）。 */
    private static double signedLookaheadTurn(List<double[]> wps, int idx, double lat, double lng, double lookDist) {
        if (wps == null || idx >= wps.size()) return 0.0;
        double cum = 0.0, pLat = lat, pLng = lng;
        boolean found = false;
        double farLat = lat, farLng = lng;
        for (int i = idx; i < wps.size() && i < idx + 60; i++) {
            double[] w = wps.get(i);
            double d = distMeters(pLat, pLng, w[0], w[1]);
            if (d < 0.2) continue;
            cum += d;
            pLat = w[0]; pLng = w[1];
            if (cum >= lookDist) { farLat = w[0]; farLng = w[1]; found = true; break; }
        }
        if (!found) return 0.0;
        double h = bearingDeg(lat, lng, farLat, farLng);
        return angleDiffSigned(h, lastHeading);
    }

    /**
     * 20Hz 连续时间仿真：生理(CP/W'平衡、VO2动力学、疲劳)、配速策略、坡度能量学(Minetti)、
     * 过弯预判、二阶速度动力学、步频/步幅生物力学、Gauss-Markov GPS 观测模型。
     * 官方数据每秒注入 1 次（保持 App 时间解析正确），地图定位层每 50ms 推送一次（丝滑）。
     */
    private static void modelTick() {
        List<double[]> wps = waypoints;
        if (wps == null || wps.size() < 2 || segIdx >= wps.size()) {
            if (!endLogged) {
                endLogged = true;
                routeExhausted = true;
                log("route finished, stop emitting points");
                hideOwnMarkers();
                saveState("routeEnd");
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (lastVisualMs == 0L) {
            lastVisualMs = now;
            if (lastInjectMs == 0L) lastInjectMs = now;
        }
        double dt = (now - lastVisualMs) / 1000.0;
        lastVisualMs = now;
        if (dt < 0.005) dt = 0.005;
        if (dt > 0.5) dt = 0.05; // 卡顿/恢复时不瞬移，按一个正常 tick 处理

        double vFastRule = 1000.0 / (Math.max(0.5, paceTop) * 60.0);
        double vSlowRule = 1000.0 / (Math.max(0.5, paceBottom) * 60.0);
        double lo = Math.max(vSlowRule * 1.05, 1000.0 / (SLOW_PACE * 60.0));
        double hi = Math.min(vFastRule * 0.95, 1000.0 / (FAST_PACE * 60.0));
        if (lo > hi) { lo = vSlowRule * 1.02; hi = Math.max(lo + 0.05, vFastRule * 0.98); }

        // ── 1) 地形：平缓起伏海拔 + Minetti 坡度能量消耗模型 ──
        double ang1 = routeDist * (Math.PI * 2.0) / 400.0 + hillPhase1;
        double ang2 = routeDist * (Math.PI * 2.0) / 140.0 + hillPhase2;
        double altBase = 48.0 + 3.0 * Math.sin(ang1) + 1.2 * Math.sin(ang2);
        double grade = clamp((3.0 * Math.PI * 2.0 / 400.0) * Math.cos(ang1)
                + (1.2 * Math.PI * 2.0 / 140.0) * Math.cos(ang2), -0.22, 0.22);
        modelGrade = grade;
        double cost = minettiCost(grade); // J/(kg·m)
        // 保持同等代谢强度时速度 ∝ 1/cost；真实跑者不完全均速，取指数0.85且限幅
        double gradeFactor = clamp(Math.pow(3.6 / cost, 0.85), 0.82, 1.12);

        // ── 2) 过弯预判（前方12m）──
        double signedTurn = signedLookaheadTurn(wps, segIdx, pathLat, pathLng, 12.0);
        modelTurn = Math.abs(signedTurn);
        double cornerFactor = 1.0;
        if (modelTurn > 8.0) cornerFactor = 1.0 - clamp((modelTurn - 8.0) / 160.0 * 0.30, 0.0, 0.28);

        // ── 3) 配速策略：匀速 / 负分段 / 正分段 / 变速跑 ──
        double progress = routeLengthM > 1.0 ? clamp(routeDist / routeLengthM, 0.0, 1.0) : 0.0;
        double strat = 1.0;
        if (pacingProfile == 1) strat = 0.988 + 0.024 * progress;
        else if (pacingProfile == 2) strat = 1.012 - 0.024 * progress;
        else if (pacingProfile == 3) {
            double ph = Math.exp(-dt / 22.0);
            fartlekOU = fartlekOU * ph + 0.025 * Math.sqrt(Math.max(0.0, 1.0 - ph * ph)) * gaussClip();
            fartlekOU = clamp(fartlekOU, -0.04, 0.04);
            strat = 1.0 + fartlekOU;
        }
        double warmup = 0.02 * Math.exp(-modelT / 25.0);

        // ── 4) 努力程度：双时间尺度 OU + 多频波动 + 偶发冲刺/恢复 ──
        double phiF = Math.exp(-dt / 6.0);
        effortFast = effortFast * phiF + 0.010 * Math.sqrt(Math.max(0.0, 1.0 - phiF * phiF)) * gaussClip();
        effortFast = clamp(effortFast, -0.025, 0.025);
        double phiE = Math.exp(-dt / 50.0);
        effortOU = effortOU * phiE + 0.030 * Math.sqrt(Math.max(0.0, 1.0 - phiE * phiE)) * gaussClip();
        effortOU = clamp(effortOU, -0.07, 0.07);
        speedWavePhase += (Math.PI * 2.0) * dt / 75.0;
        speedWavePhase2 += (Math.PI * 2.0) * dt / 27.0;
        double wave = 0.018 * Math.sin(speedWavePhase) + 0.010 * Math.sin(speedWavePhase2);
        surgeLevel *= Math.exp(-dt / 8.0);
        if (RND.nextDouble() < dt / 90.0) {
            surgeLevel = (RND.nextBoolean() ? 1.0 : -1.0) * (0.25 + RND.nextDouble() * 0.25);
        }
        double effortMult = 1.0 + warmup + (strat - 1.0) + effortFast + effortOU + wave + surgeLevel * 0.10;
        effortMult = clamp(effortMult, 0.82, 1.16);

        // ── 5) 生理：W' 平衡（临界功率模型）+ VO2 动力学 + 疲劳 ──
        double powerNow = reportedSpeed * cost; // W/kg
        double dtPower = powerNow - cpPower;
        wBalance -= dtPower * dt * (dtPower > 0 ? 1.0 : 0.55);
        wBalance = clamp(wBalance, 0.0, wPrimeCap);
        double wFatigue = 1.0 - wBalance / Math.max(1.0, wPrimeCap);
        modelFatigue = wFatigue;
        modelVo2 += (powerNow - modelVo2) * (1.0 - Math.exp(-dt / 30.0));
        vo2Slow += (powerNow - vo2Slow) * (1.0 - Math.exp(-dt / 150.0));
        double vo2Deficit = clamp((powerNow - modelVo2) / Math.max(1.0, cpPower), 0.0, 0.30);
        double fatigueMult = 1.0 - 0.045 * wFatigue - 0.015 * vo2Deficit
                - 0.025 * clamp((modelT - 150.0) / 900.0, 0.0, 1.0);
        if (wFatigue > 0.85) fatigueMult *= 0.97;

        // ── 6) 慢速积分反馈：把整段平均速度拉回目标配速，避免随机过程漂移 ──
        if (modelT > 4.0) {
            double avgV = routeDist / modelT;
            speedIntegral += (baseSpeed - avgV) * dt * 0.05;
            speedIntegral = clamp(speedIntegral, -0.12, 0.12);
        }

        // ── 7) 目标速度 + 二阶动力学（限制加速度/加加速度）──
        double targetSpeed = baseSpeed * effortMult * cornerFactor * gradeFactor * fatigueMult + speedIntegral;
        targetSpeed = clamp(targetSpeed, lo, hi);
        if (!hasLast) { reportedSpeed = clamp(baseSpeed, lo, hi); effortAccel = 0.0; }
        double desiredAcc = (targetSpeed - reportedSpeed) / 4.0;
        desiredAcc = clamp(desiredAcc, -0.22, 0.22);
        effortAccel += (desiredAcc - effortAccel) * (1.0 - Math.exp(-dt / 0.8));
        reportedSpeed += effortAccel * dt;
        if (reportedSpeed > hi) { reportedSpeed = hi; if (effortAccel > 0) effortAccel = 0; }
        if (reportedSpeed < lo) { reportedSpeed = lo; if (effortAccel < 0) effortAccel = 0; }
        double sp = reportedSpeed;

        // ── 8) 步频/步幅：速度联动 + 慢 OU 波动，145~180 步/分 ──
        double phiC = Math.exp(-dt / 20.0);
        cadOU = cadOU * phiC + 0.030 * Math.sqrt(Math.max(0.0, 1.0 - phiC * phiC)) * gaussClip();
        cadOU = clamp(cadOU, -0.08, 0.08);
        cadenceWavePhase += (Math.PI * 2.0) * dt / 34.0;
        double cadTarget = baseCadence * (1.0 + cadOU + 0.03 * Math.sin(cadenceWavePhase))
                + 14.0 * (sp - baseSpeed);
        double cadLo = Math.max(145.0, Math.min(150.0, stepBottom > 0 ? stepBottom : 120) + 10.0);
        double cadHi = Math.min(180.0, Math.max(170.0, stepTop > 0 ? stepTop : 200) - 10.0);
        if (cadLo > cadHi) { cadLo = 145.0; cadHi = 180.0; }
        cadTarget = clamp(cadTarget, cadLo, cadHi);
        if (!hasLast) reportedCadence = baseCadence;
        reportedCadence += (cadTarget - reportedCadence) * (1.0 - Math.exp(-dt / 2.5));
        reportedCadence = clamp(reportedCadence, cadLo, cadHi);
        stepRate = reportedCadence / 60.0;

        // ── 9) 沿路网推进（连续位置），时间归一化航向平滑 ──
        double prevLat = pathLat, prevLng = pathLng;
        double step = sp * dt;
        int guard = 0;
        while (step > 0 && segIdx < wps.size() && guard++ < 10000) {
            double[] w = wps.get(segIdx);
            double d = distMeters(pathLat, pathLng, w[0], w[1]);
            if (d < 0.2) {
                pathLat = w[0]; pathLng = w[1]; segIdx++;
                continue;
            }
            if (d <= step) {
                pathLat = w[0]; pathLng = w[1]; step -= d; segIdx++;
            } else {
                double f = step / d;
                pathLat += (w[0] - pathLat) * f;
                pathLng += (w[1] - pathLng) * f;
                step = 0;
            }
        }
        double disp = distMeters(prevLat, prevLng, pathLat, pathLng);
        routeDist += disp;
        modelT += dt;
        if (disp > 0.005) {
            double newHeading = bearingDeg(prevLat, prevLng, pathLat, pathLng);
            double alpha = 1.0 - Math.exp(-dt / 0.8);
            double diff = angleDiffSigned(newHeading, lastHeading);
            lastHeading = (lastHeading + diff * alpha + 360.0) % 360.0;
        }

        // ── 10) 横向运动：OU 漂移 + 切弯（racing line）+ 步态重心摆动 ──
        double phiD = Math.exp(-dt / 22.0);
        drift = drift * phiD + 0.55 * Math.sqrt(Math.max(0.0, 1.0 - phiD * phiD)) * gaussClip();
        drift = clamp(drift, -2.2, 2.2);
        double cutTarget = clamp(signedTurn / 90.0 * 0.55, -0.6, 0.6);
        cornerCut += (cutTarget - cornerCut) * (1.0 - Math.exp(-dt / 3.0));
        swayPhase += (Math.PI * 2.0) * (reportedCadence / 60.0) * dt;
        double sway = 0.025 * Math.sin(swayPhase);
        double lateral = drift + cornerCut + sway;
        double[] weaved = offsetMeters(pathLat, pathLng, lastHeading + 90.0, lateral);

        // ── 11) GPS 观测模型：慢漂移 OU(25s,0.22m) + 快噪声 OU(1.2s,0.10m) + 偶发多径 ──
        double phiS = Math.exp(-dt / 25.0);
        double sdS = 0.22 * Math.sqrt(Math.max(0.0, 1.0 - phiS * phiS));
        gpsSlowN = gpsSlowN * phiS + sdS * gaussClip();
        gpsSlowE = gpsSlowE * phiS + sdS * gaussClip();
        double phiGv = Math.exp(-dt / 1.2);
        double sdF = 0.10 * Math.sqrt(Math.max(0.0, 1.0 - phiGv * phiGv));
        gpsFastN = gpsFastN * phiGv + sdF * gaussClip();
        gpsFastE = gpsFastE * phiGv + sdF * gaussClip();
        multipathLevel *= Math.exp(-dt / 2.5);
        if (RND.nextDouble() < dt / 150.0) {
            multipathLevel = 0.8 + RND.nextDouble() * 1.6;
            mpAngle = RND.nextDouble() * Math.PI * 2.0;
        }
        // 视觉层（20Hz 箭头）保留轻微慢漂移，确保看起来平滑；快速噪声只保留极小量，避免箭头肉眼抖
        double nVis = gpsSlowN * 0.45 + gpsFastN * 0.15;
        double eVis = gpsSlowE * 0.45 + gpsFastE * 0.15;
        obsLat = weaved[0] + nVis / 111320.0;
        obsLng = weaved[1] + eVis / (111320.0 * Math.cos(Math.toRadians(weaved[0])));
        // 正式 1Hz 采样（App 用它差分算速度/配速）：只带极低频微漂移(σ≈0.07m)，
        // 把每秒的速度抖动压到 ~0.01m/s 以内，避免配速每秒在两个数字间跳动；
        // 轨迹本身的纵向速变来自上层生理/配速模型，横向仍有漂移、切弯、步态摆动保持自然。
        double nOff = gpsSlowN * 0.30;
        double eOff = gpsSlowE * 0.30;
        officialLat = weaved[0] + nOff / 111320.0;
        officialLng = weaved[1] + eOff / (111320.0 * Math.cos(Math.toRadians(weaved[0])));

        gpsAcc += -(gpsAcc - 6.0) * (1.0 - Math.exp(-dt / 30.0)) + 0.06 * Math.sqrt(Math.max(0.001, dt)) * gaussClip();
        gpsAcc = clamp(gpsAcc, 3.0, 14.0);
        altitude += (altBase - altitude) * (1.0 - Math.exp(-dt / 3.0))
                + 0.02 * Math.sqrt(Math.max(0.001, dt)) * gaussClip();
        altitude = clamp(altitude, 38.0, 62.0);

        // ── 12) 20Hz 地图视觉层：自己维护的 Marker 直接 setPosition + moveCamera，无动画滞后 ──
        if (ownMarker != null) {
            pushVisualMap(obsLat, obsLng, (float) lastHeading, sp, altitude, (float) gpsAcc);
        } else {
            // 兜底：若自有 Marker 创建失败，退回高德内置 LocationSource
            pushMapLocation(obsLat, obsLng, (float) lastHeading, sp, altitude, (float) gpsAcc);
        }

        // ── 13) 1Hz 官方采样：严格对齐到整秒边界 ──
        // App 用相邻时间字符串的秒差算配速(j4)。若发出间隔在整秒边界两侧漂移，秒差会在 1s/2s 之间跳，
        // 导致配速在正常值与约 2 倍值之间来回跳。这里改为在每个整秒边界处用前后两个 tick 的位置插值出
        // 精确的边界位置，保证相邻采样永远是「整 1 秒 + 一整秒模型位移」，配速只随生理模型平滑变化。
        long nowSec = now / 1000L;
        if (lastEmitSec < 0L) {
            emitOfficial(now, sp, officialLat, officialLng);
            lastEmitSec = nowSec;
            lastEmitMs = now;
        } else if (nowSec != lastEmitSec) {
            long boundary = nowSec * 1000L;
            double frac = prevTickMs > 0L && now > prevTickMs
                    ? clamp((double) (boundary - prevTickMs) / (double) (now - prevTickMs), 0.0, 1.0)
                    : 1.0;
            double eLat = prevOfficialLat + (officialLat - prevOfficialLat) * frac;
            double eLng = prevOfficialLng + (officialLng - prevOfficialLng) * frac;
            emitOfficial(boundary, sp, eLat, eLng);
            lastEmitSec = nowSec;
            lastEmitMs = now;
        }
        prevOfficialLat = officialLat; prevOfficialLng = officialLng; prevTickMs = now;
    }

    /** 每秒一次的正式注入（与旧版完全相同的 21 参数回调，时间戳为 yyyy-MM-dd HH:mm:ss）。 */
    private static void emitOfficial(long now, double reportSpeed, double injLat, double injLng) {
        try {
            String timeStr = TIME_FMT.format(new Date(now));
            int sats = 9 + RND.nextInt(7);
            float acc = (float) gpsAcc;
            double bearing = lastHeading;
            acc = (float) clamp(acc + multipathLevel * 2.0, 3.0, 18.0);
            Object[] args = new Object[]{
                    sats, injLat, injLng, timeStr, 1, acc, true, altitude,
                    (float) bearing, 1, (float) reportSpeed,
                    -1.0d, -1.0d, 0, "gps", 1, "", "", "gcj02", 1, 0.0d
            };
            injecting = true;
            try {
                injectMethod.invoke(manager, args);
            } finally {
                injecting = false;
            }
            // 内置图层（已透明）只在 1Hz 更新，动画间隔和它的 1s 动画匹配，不再产生落后
            pushMapLocation(injLat, injLng, (float) bearing, reportSpeed, altitude, acc);
            emitted++;
            double actualSpeed = hasLast && lastInjectMs > 0L && now > lastInjectMs
                    ? distMeters(lastInjLat, lastInjLng, injLat, injLng) * 1000.0 / (now - lastInjectMs)
                    : reportSpeed;
            lastInjLat = injLat; lastInjLng = injLng; hasLast = true; lastInjectMs = now;
            if (emitted <= 3 || now - lastModelLogMs >= 5000L) {
                lastModelLogMs = now;
                log("inject #" + emitted + " " + f6(injLat) + "," + f6(injLng)
                        + " seg=" + segIdx + "/" + waypoints.size()
                        + " v=" + f2(reportSpeed) + " pace=" + f2(1000.0 / (reportSpeed * 60.0))
                        + " obs=" + f2(actualSpeed) + " h=" + f2(bearing)
                        + " cad=" + f2(reportedCadence)
                        + " grade=" + f2(modelGrade) + " turn=" + f2(modelTurn)
                        + " W'bal=" + Math.round(wBalance) + "/" + Math.round(wPrimeCap)
                        + " vo2=" + f2(modelVo2) + " fat=" + f2(modelFatigue)
                        + " prof=" + profileName(pacingProfile)
                        + " alt=" + f2(altitude) + " gui=20Hz");
            }
            if (now - lastInjectSaveMs >= 5000L) saveState(null);
        } catch (Throwable t) {
            log("inject invoke fail " + t);
        }
    }
}
