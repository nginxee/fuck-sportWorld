// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.runmod.xposed;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 用 OSM 步行路网（routing.openstreetmap.de 的 foot profile）把「起点→点位」串成
 * 沿路网走的折线，避免直线过去。
 *
 * 坐标系关键：
 *  - 原版 App 内部（AMap/高德）用的是 GCJ-02 坐标
 *  - OSM/OSRM 用 WGS-84
 * 所以：GCJ02 起点/终点 → WGS84 → 请求 OSRM → 折线 WGS84 → 转回 GCJ02 给注入用。
 */
public final class FootRouter {
    private static final String BASE =
            "https://routing.openstreetmap.de/routed-foot/route/v1/foot/";
    private static final double A = 6378245.0;
    private static final double EE = 0.00669342162296594323;
    private static final java.util.Map<String, List<double[]>> CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private FootRouter() {}

    /** 请求失败返回 null。返回值是 GCJ02 的 [lat,lng] 折线（至少 2 个点）。 */
    public static List<double[]> route(double fromGcjLat, double fromGcjLng,
                                       double toGcjLat, double toGcjLng) {
        try {
            double[] f = gcjToWgs(fromGcjLat, fromGcjLng);
            double[] t = gcjToWgs(toGcjLat, toGcjLng);
            String key = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f",
                    f[1], f[0], t[1], t[0]);
            List<double[]> hit = CACHE.get(key);
            if (hit != null) return hit;
            String url = BASE + key + "?overview=full&geometries=geojson&steps=false";
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent", "fuck-sportWorld/1.0");
            conn.setInstanceFollowRedirects(true);
            try {
                if (conn.getResponseCode() != 200) return null;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject root = new JSONObject(sb.toString());
                if (!"Ok".equals(root.optString("code"))) return null;
                JSONArray routes = root.optJSONArray("routes");
                if (routes == null || routes.length() == 0) return null;
                JSONObject geom = routes.getJSONObject(0).optJSONObject("geometry");
                if (geom == null) return null;
                JSONArray coords = geom.optJSONArray("coordinates");
                if (coords == null || coords.length() < 2) return null;
                List<double[]> out = new ArrayList<>();
                for (int i = 0; i < coords.length(); i++) {
                    JSONArray c = coords.getJSONArray(i);
                    double wLng = c.getDouble(0);
                    double wLat = c.getDouble(1);
                    double[] g = wgsToGcj(wLat, wLng);
                    out.add(new double[]{g[0], g[1]});
                }
                if (CACHE.size() > 300) CACHE.clear();
                CACHE.put(key, out);
                List<double[]> rev = new ArrayList<>(out);
                java.util.Collections.reverse(rev);
                CACHE.put(String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f",
                        t[1], t[0], f[1], f[0]), rev);
                return out;
            } finally {
                conn.disconnect();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    public static double[] gcjToWgs(double glat, double glng) {
        double wLat = glat, wLng = glng;
        for (int i = 0; i < 6; i++) {
            double[] g = wgsToGcj(wLat, wLng);
            wLat -= g[0] - glat;
            wLng -= g[1] - glng;
        }
        return new double[]{wLat, wLng};
    }

    public static double[] wgsToGcj(double lat, double lng) {
        if (outOfChina(lat, lng)) return new double[]{lat, lng};
        double dLat = transformLat(lng - 105.0, lat - 35.0);
        double dLng = transformLng(lng - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * Math.PI;
        double magic = Math.sin(radLat);
        magic = 1 - EE * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * Math.PI);
        dLng = (dLng * 180.0) / (A / sqrtMagic * Math.cos(radLat) * Math.PI);
        return new double[]{lat + dLat, lng + dLng};
    }

    private static boolean outOfChina(double lat, double lng) {
        return !(lng >= 72.004 && lng <= 137.8347 && lat >= 0.8293 && lat <= 55.8271);
    }

    private static double transformLat(double x, double y) {
        double ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y
                + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    private static double transformLng(double x, double y) {
        double ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y
                + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return ret;
    }
}
