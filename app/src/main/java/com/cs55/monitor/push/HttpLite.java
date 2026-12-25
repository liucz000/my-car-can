package com.cs55.monitor.push;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.GZIPInputStream;

/** HttpURLConnection 封装（GET/POST JSON）。移植自 CarTripNotifier 的 net/Http.kt。 */
public final class HttpLite {

    public static final class Result {
        public final int code;
        public final String body;

        public Result(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    private static final String UA = "CS55Monitor/1.9";

    private HttpLite() {
    }

    public static Result getJson(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Accept-Encoding", "gzip");
            conn.setRequestProperty("User-Agent", UA);
            int code = conn.getResponseCode();
            InputStream raw = conn.getInputStream();
            String enc = conn.getContentEncoding();
            InputStream stream = (enc != null && enc.contains("gzip")) ? new GZIPInputStream(raw) : raw;
            return new Result(code, readAll(stream));
        } finally {
            conn.disconnect();
        }
    }

    public static Result postJson(String url, String body) throws IOException {
        return postJson(url, body, null);
    }

    /** 带 Bearer Token 的 POST（云端 Worker 需要鉴权）。 */
    public static Result postJson(String url, String body, String token) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", UA);
            if (token != null && !token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            OutputStream os = conn.getOutputStream();
            try {
                os.write(body.getBytes("UTF-8"));
            } finally {
                os.close();
            }
            int code = conn.getResponseCode();
            InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            return new Result(code, stream == null ? "" : readAll(stream));
        } finally {
            conn.disconnect();
        }
    }

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"));
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) >= 0) {
                sb.append(buf, 0, n);
            }
            return sb.toString();
        } finally {
            reader.close();
        }
    }
}
