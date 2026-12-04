package mcpack2delver;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads JSON text into maps, lists, strings, Doubles, Booleans and null. It is as forgiving as Minecraft's
 * own reader where packs lean on that: comments, a comma before a closing bracket, strings in single quotes.
 */
final class Json {
    private final String text;
    private int at;

    private Json(String text) {
        this.text = text;
    }

    static Object parse(String text) throws IOException {
        // Some editors put a byte order mark first.
        Json json = new Json(text.startsWith("\uFEFF") ? text.substring(1) : text);
        try {
            return json.value(0);
        } catch (RuntimeException e) {
            throw new IOException("not JSON: " + e);
        }
    }

    private Object value(int depth) throws IOException {
        if (depth > 64) {
            throw new IOException("nested too deep");
        }
        char c = next();
        if (c == '{') {
            at++;
            Map<String, Object> map = new LinkedHashMap<String, Object>();
            while (true) {
                c = next();
                if (c == '}') {
                    at++;
                    return map;
                }
                if (c == ',') {
                    at++;
                    continue;
                }
                String key = string();
                if (next() != ':') {
                    throw new IOException("no colon after \"" + key + "\"");
                }
                at++;
                map.put(key, value(depth + 1));
            }
        }
        if (c == '[') {
            at++;
            List<Object> list = new ArrayList<Object>();
            while (true) {
                c = next();
                if (c == ']') {
                    at++;
                    return list;
                }
                if (c == ',') {
                    at++;
                    continue;
                }
                list.add(value(depth + 1));
            }
        }
        if (c == '"' || c == '\'') {
            return string();
        }
        int from = at;
        while (at < text.length() && ",]}:".indexOf(text.charAt(at)) < 0 && !Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        String word = text.substring(from, at);
        if (word.equals("true") || word.equals("false")) {
            return Boolean.valueOf(word);
        }
        if (word.equals("null")) {
            return null;
        }
        return Double.valueOf(word);
    }

    /** The next character that is not space or part of a comment, without passing it. */
    private char next() throws IOException {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (Character.isWhitespace(c)) {
                at++;
            } else if (c == '/' && text.startsWith("//", at)) {
                int end = text.indexOf('\n', at);
                at = end < 0 ? text.length() : end;
            } else if (c == '/' && text.startsWith("/*", at)) {
                int end = text.indexOf("*/", at + 2);
                at = end < 0 ? text.length() : end + 2;
            } else {
                return c;
            }
        }
        throw new IOException("ends too soon");
    }

    private String string() throws IOException {
        char quote = next();
        if (quote != '"' && quote != '\'') {
            throw new IOException("a string was expected at " + at);
        }
        StringBuilder out = new StringBuilder();
        for (at++; at < text.length(); at++) {
            char c = text.charAt(at);
            if (c == quote) {
                at++;
                return out.toString();
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            c = text.charAt(++at);
            switch (c) {
                case 'n': out.append('\n'); break;
                case 't': out.append('\t'); break;
                case 'r': out.append('\r'); break;
                case 'b': out.append('\b'); break;
                case 'f': out.append('\f'); break;
                case 'u':
                    out.append((char) Integer.parseInt(text.substring(at + 1, at + 5), 16));
                    at += 4;
                    break;
                default: out.append(c);
            }
        }
        throw new IOException("a string never ends");
    }
}
