package com.example.sms_to_sheets;

/**
 * Compile-time constants.
 *
 * SHARED_SECRET must match the value set in your Apps Script project:
 *   Project Settings > Script Properties > SHARED_SECRET
 *
 * Change this value and rebuild the APK whenever you rotate the secret.
 * It is never shown in the UI.
 *
 * The Web App URL is configured at runtime from the app's settings screen.
 */
public final class AppConstants {

    private AppConstants() {}

    // >>>  SET THIS BEFORE BUILDING  <<<
    public static final String SHARED_SECRET = "YOUR_SECRET_HERE";
}
