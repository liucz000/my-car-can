package com.cs55.monitor.push;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 离线队列：落盘、按 id 幂等、指数退避。
 *
 * 消息入队时即定型（模板已渲染），重发不重算，避免篡改历史或重复推送。
 * 移植自 CarTripNotifier 的 notify/Notify.kt Outbox。
 */
public final class Outbox {

    public interface Sender {
        void send(String body) throws Exception;
    }

    private static final int MAX_QUEUE = 50;

    private static final class Message {
        String id;
        String body;
        long createdAt;
        int attempts;
        long nextAttemptAt;
    }

    private final File file;
    private final Sender sender;
    private final Object lock = new Object();
    private final List<Message> messages = new ArrayList<>();
    private boolean loaded = false;
    private int droppedCount = 0;

    public Outbox(File file, Sender sender) {
        this.file = file;
        this.sender = sender;
    }

    public int getDroppedCount() {
        synchronized (lock) {
            return droppedCount;
        }
    }

    public boolean enqueue(String id, String body) {
        synchronized (lock) {
            ensureLoaded();
            for (Message m : messages) {
                if (m.id.equals(id)) {
                    return false;
                }
            }
            Message msg = new Message();
            msg.id = id;
            msg.body = body;
            msg.createdAt = System.currentTimeMillis();
            messages.add(msg);
            while (messages.size() > MAX_QUEUE) {
                messages.remove(0);
                droppedCount++;
            }
            persist();
            return true;
        }
    }

    public int pendingCount() {
        synchronized (lock) {
            ensureLoaded();
            return messages.size();
        }
    }

    /** 返回本次成功发送条数。失败即停止，保证顺序。 */
    public int flush(int limit) {
        synchronized (lock) {
            ensureLoaded();
            int sent = 0;
            long now = System.currentTimeMillis();
            Iterator<Message> it = messages.iterator();
            while (it.hasNext() && sent < limit) {
                Message m = it.next();
                if (now < m.nextAttemptAt) {
                    continue;
                }
                try {
                    sender.send(m.body);
                    it.remove();
                    sent++;
                } catch (Exception e) {
                    m.attempts++;
                    int shift = Math.min(6, m.attempts);
                    long backoff = Math.min(600_000L, 10_000L << shift);
                    m.nextAttemptAt = now + backoff;
                    break;
                }
            }
            if (sent > 0 || !messages.isEmpty()) {
                persist();
            }
            return sent;
        }
    }

    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (!file.exists()) {
            return;
        }
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());
            String text = new String(bytes, StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(text);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                Message m = new Message();
                m.id = o.optString("id", "");
                m.body = o.optString("body", "");
                m.createdAt = o.optLong("createdAt", 0L);
                m.attempts = o.optInt("attempts", 0);
                m.nextAttemptAt = o.optLong("nextAt", 0L);
                if (!m.id.isEmpty()) {
                    messages.add(m);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void persist() {
        try {
            JSONArray arr = new JSONArray();
            for (Message m : messages) {
                JSONObject o = new JSONObject();
                o.put("id", m.id);
                o.put("body", m.body);
                o.put("createdAt", m.createdAt);
                o.put("attempts", m.attempts);
                o.put("nextAt", m.nextAttemptAt);
                arr.put(o);
            }
            File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
            Files.write(tmp.toPath(), arr.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable ignored) {
        }
    }
}