// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.runmod.xposed;

import android.app.Application;
import android.content.ContextWrapper;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

/**
 * LSPosed 入口。
 * 易盾加固会把真实 Application 放进自定义 ClassLoader，所以这里在
 * ContextWrapper.attachBaseContext / Application.onCreate 时反复试探，直到
 * 当前 ClassLoader 能加载到业务类 OooOOO 才安装 hook。
 */
public class HookEntry implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(final LoadPackageParam lpparam) throws Throwable {
        if (!"com.zjwh.android_wh_physicalfitness".equals(lpparam.packageName)) return;
        XposedBridge.log("fuck-sportWorld: loaded pkg=" + lpparam.packageName + " process=" + lpparam.processName);

        try {
            XposedBridge.hookAllMethods(ContextWrapper.class, "attachBaseContext", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Application) {
                        tryInstall((Application) param.thisObject, lpparam);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("fuck-sportWorld: hook attachBaseContext fail " + t);
        }

        try {
            XposedBridge.hookAllMethods(Application.class, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Application) {
                        tryInstall((Application) param.thisObject, lpparam);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("fuck-sportWorld: hook Application.onCreate fail " + t);
        }
    }

    private static void tryInstall(Application app, LoadPackageParam lpparam) {
        if (Hooks.isInstalled()) return;
        try {
            ClassLoader cl = app.getClassLoader();
            if (cl == null) cl = lpparam.classLoader;
            if (cl == null) return;
            try {
                XposedHelpers.findClass("com.zjwh.android_wh_physicalfitness.utils.sport.plugin.OooOOO", cl);
            } catch (Throwable notYet) {
                // 还在壳的 classloader 阶段
                return;
            }
            Hooks.install(cl, app);
        } catch (Throwable t) {
            XposedBridge.log("fuck-sportWorld: tryInstall error " + t);
        }
    }
}
