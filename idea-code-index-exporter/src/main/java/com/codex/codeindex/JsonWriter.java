package com.codex.codeindex;

import java.util.ArrayDeque;
import java.util.Deque;

final class JsonWriter {
    private final StringBuilder out = new StringBuilder(16384);
    private final Deque<Context> stack = new ArrayDeque<>();

    JsonWriter beginObject() {
        beforeValue();
        out.append('{');
        stack.push(new Context(true));
        return this;
    }

    JsonWriter endObject() {
        out.append('}');
        stack.pop();
        return this;
    }

    JsonWriter beginArray() {
        beforeValue();
        out.append('[');
        stack.push(new Context(false));
        return this;
    }

    JsonWriter endArray() {
        out.append(']');
        stack.pop();
        return this;
    }

    JsonWriter name(String name) {
        Context context = stack.peek();
        if (context == null || !context.object) {
            throw new IllegalStateException("JSON property names can only be written inside objects.");
        }
        if (!context.first) {
            out.append(',');
        }
        context.first = false;
        string(name);
        out.append(':');
        context.expectingValue = true;
        return this;
    }

    JsonWriter value(String value) {
        beforeValue();
        if (value == null) {
            out.append("null");
        } else {
            string(value);
        }
        return this;
    }

    JsonWriter value(boolean value) {
        beforeValue();
        out.append(value);
        return this;
    }

    JsonWriter value(int value) {
        beforeValue();
        out.append(value);
        return this;
    }

    JsonWriter value(Integer value) {
        beforeValue();
        if (value == null) {
            out.append("null");
        } else {
            out.append(value);
        }
        return this;
    }

    JsonWriter value(double value) {
        beforeValue();
        out.append(value);
        return this;
    }

    private void beforeValue() {
        Context context = stack.peek();
        if (context == null) {
            return;
        }
        if (context.object) {
            if (!context.expectingValue) {
                throw new IllegalStateException("JSON object value must follow a property name.");
            }
            context.expectingValue = false;
            return;
        }
        if (!context.first) {
            out.append(',');
        }
        context.first = false;
    }

    private void string(String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }

    @Override
    public String toString() {
        if (!stack.isEmpty()) {
            throw new IllegalStateException("JSON document is incomplete.");
        }
        return out.toString();
    }

    private static final class Context {
        private final boolean object;
        private boolean first = true;
        private boolean expectingValue = false;

        private Context(boolean object) {
            this.object = object;
        }
    }
}
