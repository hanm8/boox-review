package local.boox.review;

import android.util.AtomicFile;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Drafts {
    interface Result { void done(Exception error); }
    private static final ExecutorService disk = Executors.newSingleThreadExecutor();
    private static final HashMap<File, ArrayList<Paper.Stroke>> latest = new HashMap<>();

    // Completed strokes never change. Only the list of stroke references is copied on pen-up.
    static synchronized void save(File file, ArrayList<Paper.Stroke> snapshot, Result result) {
        latest.put(file, snapshot);
        disk.execute(() -> {
            synchronized (Drafts.class) { if (latest.get(file) != snapshot) return; }
            try {
                Mac.write(file, Paper.encode(snapshot).getBytes(StandardCharsets.UTF_8));
                synchronized (Drafts.class) { latest.remove(file, snapshot); }
                result.done(null);
            } catch (Exception error) { result.done(error); }
        });
    }

    static String load(File file) throws Exception {
        // Called on the network/file worker. Queue behind any saves from a previous activity.
        return disk.submit(() -> {
            ArrayList<Paper.Stroke> pending;
            synchronized (Drafts.class) { pending = latest.get(file); }
            if (pending != null) return Paper.encode(pending);
            AtomicFile atomic = new AtomicFile(file);
            try {
                return new String(Mac.read(atomic.openRead(), 24 * 1024 * 1024), StandardCharsets.UTF_8);
            } catch (java.io.FileNotFoundException missing) {
                if (file.exists()) throw missing;
                return "[]";
            }
        }).get();
    }
}
