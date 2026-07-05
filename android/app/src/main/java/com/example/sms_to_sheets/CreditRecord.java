package com.example.sms_to_sheets;

import org.json.JSONObject;

/**
 * One successfully credited donation entry shown in the Flutter history list.
 * Stored as JSON in SharedPreferences so it survives app restarts.
 */
public class CreditRecord {
    public final String name;
    public final String phone;
    public final double amount;
    public final String txnId;
    public final long transactionTimestamp; // epoch millis - the date on the SMS
    public final long processedTimestamp;   // epoch millis - when the app wrote it
    public final String status;             // "Credited" or "Credited (check note)"
    public final String note;               // mismatch warning, empty string if clean

    public CreditRecord(String name, String phone, double amount, String txnId,
                        long transactionTimestamp, long processedTimestamp,
                        String status, String note) {
        this.name = name;
        this.phone = phone;
        this.amount = amount;
        this.txnId = txnId;
        this.transactionTimestamp = transactionTimestamp;
        this.processedTimestamp = processedTimestamp;
        this.status = status;
        this.note = note;
    }

    public JSONObject toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("phone", phone);
            o.put("amount", amount);
            o.put("txnId", txnId);
            o.put("transactionTimestamp", transactionTimestamp);
            o.put("processedTimestamp", processedTimestamp);
            o.put("status", status);
            o.put("note", note);
            return o;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static CreditRecord fromJson(JSONObject o) {
        try {
            return new CreditRecord(
                    o.getString("name"),
                    o.getString("phone"),
                    o.getDouble("amount"),
                    o.getString("txnId"),
                    o.getLong("transactionTimestamp"),
                    o.getLong("processedTimestamp"),
                    o.getString("status"),
                    o.optString("note", "")
            );
        } catch (Exception e) {
            return null;
        }
    }
}
