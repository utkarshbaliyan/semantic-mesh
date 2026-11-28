package org.semanticmesh;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Persistent store of sealed frames carried for the mesh, including this device's own outgoing frames.
 *  Capped at 2,000 frames and 50 MB; when full it evicts the oldest frames carried for others, never this
 *  device's own undelivered frames or frames addressed to it. File-backed JSON, survives restarts. */
final class RelayStore {
    static final int CAPACITY = 2_000;
    static final long MAX_BYTES = 50L * 1024 * 1024;
    private final File file;
    private final List<SealedFrame> frames = new ArrayList<>();

    RelayStore(File file) throws Exception {
        this.file = file;
        if (file.exists()) {
            long now = Envelope.now();
            JSONArray a = new JSONArray(Storage.read(file));
            for (int i = 0; i < a.length() && frames.size() < CAPACITY; i++) {
                try {
                    SealedFrame f = new SealedFrame(a.getJSONObject(i));
                    f.validate(Math.max(now, f.created));
                    if (f.expires > now) frames.add(f);
                } catch (Exception ignored) {}
            }
        }
    }
    synchronized List<SealedFrame> active(long now) {
        List<SealedFrame> out = new ArrayList<>();
        for (SealedFrame f : frames) if (f.expires > now) out.add(f);
        return out;
    }
    synchronized boolean contains(String id) { for (SealedFrame f : frames) if (f.id.equals(id)) return true; return false; }
    synchronized int count(long now) { return active(now).size(); }
    synchronized long usageBytes(long now) {
        long total = 0;
        for (SealedFrame f : active(now)) try { total += f.encoded().length; } catch (Exception ignored) {}
        return total;
    }
    synchronized boolean insert(SealedFrame frame, String local, long now) throws Exception {
        frame.validate(now);
        if (frame.expires <= now || contains(frame.id)) return false;
        long bytes = frame.encoded().length;
        while (count(now) >= CAPACITY || usageBytes(now) + bytes > MAX_BYTES) {
            if (!evictOldestCarried(local, now)) throw new Exception("Local message store is full.");
        }
        frames.add(frame); save(); return true;
    }
    private boolean evictOldestCarried(String local, long now) {
        int victim = -1; long oldest = Long.MAX_VALUE;
        for (int i = 0; i < frames.size(); i++) {
            SealedFrame f = frames.get(i);
            if (f.expires <= now) { victim = i; break; }
            if (!f.from.equals(local) && !f.to.equals(local) && f.created < oldest) { oldest = f.created; victim = i; }
        }
        if (victim < 0) return false;
        frames.remove(victim); return true;
    }
    synchronized void clearCarried(String local) {
        frames.removeIf(f -> !f.from.equals(local) && !f.to.equals(local));
        try { save(); } catch (Exception ignored) {}
    }
    private void save() throws Exception {
        JSONArray a = new JSONArray();
        for (SealedFrame f : frames) a.put(f.json);
        Storage.writeAtomic(file, a.toString());
    }
}
