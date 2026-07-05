package com.example.sms_to_sheets;

import androidx.annotation.NonNull;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.google.common.util.concurrent.ListenableFuture;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.flutter.embedding.android.FlutterActivity;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodChannel;

public class MainActivity extends FlutterActivity {

    private static final String CHANNEL = "com.example.sms_to_sheets/scan";

    @Override
    public void configureFlutterEngine(@NonNull FlutterEngine flutterEngine) {
        super.configureFlutterEngine(flutterEngine);

        new MethodChannel(flutterEngine.getDartExecutor().getBinaryMessenger(), CHANNEL)
                .setMethodCallHandler((call, result) -> {
                    switch (call.method) {

                        case "getConfig":
                            result.success(getConfig());
                            break;

                        case "saveConfig":
                            String url = call.argument("webAppUrl");
                            if (url != null) Prefs.setWebAppUrl(this, url);
                            result.success(null);
                            break;

                        case "startSync":
                            startSync();
                            result.success(null);
                            break;

                        case "getSyncStatus":
                            result.success(getSyncStatus());
                            break;

                        case "getHistory":
                            result.success(serializeHistory());
                            break;

                        case "clearHistory":
                            Prefs.clearCreditHistory(this);
                            result.success(null);
                            break;

                        case "getPendingMembers":
                            // Delegates to Apps Script - just proxies the result
                            // The actual query happens in the script via a GET request
                            fetchPendingMembers(call.argument("webAppUrl"), result);
                            break;

                        default:
                            result.notImplemented();
                    }
                });
    }

    private void startSync() {
        Prefs.saveSyncProgress(this, 0, 0, 0, "Starting…");
        Prefs.setSyncRunning(this, true);
        OneTimeWorkRequest request =
                new OneTimeWorkRequest.Builder(SyncWorker.class).build();
        WorkManager wm = WorkManager.getInstance(this);
        wm.enqueue(request);

        // Mark sync as no longer running once the worker finishes
        wm.getWorkInfoByIdLiveData(request.getId())
                .observe(this, info -> {
                    if (info != null && info.getState().isFinished()) {
                        Prefs.setSyncRunning(this, false);
                    }
                });
    }

    private Map<String, Object> getConfig() {
        Map<String, Object> m = new HashMap<>();
        m.put("webAppUrl",    Prefs.getWebAppUrl(this));
        m.put("syncRunning",  Prefs.isSyncRunning(this));
        return m;
    }

    private Map<String, Object> getSyncStatus() {
        Map<String, Object> m = new HashMap<>();
        m.put("total",      Prefs.getSyncTotal(this));
        m.put("synced",     Prefs.getSyncSynced(this));
        m.put("failed",     Prefs.getSyncFailed(this));
        m.put("status",     Prefs.getSyncStatus(this));
        m.put("running",    Prefs.isSyncRunning(this));
        m.put("failedDetails", Prefs.getFailedDetails(this));
        return m;
    }

    private List<Map<String, Object>> serializeHistory() {
        List<CreditRecord> records = Prefs.getCreditHistory(this);
        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH);
        List<Map<String, Object>> out = new ArrayList<>();
        for (CreditRecord r : records) {
            Map<String, Object> m = new HashMap<>();
            m.put("name",        r.name);
            m.put("phone",       r.phone);
            m.put("amount",      r.amount);
            m.put("txnId",       r.txnId);
            m.put("date",        sdf.format(new Date(r.transactionTimestamp)));
            m.put("processedAt", sdf.format(new Date(r.processedTimestamp)));
            m.put("status",      r.status);
            m.put("note",        r.note);
            out.add(m);
        }
        return out;
    }

    private void fetchPendingMembers(String webAppUrl, MethodChannel.Result result) {
        // Run network call off the main thread
        new Thread(() -> {
            try {
                String url = (webAppUrl != null && !webAppUrl.isEmpty())
                        ? webAppUrl : Prefs.getWebAppUrl(this);
                String fullUrl = url + "?action=getPending&secret=" +
                        java.net.URLEncoder.encode(AppConstants.SHARED_SECRET, "UTF-8");
                java.net.HttpURLConnection conn =
                        (java.net.HttpURLConnection) new java.net.URL(fullUrl).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);

                java.io.BufferedReader br = new java.io.BufferedReader(
                        new java.io.InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                conn.disconnect();

                runOnUiThread(() -> result.success(sb.toString()));
            } catch (Exception e) {
                runOnUiThread(() -> result.error("FETCH_ERROR", e.getMessage(), null));
            }
        }).start();
    }
}
