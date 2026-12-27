package org.json;

/**
 * Pure-JVM {@code org.json.JSONException} shim used ONLY by CLI unit tests outside Android.
 */
public class JSONException extends Exception {
    private static final long serialVersionUID = 1L;

    public JSONException(String s) {
        super(s);
    }

    public JSONException(String message, Throwable cause) {
        super(message, cause);
    }

    public JSONException(Throwable cause) {
        super(cause);
    }
}
