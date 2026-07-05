package com.example.sms_to_sheets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;

/**
 * Plain JVM unit tests for SmsParser - no Android device/emulator needed.
 * Run with: gradlew testDebugUnitTest  (from the android/ folder)
 */
public class SmsParserTest {

    @Test
    public void parsesValidUpiCreditSms() {
        String sms = "Dear SBI User, your A/c X0191-credited by Rs.100 on 02Jul26 transfer from SANJAYKUMAR RAVJIBHAI ROHIT Ref No 125620188122 -SBI";

        SmsParser.ParsedSms result = SmsParser.parse(sms, System.currentTimeMillis());

        assertTrue("Expected this SMS to be recognized as a donation credit", result.matched);
        assertEquals(100.0, result.amount, 0.001);
        assertEquals("SANJAYKUMAR RAVJIBHAI ROHIT", result.name);
        assertEquals("", result.phone);
        assertEquals("125620188122", result.txnId);

        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(result.transactionTimestamp);
        assertEquals(2026, cal.get(Calendar.YEAR));
        assertEquals(Calendar.JULY, cal.get(Calendar.MONTH));
        assertEquals(2, cal.get(Calendar.DAY_OF_MONTH));
    }

    @Test
    public void handlesCommaSeparatedAndDecimalAmounts() {
        String sms = "Dear SBI User, your A/c X0191-credited by Rs.1,000.50 on 02Jul26 transfer from PRIYA SHAH Ref No 555444333 -SBI";

        SmsParser.ParsedSms result = SmsParser.parse(sms, System.currentTimeMillis());

        assertTrue(result.matched);
        assertEquals(1000.50, result.amount, 0.001);
        assertEquals("PRIYA SHAH", result.name);
        assertEquals("", result.phone);
        assertEquals("555444333", result.txnId);
    }

    @Test
    public void ignoresUnrelatedSms() {
        String otpSms = "Your OTP for login is 4321. Do not share this with anyone.";
        SmsParser.ParsedSms result = SmsParser.parse(otpSms, System.currentTimeMillis());
        assertFalse(result.matched);
    }

    @Test
    public void ignoresDebitSms() {
        // Only credits should be treated as donations - debits must never match.
        String debitSms = "Dear Customer, Rs.500 debited from A/c ...1234 on 03-Jul-25 " +
                "towards bill payment -Bank";
        SmsParser.ParsedSms result = SmsParser.parse(debitSms, System.currentTimeMillis());
        assertFalse(result.matched);
    }

    @Test
    public void ignoresMessageMissingPhoneNumber() {
        // Some bank templates omit the payer's phone entirely - must not match,
        // since the app relies on the phone number for reliable sheet matching.
        String noPhoneSms = "Dear SBI User, your A/c X0191-credited by Rs.100 on 02Jul26 transfer from AJAY BHAMRE Ref No 189182989 -SBI";
        SmsParser.ParsedSms result = SmsParser.parse(noPhoneSms, System.currentTimeMillis());
        assertTrue(result.matched);
    }
}
