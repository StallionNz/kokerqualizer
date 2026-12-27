package org.json;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Pure-JVM {@code org.json.JSONArray} shim used ONLY when running CLI unit tests outside Android.
 */
public class JSONArray {
    private final List<Object> values = new ArrayList<>();

    public JSONArray() {}

    public JSONArray(Collection<?> copyFrom) {
        if (copyFrom != null) {
            for (Object o : copyFrom) values.add(JSONObject.wrap(o));
        }
    }

    JSONArray(List<Object> parsedValues, boolean raw) {
        if (raw && parsedValues != null) {
            values.addAll(parsedValues);
        }
    }

    public JSONArray(String json) throws JSONException {
        if (json == null) throw new JSONException("Null JSON string");
        JSONObject.Parser p = new JSONObject.Parser(json);
        Object parsed = p.parseValue();
        p.skipWs();
        if (!p.eof()) throw new JSONException("Trailing characters at index " + p.pos);
        if (!(parsed instanceof JSONArray)) {
            throw new JSONException("Top-level value is not a JSONArray");
        }
        values.addAll(((JSONArray) parsed).values);
    }

    public int length() {
        return values.size();
    }

    public boolean isNull(int index) {
        Object v = opt(index);
        return v == null || v == JSONObject.NULL;
    }

    public Object get(int index) throws JSONException {
        if (index < 0 || index >= values.size()) {
            throw new JSONException("Index " + index + " out of range [0.." + values.size() + ")");
        }
        Object v = values.get(index);
        return v == null ? JSONObject.NULL : v;
    }

    public Object opt(int index) {
        return (index < 0 || index >= values.size()) ? null : values.get(index);
    }

    public boolean getBoolean(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            if ("true".equalsIgnoreCase((String) v)) return true;
            if ("false".equalsIgnoreCase((String) v)) return false;
        }
        throw new JSONException("Value at " + index + " is not boolean");
    }

    public boolean optBoolean(int index) {
        return optBoolean(index, false);
    }

    public boolean optBoolean(int index, boolean fallback) {
        Object v = opt(index);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            if ("true".equalsIgnoreCase((String) v)) return true;
            if ("false".equalsIgnoreCase((String) v)) return false;
        }
        return fallback;
    }

    public double getDouble(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        throw new JSONException("Value at " + index + " is not double");
    }

    public double optDouble(int index) {
        return optDouble(index, Double.NaN);
    }

    public double optDouble(int index, double fallback) {
        Object v = opt(index);
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            return Double.isNaN(d) || Double.isInfinite(d) ? fallback : d;
        }
        if (v instanceof String) {
            try {
                double d = Double.parseDouble((String) v);
                return Double.isNaN(d) || Double.isInfinite(d) ? fallback : d;
            } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    public int getInt(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try {
                return (int) Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        throw new JSONException("Value at " + index + " is not int");
    }

    public int optInt(int index) {
        return optInt(index, 0);
    }

    public int optInt(int index, int fallback) {
        Object v = opt(index);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try {
                return (int) Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    public long getLong(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return (long) Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        throw new JSONException("Value at " + index + " is not long");
    }

    public long optLong(int index) {
        return optLong(index, 0L);
    }

    public long optLong(int index, long fallback) {
        Object v = opt(index);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return (long) Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    public String getString(int index) throws JSONException {
        Object v = get(index);
        if (v == JSONObject.NULL) throw new JSONException("Value at " + index + " is null");
        return String.valueOf(v);
    }

    public String optString(int index) {
        return optString(index, "");
    }

    public String optString(int index, String fallback) {
        Object v = opt(index);
        if (v == null || v == JSONObject.NULL) return fallback;
        return String.valueOf(v);
    }

    public JSONArray getJSONArray(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof JSONArray) return (JSONArray) v;
        throw new JSONException("Value at " + index + " is not JSONArray");
    }

    public JSONArray optJSONArray(int index) {
        Object v = opt(index);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }

    public JSONObject getJSONObject(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof JSONObject) return (JSONObject) v;
        throw new JSONException("Value at " + index + " is not JSONObject");
    }

    public JSONObject optJSONObject(int index) {
        Object v = opt(index);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }

    public JSONArray put(boolean value) {
        values.add(Boolean.valueOf(value));
        return this;
    }

    public JSONArray put(double value) throws JSONException {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new JSONException("Forbidden numeric value: " + value);
        }
        values.add(Double.valueOf(value));
        return this;
    }

    public JSONArray put(int value) {
        values.add(Integer.valueOf(value));
        return this;
    }

    public JSONArray put(long value) {
        values.add(Long.valueOf(value));
        return this;
    }

    public JSONArray put(Object value) {
        values.add(value == null ? JSONObject.NULL : value);
        return this;
    }

    @Override
    public String toString() {
        try {
            return toString(0);
        } catch (JSONException e) {
            return "[]";
        }
    }

    public String toString(int indentSpaces) throws JSONException {
        StringBuilder sb = new StringBuilder();
        writeTo(sb, indentSpaces, 0);
        return sb.toString();
    }

    void writeTo(StringBuilder sb, int indent, int depth) throws JSONException {
        if (values.isEmpty()) {
            sb.append("[]");
            return;
        }
        sb.append('[');
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(',');
            if (indent > 0) {
                sb.append('\n');
                JSONObject.pad(sb, indent * (depth + 1));
            }
            JSONObject.writeValue(values.get(i), sb, indent, depth + 1);
        }
        if (indent > 0) {
            sb.append('\n');
            JSONObject.pad(sb, indent * depth);
        }
        sb.append(']');
    }
}
