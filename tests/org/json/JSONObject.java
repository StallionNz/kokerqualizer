package org.json;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-JVM {@code org.json.JSONObject} shim used ONLY when running CLI unit tests outside the
 * Android runtime (where {@code android.jar} ships stub methods that throw {@code Stub!}).
 */
public class JSONObject {
    public static final Object NULL = new Object() {
        @Override public boolean equals(Object o) { return o == this || o == null; }
        @Override public int hashCode() { return 0; }
        @Override public String toString() { return "null"; }
    };

    private final LinkedHashMap<String, Object> map = new LinkedHashMap<>();

    public JSONObject() {}

    public JSONObject(Map<?, ?> copyFrom) {
        if (copyFrom != null) {
            for (Map.Entry<?, ?> e : copyFrom.entrySet()) {
                if (e.getKey() != null) {
                    map.put(String.valueOf(e.getKey()), wrap(e.getValue()));
                }
            }
        }
    }

    public JSONObject(String json) throws JSONException {
        if (json == null) throw new JSONException("Null JSON string");
        Parser p = new Parser(json);
        Object parsed = p.parseValue();
        p.skipWs();
        if (!p.eof()) throw new JSONException("Trailing characters at index " + p.pos);
        if (!(parsed instanceof JSONObject)) {
            throw new JSONException("Top-level value is not a JSONObject");
        }
        this.map.putAll(((JSONObject) parsed).map);
    }

    public int length() {
        return map.size();
    }

    public boolean has(String name) {
        return map.containsKey(name);
    }

    public boolean isNull(String name) {
        Object v = map.get(name);
        return v == null || v == NULL;
    }

    public Iterator<String> keys() {
        return map.keySet().iterator();
    }

    public JSONArray names() {
        if (map.isEmpty()) return null;
        return new JSONArray(new ArrayList<Object>(map.keySet()));
    }

    public Object get(String name) throws JSONException {
        if (name == null || !map.containsKey(name)) {
            throw new JSONException("No value for " + name);
        }
        Object v = map.get(name);
        return v == null ? NULL : v;
    }

    public Object opt(String name) {
        return name == null ? null : map.get(name);
    }

