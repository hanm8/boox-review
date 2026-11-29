package local.boox.review;

import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.util.Log;
import com.onyx.android.sdk.data.note.TouchPoint;
import com.onyx.android.sdk.pen.EpdPenManager;
import com.onyx.android.sdk.pen.RawInputCallback;
import com.onyx.android.sdk.pen.TouchHelper;
import com.onyx.android.sdk.pen.data.TouchPointList;
import com.onyx.android.sdk.utils.DeviceFeatureUtil;
import java.util.Collections;

/** BOOX paints the wet ink. The app only rasterizes and saves completed strokes. */
final class PenPreview extends RawInputCallback {
    private final Paper paper;
    private TouchHelper helper;
    private boolean unavailable, enabled;
    private int strokePage = -1;
    private final Rect region = new Rect();

    PenPreview(Paper paper) { this.paper = paper; }

    boolean writing() { return strokePage >= 0; }

    void update(boolean wanted, Rect bounds, float width) {
        if (!wanted) { close(); return; }
        if (unavailable || (enabled && region.equals(bounds))) return;
        if (!"ONYX".equalsIgnoreCase(Build.MANUFACTURER)) return;
        close();
        try {
            if (!DeviceFeatureUtil.hasStylus(paper.getContext())) { unavailable = true; return; }
            com.onyx.android.sdk.utils.ResManager.init(paper.getContext().getApplicationContext());
            region.set(bounds);
            helper = TouchHelper.create(paper, this);
            helper.enableFingerTouch(false);
            helper.enableSideBtnErase(false);
            helper.setPostInputEvent(false);
            helper.setLimitRect(region, Collections.emptyList()).setStrokeWidth(width).openRawDrawing();
            helper.setStrokeStyle(TouchHelper.STROKE_STYLE_PENCIL);
            helper.setStrokeColor(Color.BLACK);
            helper.setRawDrawingEnabled(true);
            enabled = helper.isRawDrawingInputEnabled() && helper.isRawDrawingRenderEnabled();
            // SDK flags reflect the request even when firmware denies access to the EPD.
            int state = com.onyx.android.sdk.api.device.epd.EpdController.getPenState();
            if (!enabled || state != EpdPenManager.PEN_DRAWING) throw new IllegalStateException("EPD handwriting state " + state);
            Log.i("BooxInk", "BOOX raw pen input and rendering enabled");
        } catch (RuntimeException | LinkageError error) {
            unavailable = true;
            close();
            Log.w("BooxInk", "Using Android ink preview", error);
        }
    }

    /** Hands the panel back to the app so a redraw replaces the firmware's ink. Cheaper than close(). */
    boolean pause() {
        if (helper == null || !enabled) return false;
        strokePage = -1;
        try { helper.setRawDrawingEnabled(false); return true; }
        catch (RuntimeException | LinkageError error) { Log.w("BooxInk", "Could not pause raw drawing", error); return false; }
    }
    void resume() {
        if (helper == null || !enabled) return;
        try { helper.setRawDrawingEnabled(true); }
        catch (RuntimeException | LinkageError error) { Log.w("BooxInk", "Could not resume raw drawing", error); close(); }
    }

    void close() {
        enabled = false;
        strokePage = -1;
        TouchHelper old = helper;
        helper = null;
        if (old == null) return;
        try { old.setRawDrawingEnabled(false); }
        catch (RuntimeException | LinkageError error) { Log.w("BooxInk", "Could not pause raw drawing", error); }
        try { old.closeRawDrawing(); }
        catch (RuntimeException | LinkageError error) { Log.w("BooxInk", "Could not close raw drawing", error); }
    }

    @Override public void onBeginRawDrawing(boolean down, TouchPoint point) {
        if (!enabled) return;
        paper.cancelTouch();
        strokePage = paper.page;
    }
    @Override public void onRawDrawingTouchPointListReceived(TouchPointList list) {
        if (!enabled || strokePage != paper.page || list == null || list.isEmpty()) return;
        Paper.Stroke stroke = new Paper.Stroke(strokePage);
        for (TouchPoint point : list.getPoints()) paper.addViewPoint(stroke, point.x, point.y);
        paper.commit(stroke);
    }
    @Override public void onEndRawDrawing(boolean up, TouchPoint point) { strokePage = -1; }
    @Override public void onRawDrawingTouchPointMoveReceived(TouchPoint point) { }
    @Override public void onBeginRawErasing(boolean down, TouchPoint point) { }
    @Override public void onEndRawErasing(boolean up, TouchPoint point) { }
    @Override public void onRawErasingTouchPointMoveReceived(TouchPoint point) { }
    @Override public void onRawErasingTouchPointListReceived(TouchPointList points) { }
}
