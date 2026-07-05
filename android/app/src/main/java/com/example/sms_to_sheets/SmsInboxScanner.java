package com.example.sms_to_sheets;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the device SMS inbox and returns all messages that match
 * the SBI credit pattern via SmsParser.
 */
public class SmsInboxScanner {

    public static class RawSms {
        public final String body;
        public final long   timestamp;
        RawSms(String body, long timestamp) {
            this.body = body;
            this.timestamp = timestamp;
        }
    }

    /**
     * Returns every parsed donation SMS found in the inbox (all time).
     * Runs on the calling thread - call from a background thread / WorkManager.
     */
    public static List<SmsParser.ParsedSms> scanAll(Context context) {
        List<SmsParser.ParsedSms> results = new ArrayList<>();
        Uri uri = Uri.parse("content://sms/inbox");
        String[] projection = {"body", "date"};

        try (Cursor cursor = context.getContentResolver()
                .query(uri, projection, null, null, "date DESC")) {
            if (cursor == null) return results;
            int bodyIdx = cursor.getColumnIndexOrThrow("body");
            int dateIdx = cursor.getColumnIndexOrThrow("date");
            while (cursor.moveToNext()) {
                String body = cursor.getString(bodyIdx);
                long   date = cursor.getLong(dateIdx);
                SmsParser.ParsedSms parsed = SmsParser.parse(body, date);
                if (parsed.matched) results.add(parsed);
            }
        } catch (Exception e) {
            // Permissions not granted or content provider unavailable.
        }
        return results;
    }
}
