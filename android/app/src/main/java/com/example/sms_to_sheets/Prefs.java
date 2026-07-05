package com.example.sms_to_sheets;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class Prefs {
    private static final String FILE              = "sms_to_sheets_prefs";
    private static final String KEY_WEB_APP_URL   = "web_app_url";
    private static final String KEY_HISTORY       = "credit_history";
    private static final String KEY_SYNC_TOTAL    = "sync_total";
    private static final String KEY_SYNC_SYNCED   = "sync_synced";
    private static final String KEY_SYNC_FAILED   = "sync_failed";
    private static final String KEY_SYNC_STATUS   = "sync_status";
    private static final String KEY_SYNC_RUNNING  = "sync_running";
    private static final String KEY_FAILED_DETAIL = "failed_details";
    private static final int    MAX_HISTORY       = 200;

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // --- Web App URL ---
    public static String getWebAppUrl(Context ctx) {
        return prefs(ctx).getString(KEY_WEB_APP_URL, "");
    }
    public static void setWebAppUrl(Context ctx, String url) {
        prefs(ctx).edit().putString(KEY_WEB_APP_URL, url).apply();
    }

    // --- Sync progress (written by SyncWorker, read by Flutter via MainActivity) ---
    public static void saveSyncProgress(Context ctx, int total, int synced, int failed, String status) {
        prefs(ctx).edit()
                .putInt(KEY_SYNC_TOTAL,   total)
                .putInt(KEY_SYNC_SYNCED,  synced)
                .putInt(KEY_SYNC_FAILED,  failed)
                .putString(KEY_SYNC_STATUS, status)
                .apply();
    }
    public static void setSyncRunning(Context ctx, boolean running) {
        prefs(ctx).edit().putBoolean(KEY_SYNC_RUNNING, running).apply();
    }
    public static boolean isSyncRunning(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SYNC_RUNNING, false);
    }

    public static int  getSyncTotal(Context ctx)  { return prefs(ctx).getInt(KEY_SYNC_TOTAL,  0); }
    public static int  getSyncSynced(Context ctx) { return prefs(ctx).getInt(KEY_SYNC_SYNCED, 0); }
    public static int  getSyncFailed(Context ctx) { return prefs(ctx).getInt(KEY_SYNC_FAILED, 0); }
    public static String getSyncStatus(Context ctx) {
        return prefs(ctx).getString(KEY_SYNC_STATUS, "");
    }

    public static void saveFailedDetails(Context ctx, String json) {
        prefs(ctx).edit().putString(KEY_FAILED_DETAIL, json).apply();
    }
    public static String getFailedDetails(Context ctx) {
        return prefs(ctx).getString(KEY_FAILED_DETAIL, "[]");
    }

    // --- Credit history ---
    public static void addCreditRecord(Context ctx, CreditRecord record) {
        List<CreditRecord> list = getCreditHistory(ctx);
        // Deduplicate by txnId to avoid double-counting on repeated syncs
        for (CreditRecord existing : list) {
            if (existing.txnId.equals(record.txnId) && !record.txnId.isEmpty()) return;
        }
        list.add(0, record);
        if (list.size() > MAX_HISTORY) list = list.subList(0, MAX_HISTORY);
        JSONArray arr = new JSONArray();
        for (CreditRecord r : list) arr.put(r.toJson());
        prefs(ctx).edit().putString(KEY_HISTORY, arr.toString()).apply();
    }
    public static List<CreditRecord> getCreditHistory(Context ctx) {
        List<CreditRecord> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(ctx).getString(KEY_HISTORY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                CreditRecord r = CreditRecord.fromJson(arr.getJSONObject(i));
                if (r != null) list.add(r);
            }
        } catch (Exception ignored) {}
        return list;
    }
    public static void clearCreditHistory(Context ctx) {
        prefs(ctx).edit().remove(KEY_HISTORY).apply();
    }
}
