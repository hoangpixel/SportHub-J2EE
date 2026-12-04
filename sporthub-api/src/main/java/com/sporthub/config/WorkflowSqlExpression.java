package com.sporthub.config;

import java.util.*;
import java.util.regex.Pattern;

final class WorkflowSqlExpression {
    private final List<String> tokens = new ArrayList<>();
    private int index;

    static String normalize(String sql) {
        return new WorkflowSqlExpression(sql).parse();
    }

    private WorkflowSqlExpression(String sql) {

        var matcher =
                Pattern.compile(
                                "\\s+|'(?:''|[^'])*'|(?i:_(?:utf8mb4|ascii))\\\\'([^'\\\\]*)\\\\'|"
                                        + (char) 96
                                        + "[a-zA-Z_][a-zA-Z_0-9]*"
                                        + (char) 96
                                        + "|[a-zA-Z_][a-zA-Z_0-9]*|[0-9]+(?:\\.[0-9]+)?|<>|>=|<=|[(),=<>+*/-]")
                        .matcher(sql);
        int end = 0;
        while (matcher.find()) {
            need(matcher.start() == end);
            end = matcher.end();
            String token =
                    matcher.group(1) == null ? matcher.group() : "'" + matcher.group(1) + "'";
            if (token.isBlank()) continue;
            if (token.charAt(0) == 96) token = token.substring(1, token.length() - 1);
            tokens.add(token.startsWith("'") ? token : token.toLowerCase(Locale.ROOT));
        }
        need(end == sql.length());

        for (int i = tokens.size() - 2; i >= 0; i--)
            if (tokens.get(i).matches("_[a-z0-9]+") && tokens.get(i + 1).startsWith("'"))
                tokens.remove(i);
    }

    private String parse() {
        String value = expr(0);
        need(index == tokens.size());
        return value;
    }

    private String peek() {
        return index < tokens.size() ? tokens.get(index) : "";
    }

    private boolean take(String value) {
        if (peek().equals(value)) {
            index++;
            return true;
        }
        return false;
    }

    private void expect(String value) {
        need(take(value));
    }

    private String expr(int min) {
        String left = prefix();
        while (true) {
            String op = peek();
            int priority =
                    switch (op) {
                        case "or" -> 1;
                        case "and" -> 2;
                        case "=", "<>", ">", ">=", "<", "<=", "in", "is", "between" -> 3;
                        case "+", "-" -> 4;
                        case "*", "/" -> 5;
                        default -> -1;
                    };
            if (priority < min) break;
            index++;
            if (op.equals("in")) {
                expect("(");
                var values = new ArrayList<String>();
                do {
                    values.add(expr(0));
                } while (take(","));
                expect(")");
                left = "in(" + left + "," + String.join(",", values) + ")";
            } else if (op.equals("between")) {
                String lower = expr(4);
                expect("and");
                String upper = expr(4);
                left = "between(" + left + "," + lower + "," + upper + ")";
            } else if (op.equals("is")) {
                boolean not = take("not");
                expect("null");
                left = "is" + (not ? "not" : "") + "null(" + left + ")";
            } else left = op + "(" + left + "," + expr(priority + 1) + ")";
        }
        return left;
    }

    private String prefix() {
        if (take("(")) {
            String result = expr(0);
            expect(")");
            return result;
        }
        if (take("not")) return "not(" + expr(3) + ")";
        if (take("binary")) return "binary(" + prefix() + ")";
        if (take("-")) return "negative(" + prefix() + ")";
        if (take("cast")) {
            expect("(");
            String value = expr(0);
            expect("as");
            String type = peek();
            index++;
            if (type.equals("char")) {
                expect("charset");
                expect("binary");
                expect(")");
                return "binary(" + value + ")";
            }
            need(type.equals("signed"));
            take("integer");
            expect(")");
            return "signed(" + value + ")";
        }
        if (take("case")) {
            var fields = new ArrayList<String>();
            while (take("when")) {
                fields.add(expr(0));
                expect("then");
                fields.add(expr(0));
            }
            expect("else");
            fields.add(expr(0));
            expect("end");
            return "case(" + String.join(",", fields) + ")";
        }
        need(index < tokens.size());
        String value = tokens.get(index++);
        need(value.matches("[a-z_][a-z_0-9]*|[0-9]+(?:\\.[0-9]+)?|'(?:''|[^'])*'"));
        if (take("(")) {
            var args = new ArrayList<String>();
            if (!take(")")) {
                do {
                    args.add(expr(0));
                } while (take(","));
                expect(")");
            }
            return value + "(" + String.join(",", args) + ")";
        }
        return value;
    }

    private static void need(boolean okay) {
        if (!okay) throw new IllegalStateException("UNSUPPORTED_V2_METADATA_EXPRESSION");
    }
}
