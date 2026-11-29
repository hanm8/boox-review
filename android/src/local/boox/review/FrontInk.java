package local.boox.review;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.util.Log;
import androidx.annotation.RequiresApi;
import androidx.graphics.lowlatency.LowLatencyCanvasView;
import androidx.graphics.surface.SurfaceControlCompat;

/** Temporary Android pen layer for firmware without an accessible BOOX handwriting panel. */
@RequiresApi(29)
final class FrontInk implements LowLatencyCanvasView.Callback {
    final LowLatencyCanvasView view;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // The UI thread appends segments and the front-buffer thread drains them in batches.
    private float[] segments = new float[128];
    private int used;
    private float lastX, lastY, width;
    private boolean fresh, tracing, reported;

    FrontInk(Context context) {
        paint.setColor(0xff191919);
        paint.setStrokeCap(Paint.Cap.ROUND);
        view = new LowLatencyCanvasView(context);
        view.setRenderCallback(this);
        view.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    synchronized void begin(float x, float y, float penWidth) {
        used = 0;
        fresh = true;
        tracing = true;
        width = penWidth;
        lastX = x;
        lastY = y;
        append(x, y);
    }
    synchronized void append(float x, float y) {
        if (used + 4 > segments.length) segments = java.util.Arrays.copyOf(segments, segments.length * 2);
        segments[used++] = lastX;
        segments[used++] = lastY;
        segments[used++] = x;
        segments[used++] = y;
        lastX = x;
        lastY = y;
    }
    void render() { view.renderFrontBufferedLayer(); }
    void finish() {
        synchronized (this) { tracing = false; used = 0; }
        view.clear(); // The page cache already contains the permanent stroke.
    }
    @Override public synchronized void onRedrawRequested(Canvas canvas, int w, int h) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        if (tracing) onDrawFrontBufferedLayer(canvas, w, h);
    }
    @Override public synchronized void onDrawFrontBufferedLayer(Canvas canvas, int w, int h) {
        if (!tracing) return;
        paint.setStrokeWidth(width);
        if (fresh) {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            if (used >= 2) canvas.drawCircle(segments[0], segments[1], width / 2, paint);
            fresh = false;
        }
        canvas.drawLines(segments, 0, used, paint);
        used = 0;
        if (!reported) {
            reported = true;
            Log.i("BooxInk", "Android front buffer rendered pen input");
        }
    }
    @Override public void onFrontBufferedLayerRenderComplete(SurfaceControlCompat layer,
            SurfaceControlCompat.Transaction transaction) { }
}
