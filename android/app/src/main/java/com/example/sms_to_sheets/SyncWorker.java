package com.example.sms_to_sheets;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * WorkManager worker that:
 *  1. Scans the full SMS inbox for matching SBI credit messages.
 *  2. POSTs each one to the Apps Script Web App.
 *  3. Reports progress back to the Flutter UI via shared Prefs so the UI
 *     can poll for live status updates.
 */
public class SyncWorker extends Worker {

    public static final String KEY_RESULT_JSON = "result_json";
    private static final String TAG = "SyncWorker";

    public SyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        String webAppUrl = Prefs.getWebAppUrl(ctx);
        if (webAppUrl == null || webAppUrl.trim().isEmpty()) {
            return failWith(ctx, "Web App URL is not configured.");
        }

        // --- Step 1: scan inbox ---
        List<SmsParser.ParsedSms> matches = SmsInboxScanner.scanAll(ctx);
        int totalFound = matches.size();
        int synced     = 0;
        int failed     = 0;
        JSONArray failedDetails = new JSONArray();

        Prefs.saveSyncProgress(ctx, totalFound, 0, 0, "Scanning…");

        // --- Step 2: upload each match ---
        for (SmsParser.ParsedSms sms : matches) {
            try {
                JSONObject payload = new JSONObject();
                payload.put("secret",               AppConstants.SHARED_SECRET);
                payload.put("name",                 sms.name);
                payload.put("phone",                sms.phone);
                payload.put("amount",               sms.amount);
                payload.put("txnId",                sms.txnId);
                payload.put("transactionTimestamp", sms.transactionTimestamp);
                payload.put("rawBody",              ""); // inbox scan has no raw body

                HttpURLConnection conn =
                        (HttpURLConnection) new URL(webAppUrl).openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setDoOutput(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes("UTF-8"));
                }

                int code = conn.getResponseCode();
                String body = readBody(conn);
                conn.disconnect();

                if (code >= 200 && code < 300) {
                    JSONObject resp = new JSONObject(body);
                    String status = resp.optString("status", "");
                    String message = resp.optString("message", "");

                    if (status.startsWith("Credited")) {
                        synced++;
                        Prefs.addCreditRecord(ctx, new CreditRecord(
                                sms.name, sms.phone, sms.amount,
                                sms.txnId != null ? sms.txnId : "",
                                sms.transactionTimestamp, System.currentTimeMillis(),
                                status, status.equals("Credited") ? "" : message));
                    } else {
                        failed++;
                        JSONObject fd = new JSONObject();
                        fd.put("name",   sms.name);
                        fd.put("amount", sms.amount);
                        fd.put("reason", message.isEmpty() ? status : message);
                        failedDetails.put(fd);
                    }
                } else {
                    failed++;
                    JSONObject fd = new JSONObject();
                    fd.put("name",   sms.name);
                    fd.put("amount", sms.amount);
                    fd.put("reason", "HTTP " + code);
                    failedDetails.put(fd);
                }
            } catch (Exception e) {
                failed++;
                try {
                    JSONObject fd = new JSONObject();
                    fd.put("name",   sms.name);
                    fd.put("amount", sms.amount);
                    fd.put("reason", e.getMessage());
                    failedDetails.put(fd);
                } catch (Exception ignored) {}
                Log.w(TAG, "Error uploading SMS for " + sms.name, e);
            }

            // Update live progress after each upload
            Prefs.saveSyncProgress(ctx, totalFound, synced, failed,
                    "Uploading " + (synced + failed) + " / " + totalFound);
        }

        // --- Step 3: save final result ---
        String summary = totalFound == 0
                ? "No matching SMS found in inbox."
                : "Done. Found: " + totalFound +
                  ", Synced: " + synced +
                  ", Not synced: " + failed;
        Prefs.saveSyncProgress(ctx, totalFound, synced, failed, summary);
        Prefs.saveFailedDetails(ctx, failedDetails.toString());

        return Result.success();
    }

    private Result failWith(Context ctx, String reason) {
        Prefs.saveSyncProgress(ctx, 0, 0, 0, "Error: " + reason);
        return Result.failure();
    }

    private String readBody(HttpURLConnection conn) {
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
