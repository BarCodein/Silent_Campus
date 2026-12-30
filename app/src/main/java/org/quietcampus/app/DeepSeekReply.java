package org.quietcampus.app;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** Check accounting separately from the text. Even a truncated answer may have been billed. */
record DeepSeekReply(int input, int output, boolean complete, String content) {
    static final int MAX_BYTES = 256 * 1024;

    static DeepSeekReply read(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length > MAX_BYTES) throw invalid();
        String payload = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        try (var json = new JsonReader(new StringReader(payload))) {
            json.setStrictness(Strictness.STRICT);
            int[] usage = null;
            String text = null;
            var fields = new HashSet<String>();
            json.beginObject();
            while (json.hasNext()) {
                switch (field(json, fields)) {
                    case "usage" -> usage = usage(json);
                    case "choices" -> text = choices(json);
                    case "error" -> throw invalid();
                    default -> json.skipValue();
                }
            }
            json.endObject();
            if (usage == null || json.peek() != JsonToken.END_DOCUMENT) throw invalid();
            return new DeepSeekReply(usage[0], usage[1], text != null && !text.isBlank(), text);
        } catch (RuntimeException | IOException exception) {
            throw invalid();
        }
    }

    private static String field(JsonReader json, Set<String> fields) throws IOException {
        String name = json.nextName();
        if (!fields.add(name)) throw invalid();
        return name;
    }

    private static int[] usage(JsonReader json) throws IOException {
        var fields = new HashSet<String>();
        int input = -1, output = -1, total = -1;
        json.beginObject();
        while (json.hasNext()) {
            switch (field(json, fields)) {
                case "prompt_tokens" -> input = tokens(json);
                case "completion_tokens" -> output = tokens(json);
                case "total_tokens" -> total = tokens(json);
                default -> json.skipValue();
            }
        }
        json.endObject();
        if (input <= 0 || output < 0 || input + output != total) throw invalid();
        return new int[] { input, output };
    }

    private static int tokens(JsonReader json) throws IOException {
        if (json.peek() != JsonToken.NUMBER) throw invalid();
        String value = json.nextString();
        if (!value.matches("0|[1-9][0-9]{0,7}")) throw invalid();
        return Integer.parseInt(value);
    }

    private static String choices(JsonReader json) throws IOException {
        json.beginArray();
        boolean complete = false;
        int count = 0;
        String text = null;
        while (json.hasNext()) {
            count++;
            var fields = new HashSet<String>();
            json.beginObject();
            while (json.hasNext()) {
                switch (field(json, fields)) {
                    case "finish_reason" -> complete = json.peek() == JsonToken.STRING
                            && json.nextString().equals("stop");
                    case "message" -> text = message(json);
                    default -> json.skipValue();
                }
            }
            json.endObject();
        }
        json.endArray();
        return count == 1 && complete ? text : null;
    }

    private static String message(JsonReader json) throws IOException {
        var fields = new HashSet<String>();
        String content = null;
        json.beginObject();
        while (json.hasNext()) {
            String field = field(json, fields);
            if (field.equals("content") && json.peek() == JsonToken.STRING) content = json.nextString();
            else if (field.equals("role")) {
                if (json.peek() != JsonToken.STRING || !json.nextString().equals("assistant")) throw invalid();
            } else if (field.equals("tool_calls") || field.equals("function_call")) {
                if (json.peek() != JsonToken.NULL) throw invalid();
                json.nextNull();
            } else json.skipValue();
        }
        json.endObject();
        return content;
    }

    private static IOException invalid() { return new IOException("Invalid provider reply"); }
    @Override public String toString() { return "DeepSeekReply[private]"; }
}
