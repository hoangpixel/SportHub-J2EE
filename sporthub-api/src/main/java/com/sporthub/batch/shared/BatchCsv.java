package com.sporthub.batch.shared;

import java.nio.*;
import java.nio.charset.*;
import java.util.*;

public final class BatchCsv {
    public static final int MAX_BYTES = 2_000_000, MAX_ROWS = 1000;

    private BatchCsv() {}

    public static List<List<String>> parse(byte[] bytes) {
        if (bytes.length == 0 || bytes.length > MAX_BYTES)
            throw new IllegalArgumentException("CSV_SIZE_LIMIT");
        String text;
        try {
            text =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes))
                            .toString();
        } catch (CharacterCodingException invalid) {
            throw new IllegalArgumentException("CSV_UTF8_REQUIRED");
        }
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        var records = new ArrayList<List<String>>();
        var row = new ArrayList<String>();
        var field = new StringBuilder();
        boolean quoted = false, closed = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == 0) throw new IllegalArgumentException("CSV_INVALID_CHARACTER");
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                        closed = true;
                    }
                } else field.append(c);
            } else if (c == ',' || c == '\r' || c == '\n') {
                row.add(field.toString());
                field.setLength(0);
                closed = false;
                if (c != ',') {
                    records.add(List.copyOf(row));
                    row.clear();
                    if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                }
            } else if (c == '"' && field.isEmpty() && !closed) quoted = true;
            else {
                if (closed || c == '"') throw new IllegalArgumentException("CSV_QUOTE_INVALID");
                field.append(c);
            }
            if (field.length() > 1000 || row.size() > 30 || records.size() > MAX_ROWS + 1)
                throw new IllegalArgumentException("CSV_LIMIT");
        }
        if (quoted) throw new IllegalArgumentException("CSV_QUOTE_UNCLOSED");
        if (!row.isEmpty() || !field.isEmpty() || closed) {
            row.add(field.toString());
            records.add(List.copyOf(row));
        }
        if (records.size() < 2 || records.size() > MAX_ROWS + 1)
            throw new IllegalArgumentException("CSV_ROW_LIMIT");
        return List.copyOf(records);
    }

    public static byte[] forExcel(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 255) == 0xEF
                && (bytes[1] & 255) == 0xBB
                && (bytes[2] & 255) == 0xBF) return bytes;
        var result = new byte[bytes.length + 3];
        result[0] = (byte) 0xEF;
        result[1] = (byte) 0xBB;
        result[2] = (byte) 0xBF;
        System.arraycopy(bytes, 0, result, 3, bytes.length);
        return result;
    }

    public static String cell(Object value) {
        String text = value == null ? "" : value.toString();
        String stripped = text.stripLeading();
        if (!stripped.isEmpty() && "=+-@\t\r\n".indexOf(stripped.charAt(0)) >= 0
                || text.startsWith("\t")
                || text.startsWith("\r")
                || text.startsWith("\n")) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