    public boolean getBoolean(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            if ("true".equalsIgnoreCase((String) v)) return true;
            if ("false".equalsIgnoreCase((String) v)) return false;
        }
        throw new JSONException("Value at " + name + " is not boolean");
    }

    public boolean optBoolean(String name) {
        return optBoolean(name, false);
    }

    public boolean optBoolean(String name, boolean fallback) {
        Object v = opt(name);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            if ("true".equalsIgnoreCase((String) v)) return true;
            if ("false".equalsIgnoreCase((String) v)) return false;
        }
        return fallback;
    }

    public double getDouble(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        throw new JSONException("Value at " + name + " is not double");
    }

    public double optDouble(String name) {
        return optDouble(name, Double.NaN);
    }

    public double optDouble(String name, double fallback) {
        Object v = opt(name);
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

    public int getInt(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try {
                return (int) Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        throw new JSONException("Value at " + name + " is not int");
    }

    public int optInt(String name) {
        return optInt(name, 0);
    }

    public int optInt(String name, int fallback) {
        Object v = opt(name);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try {
                return (int) Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    public long getLong(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return (long) Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        throw new JSONException("Value at " + name + " is not long");
    }

    public long optLong(String name) {
        return optLong(name, 0L);
    }

    public long optLong(String name, long fallback) {
        Object v = opt(name);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return (long) Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    public String getString(String name) throws JSONException {
        Object v = get(name);
        if (v == NULL) throw new JSONException("Value at " + name + " is null");
        if (v instanceof String) return (String) v;
        return String.valueOf(v);
    }

    public String optString(String name) {
        return optString(name, "");
    }

    public String optString(String name, String fallback) {
        Object v = opt(name);
        if (v == null || v == NULL) return fallback;
        return String.valueOf(v);
    }

    public JSONArray getJSONArray(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof JSONArray) return (JSONArray) v;
        throw new JSONException("Value at " + name + " is not JSONArray");
    }

    public JSONArray optJSONArray(String name) {
        Object v = opt(name);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }

    public JSONObject getJSONObject(String name) throws JSONException {
        Object v = get(name);
        if (v instanceof JSONObject) return (JSONObject) v;
        throw new JSONException("Value at " + name + " is not JSONObject");
    }

    public JSONObject optJSONObject(String name) {
        Object v = opt(name);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }

    public JSONObject put(String name, boolean value) throws JSONException {
        return put(name, Boolean.valueOf(value));
    }

    public JSONObject put(String name, double value) throws JSONException {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new JSONException("Forbidden numeric value: " + value);
        }
        return put(name, Double.valueOf(value));
    }

    public JSONObject put(String name, int value) throws JSONException {
        return put(name, Integer.valueOf(value));
    }

    public JSONObject put(String name, long value) throws JSONException {
        return put(name, Long.valueOf(value));
    }

    public JSONObject put(String name, Object value) throws JSONException {
        if (name == null) throw new JSONException("Null key");
        if (value == null) {
            map.remove(name);
        } else {
            map.put(name, value);
        }
        return this;
    }

    public Object remove(String name) {
        return map.remove(name);
    }

    public static Object wrap(Object o) {
        if (o == null || o == NULL) return NULL;
        if (o instanceof JSONObject || o instanceof JSONArray
                || o instanceof Boolean || o instanceof Number || o instanceof String) {
            return o;
        }
        if (o instanceof Collection) return new JSONArray((Collection<?>) o);
        if (o instanceof Map) return new JSONObject((Map<?, ?>) o);
        return String.valueOf(o);
    }

    public static String quote(String data) {
        if (data == null) return "\"\"";
        StringBuilder sb = new StringBuilder(data.length() + 2);
        sb.append('"');
        for (int i = 0; i < data.length(); i++) {
            char c = data.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
        return sb.toString();
    }

    @Override
    public String toString() {
        try {
            return toString(0);
        } catch (JSONException e) {
            return "{}";
        }
    }

    public String toString(int indentSpaces) throws JSONException {
        StringBuilder sb = new StringBuilder();
        writeValue(this, sb, indentSpaces, 0);
        return sb.toString();
    }

    static void writeValue(Object value, StringBuilder sb, int indent, int depth) throws JSONException {
        if (value == null || value == NULL) {
            sb.append("null");
        } else if (value instanceof JSONObject) {
            ((JSONObject) value).writeTo(sb, indent, depth);
        } else if (value instanceof JSONArray) {
            ((JSONArray) value).writeTo(sb, indent, depth);
        } else if (value instanceof String) {
            sb.append(quote((String) value));
        } else if (value instanceof Boolean) {
            sb.append(value.toString());
        } else if (value instanceof Number) {
            double d = ((Number) value).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new JSONException("Non-finite number in JSON");
            }
            if (value instanceof Integer || value instanceof Long) {
                sb.append(value.toString());
            } else if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                sb.append((long) d);
            } else {
                sb.append(value.toString());
            }
        } else {
            sb.append(quote(String.valueOf(value)));
        }
    }

    void writeTo(StringBuilder sb, int indent, int depth) throws JSONException {
        if (map.isEmpty()) {
            sb.append("{}");
            return;
        }
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            if (indent > 0) {
                sb.append('\n');
                pad(sb, indent * (depth + 1));
            }
            sb.append(quote(e.getKey())).append(indent > 0 ? ": " : ":");
            writeValue(e.getValue(), sb, indent, depth + 1);
        }
        if (indent > 0) {
            sb.append('\n');
            pad(sb, indent * depth);
        }
        sb.append('}');
    }

    static void pad(StringBuilder sb, int spaces) {
        for (int i = 0; i < spaces; i++) sb.append(' ');
    }

    static final class Parser {
        final String s;
        int pos = 0;

        Parser(String s) {
            this.s = s;
        }

        boolean eof() {
            return pos >= s.length();
        }

        void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
                else break;
            }
        }

        Object parseValue() throws JSONException {
            skipWs();
            if (eof()) throw new JSONException("Unexpected end of JSON");
            char c = s.charAt(pos);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (c == 't' || c == 'f') return parseBoolean();
            if (c == 'n') return parseNull();
            if (c == '-' || (c >= '0' && c <= '9')) return parseNumber();
            throw new JSONException("Unexpected character '" + c + "' at " + pos);
        }

        private JSONObject parseObject() throws JSONException {
            pos++; // '{'
            JSONObject obj = new JSONObject();
            skipWs();
            if (!eof() && s.charAt(pos) == '}') {
                pos++;
                return obj;
            }
            while (true) {
                skipWs();
                if (eof() || s.charAt(pos) != '"') {
                    throw new JSONException("Expected string key at " + pos);
                }
                String key = parseString();
                skipWs();
                if (eof() || s.charAt(pos) != ':') {
                    throw new JSONException("Expected ':' at " + pos);
                }
                pos++;
                Object val = parseValue();
                obj.map.put(key, val);
                skipWs();
                if (eof()) throw new JSONException("Unterminated JSONObject");
                char next = s.charAt(pos);
                if (next == '}') {
                    pos++;
                    return obj;
                }
                if (next != ',') {
                    throw new JSONException("Expected ',' or '}' at " + pos);
                }
                pos++;
            }
        }

        private JSONArray parseArray() throws JSONException {
            pos++; // '['
            List<Object> items = new ArrayList<>();
            skipWs();
            if (!eof() && s.charAt(pos) == ']') {
                pos++;
                return new JSONArray(items, true);
            }
            while (true) {
                items.add(parseValue());
                skipWs();
                if (eof()) throw new JSONException("Unterminated JSONArray");
                char next = s.charAt(pos);
                if (next == ']') {
                    pos++;
                    return new JSONArray(items, true);
                }
                if (next != ',') {
                    throw new JSONException("Expected ',' or ']' at " + pos);
                }
                pos++;
            }
        }

        private String parseString() throws JSONException {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c < 0x20) throw new JSONException("Unescaped control char in string");
                if (c == '\\') {
                    if (eof()) throw new JSONException("Unterminated escape");
                    char esc = s.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > s.length()) throw new JSONException("Incomplete \\u escape");
                            String hex = s.substring(pos, pos + 4);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException e) {
                                throw new JSONException("Invalid \\u escape: " + hex);
                            }
                            pos += 4;
                            break;
                        default:
                            throw new JSONException("Invalid escape \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new JSONException("Unterminated string");
        }

        private Boolean parseBoolean() throws JSONException {
            if (s.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            throw new JSONException("Invalid boolean literal at " + pos);
        }

        private Object parseNull() throws JSONException {
            if (s.startsWith("null", pos)) {
                pos += 4;
                return NULL;
            }
            throw new JSONException("Invalid null literal at " + pos);
        }

        private Number parseNumber() throws JSONException {
            int start = pos;
            if (s.charAt(pos) == '-') pos++;
            if (eof()) throw new JSONException("Incomplete number");
            boolean isFloat = false;
            if (s.charAt(pos) == '0') {
                pos++;
            } else if (s.charAt(pos) >= '1' && s.charAt(pos) <= '9') {
                while (!eof() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
            } else {
                throw new JSONException("Invalid number at " + start);
            }
            if (!eof() && s.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                if (eof() || s.charAt(pos) < '0' || s.charAt(pos) > '9') {
                    throw new JSONException("Invalid fractional number at " + start);
                }
                while (!eof() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
            }
            if (!eof() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (!eof() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
                if (eof() || s.charAt(pos) < '0' || s.charAt(pos) > '9') {
                    throw new JSONException("Invalid exponent at " + start);
                }
                while (!eof() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
            }
            String token = s.substring(start, pos);
            try {
                if (!isFloat) {
                    long lv = Long.parseLong(token);
                    if (lv >= Integer.MIN_VALUE && lv <= Integer.MAX_VALUE) {
                        return Integer.valueOf((int) lv);
                    }
                    return Long.valueOf(lv);
                }
                double dv = Double.parseDouble(token);
                if (Double.isNaN(dv) || Double.isInfinite(dv)) {
                    throw new JSONException("Number overflow at " + start);
                }
                return Double.valueOf(dv);
            } catch (NumberFormatException e) {
                double dv;
                try {
                    dv = Double.parseDouble(token);
                } catch (NumberFormatException e2) {
                    throw new JSONException("Invalid number: " + token);
                }
                if (Double.isNaN(dv) || Double.isInfinite(dv)) {
                    throw new JSONException("Number overflow: " + token);
                }
                return Double.valueOf(dv);
            }
        }
    }
}
