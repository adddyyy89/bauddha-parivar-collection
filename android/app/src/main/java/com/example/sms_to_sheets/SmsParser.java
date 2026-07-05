package com.example.sms_to_sheets;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts structured data from a UPI credit SMS matching this template:
 *
 *   "Dear Customer, Rs.100 credited to A/c ...1234 on 03-Jul-25
 *    from AJAY BHAMRE 9574965569 via UPI Ref No 189182989 -Bank"
 *
 * If your bank/PSP sends a different wording, add another Pattern here and
 * try it in parse() as a fallback - keep each template isolated so one
 * format's regex can't accidentally match another format's message.
 */
public class SmsParser {

    // Group 1: amount, Group 2: date (dd-MMM-yy), Group 3: name, Group 4: phone, Group 5: txn id
    private static final Pattern UPI_CREDIT_PATTERN = Pattern.compile(
            "Rs\\.?\\s?([\\d,]+\\.?\\d*)\\s+credited.*?on\\s+(\\d{2}-[A-Za-z]{3}-\\d{2}).*?" +
            "from\\s+([A-Za-z ]+?)\\s+(\\d{10})\\s+via\\s+UPI\\s+Ref\\s+No\\.?\\s*(\\d+)",
            Pattern.CASE_INSENSITIVE
    );

    public static class ParsedSms {
        public final boolean matched;
        public final double amount;
        public final String name;
        public final String phone;
        public final String txnId;
        public final long transactionTimestamp; // epoch millis

        private ParsedSms(boolean matched, double amount, String name, String phone,
                           String txnId, long transactionTimestamp) {
            this.matched = matched;
            this.amount = amount;
            this.name = name;
            this.phone = phone;
            this.txnId = txnId;
            this.transactionTimestamp = transactionTimestamp;
        }

        static ParsedSms noMatch() {
            return new ParsedSms(false, 0, null, null, null, 0);
        }
    }

    /**
     * @param body                  full SMS text
     * @param smsReceivedTimestamp  fallback timestamp (device-received time) used only
     *                              if the date embedded in the message can't be parsed
     */
    public static ParsedSms parse(String body, long smsReceivedTimestamp) {
        Matcher m = UPI_CREDIT_PATTERN.matcher(body);
        if (!m.find()) return ParsedSms.noMatch();

        double amount;
        try {
            amount = Double.parseDouble(m.group(1).replace(",", ""));
        } catch (NumberFormatException e) {
            return ParsedSms.noMatch();
        }

        String name = m.group(3).trim();
        String phone = m.group(4);
        String txnId = m.group(5);

        long timestamp = smsReceivedTimestamp;
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("dd-MMM-yy", Locale.ENGLISH);
            Date parsedDate = sdf.parse(m.group(2));
            if (parsedDate != null) timestamp = parsedDate.getTime();
        } catch (Exception e) {
            // Keep the fallback timestamp - still usable, just less precise.
        }

        return new ParsedSms(true, amount, name, phone, txnId, timestamp);
    }
}
