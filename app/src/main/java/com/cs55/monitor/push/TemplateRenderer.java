package com.cs55.monitor.push;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 企业微信模板渲染。
 *
 * 模板本身就是完整的 JSON body，所以占位符替换必须做 JSON 字符串转义：
 * 地址里出现英文引号、或者描述里带换行，直接拼会生成非法 JSON。
 * 移植自 CarTripNotifier 的 notify/TemplateRenderer.kt。
 */
public final class TemplateRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]{1,24})\\}");

    private TemplateRenderer() {
    }

    public static String render(String template, Map<String, String> values) {
        if (template == null) {
            return "";
        }
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String key = m.group(1);
            String v = values.get(key);
            if (v == null) {
                v = "--";
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(jsonEscape(v)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public static String jsonEscape(String raw) {
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < ' ') {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }
}