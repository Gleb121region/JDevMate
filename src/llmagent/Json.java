package llmagent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small JSON codec to keep the extension self-contained on JDeveloper's Java 8 runtime. */
final class Json {
    private Json() {
    }

    static Object parse(String text) throws IllegalArgumentException {
        Parser parser = new Parser(text);
        Object value = parser.value();
        parser.space();
        if (!parser.done()) {
            throw new IllegalArgumentException(Messages.TRAILING_JSON.text());
        }
        return value;
    }

    static String stringify(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object value) {
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException(Messages.OBJECT_REQUIRED.text());
        }
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    static List<Object> array(Object value) {
        if (!(value instanceof List)) {
            throw new IllegalArgumentException(Messages.ARRAY_REQUIRED.text());
        }
        return (List<Object>) value;
    }

    private static void write(Object value, StringBuilder out) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof String) {
            quote((String) value, out);
        } else if (value instanceof Number || value instanceof Boolean) {
            out.append(value.toString());
        } else if (value instanceof Map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                quote(String.valueOf(entry.getKey()), out);
                out.append(':');
                write(entry.getValue(), out);
            }
            out.append('}');
        } else if (value instanceof Iterable) {
            out.append('[');
            boolean first = true;
            for (Object element : (Iterable<?>) value) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                write(element, out);
            }
            out.append(']');
        } else {
            quote(String.valueOf(value), out);
        }
    }

    private static void quote(String value, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
            case '"': out.append("\\\""); break;
            case '\\': out.append("\\\\"); break;
            case '\b': out.append("\\b"); break;
            case '\f': out.append("\\f"); break;
            case '\n': out.append("\\n"); break;
            case '\r': out.append("\\r"); break;
            case '\t': out.append("\\t"); break;
            default:
                if (c < 0x20) {
                    String hex = Integer.toHexString(c);
                    out.append("\\u");
                    for (int pad = hex.length(); pad < 4; pad++) {
                        out.append('0');
                    }
                    out.append(hex);
                } else {
                    out.append(c);
                }
            }
        }
        out.append('"');
    }

    private static final class Parser {
        private final String text;
        private int index;

        Parser(String text) {
            this.text = text == null ? "" : text;
        }

        boolean done() {
            return index >= text.length();
        }

        void space() {
            while (!done() && Character.isWhitespace(text.charAt(index))) {
                index++;
            }
        }

        Object value() {
            space();
            if (done()) {
                throw error(Messages.JSON_REQUIRED.text());
            }
            char c = text.charAt(index);
            if (c == '{') {
                return objectValue();
            }
            if (c == '[') {
                return arrayValue();
            }
            if (c == '"') {
                return stringValue();
            }
            if (c == 't') {
                literal("true");
                return Boolean.TRUE;
            }
            if (c == 'f') {
                literal("false");
                return Boolean.FALSE;
            }
            if (c == 'n') {
                literal("null");
                return null;
            }
            return numberValue();
        }

        private Map<String, Object> objectValue() {
            LinkedHashMap<String, Object> result = new LinkedHashMap<String, Object>();
            index++;
            space();
            if (take('}')) {
                return result;
            }
            while (true) {
                space();
                if (done() || text.charAt(index) != '"') {
                    throw error(Messages.STRING_KEY.text());
                }
                String key = stringValue();
                space();
                expect(':');
                result.put(key, value());
                space();
                if (take('}')) {
                    return result;
                }
                expect(',');
            }
        }

        private List<Object> arrayValue() {
            List<Object> result = new ArrayList<Object>();
            index++;
            space();
            if (take(']')) {
                return result;
            }
            while (true) {
                result.add(value());
                space();
                if (take(']')) {
                    return result;
                }
                expect(',');
            }
        }

        private String stringValue() {
            expect('"');
            StringBuilder result = new StringBuilder();
            while (!done()) {
                char c = text.charAt(index++);
                if (c == '"') {
                    return result.toString();
                }
                if (c != '\\') {
                    if (c < 0x20) {
                        throw error(Messages.CONTROL_CHAR.text());
                    }
                    result.append(c);
                    continue;
                }
                if (done()) {
                    throw error(Messages.ESCAPE_END.text());
                }
                char escaped = text.charAt(index++);
                switch (escaped) {
                case '"': result.append('"'); break;
                case '\\': result.append('\\'); break;
                case '/': result.append('/'); break;
                case 'b': result.append('\b'); break;
                case 'f': result.append('\f'); break;
                case 'n': result.append('\n'); break;
                case 'r': result.append('\r'); break;
                case 't': result.append('\t'); break;
                case 'u': result.append(unicode()); break;
                default: throw error(Messages.ESCAPE_INVALID.text());
                }
            }
            throw error(Messages.STRING_END.text());
        }

        private char unicode() {
            if (index + 4 > text.length()) {
                throw error(Messages.UNICODE_END.text());
            }
            int code;
            try {
                code = Integer.parseInt(text.substring(index, index + 4), 16);
            } catch (NumberFormatException e) {
                throw error(Messages.UNICODE_INVALID.text());
            }
            index += 4;
            return (char) code;
        }

        private Number numberValue() {
            int start = index;
            if (take('-')) {
                // Sign is consumed; the number body is checked below.
            }
            digits();
            if (take('.')) {
                digits();
            }
            if (take('e') || take('E')) {
                if (!take('+')) {
                    take('-');
                }
                digits();
            }
            String raw = text.substring(start, index);
            try {
                if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
                    return Double.valueOf(raw);
                }
                return Long.valueOf(raw);
            } catch (NumberFormatException e) {
                throw error(Messages.NUMBER_INVALID.text());
            }
        }

        private void digits() {
            int start = index;
            while (!done() && Character.isDigit(text.charAt(index))) {
                index++;
            }
            if (start == index) {
                throw error(Messages.DIGIT_REQUIRED.text());
            }
        }

        private void literal(String literal) {
            if (!text.regionMatches(index, literal, 0, literal.length())) {
                throw error(Messages.LITERAL_INVALID.text());
            }
            index += literal.length();
        }

        private boolean take(char expected) {
            if (!done() && text.charAt(index) == expected) {
                index++;
                return true;
            }
            return false;
        }

        private void expect(char expected) {
            if (!take(expected)) {
                throw error(Messages.CHAR_REQUIRED.text() + expected + "'");
            }
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + Messages.POSITION.text() + index);
        }
    }
}
