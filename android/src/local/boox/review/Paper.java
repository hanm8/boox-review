package local.boox.review;

import android.content.Context;
import android.graphics.*;
import android.text.*;
import android.text.style.*;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import org.commonmark.node.*;
import org.commonmark.parser.Parser;
import org.json.*;

final class Paper extends View {
    static final int W=960, H=1280, M=38;
    private static final int CONTENT=H-2*M;
    private final ArrayList<Integer> starts=new ArrayList<>();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ArrayList<Stroke> ink=new ArrayList<>();
    private StaticLayout text;
    private Bitmap picture;
    private float imageScale, scale=1, left, top;
    int page, count;
    private int penId=-1;
    private Stroke active;
    Runnable changed;
    java.util.function.IntConsumer turner;
    private final Paint strokePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect pageRect=new Rect(0,0,W,H);
    private final RectF pictureRect=new RectF();
    private final java.util.List<Rect> edges=java.util.Arrays.asList(new Rect(),new Rect());
    private int swipeId=-1, swipeDir;
    private float swipeX, swipeY, edge, swipeMin;
    private boolean resumePen;
    private int stolenDir;
    private long stolenAt;
    /** 1 or -1 when a finger swipe from the right or left edge was just taken by the system back gesture. */
    int takeEdgeSwipe() {
        int dir = android.os.SystemClock.uptimeMillis() - stolenAt < 1000 ? stolenDir : 0;
        stolenDir = 0;
        return dir;
    }
    private final PenPreview preview = new PenPreview(this);
    private final Rect pageBounds = new Rect();
    private Bitmap cached;
    private Canvas cachedCanvas;
    private int cachedPage = -1;
    private boolean editable = true;
    private FrontInk front;
    private final java.io.File reviewFolder;

    View layeredView() {
        if (android.os.Build.VERSION.SDK_INT < 29 || !isHardwareAcceleratedContext()) return this;
        android.widget.FrameLayout frame = new android.widget.FrameLayout(getContext());
        front = new FrontInk(getContext());
        frame.addView(this);
        frame.addView(front.view);
        return frame;
    }
    private boolean isHardwareAcceleratedContext() {
        return getContext() instanceof android.app.Activity
                && ((android.app.Activity)getContext()).getWindow().getDecorView().isHardwareAccelerated();
    }

    void setEditable(boolean value) {
        editable = value;
        cancelTouch();
        updatePen();
    }
    private void updatePen() {
        preview.update(editable && isAttachedToWindow() && hasWindowFocus()
                && !pageBounds.isEmpty(), pageBounds, 4 * scale);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) cancelTouch();
        updatePen();
    }
    @Override protected void onDetachedFromWindow() {
        preview.close();
        cancelTouch();
        super.onDetachedFromWindow();
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        scale = Math.min(w / (float) W, h / (float) H);
        left = (w - W * scale) / 2;
        top = (h - H * scale) / 2;
        pageBounds.set(Math.round(left), Math.round(top), Math.round(left+W*scale), Math.round(top+H*scale));
        cached = null;
        cachedCanvas = null;
        cachedPage = -1;
        float density = getResources().getDisplayMetrics().density;
        edge = 40 * density;
        swipeMin = 56 * density;
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            // Android only honours 200dp per edge, so keep the back gesture off the middle of each side.
            int half = Math.round(100 * density), mid = h / 2;
            edges.get(0).set(0, mid - half, Math.round(edge), mid + half);
            edges.get(1).set(w - Math.round(edge), mid - half, w, mid + half);
            setSystemGestureExclusionRects(edges);
        }
        post(this::updatePen);
    }
    /** Redraws the page. BOOX keeps its own ink on the panel until raw drawing is paused. */
    private void repaint() {
        if (preview.pause()) resumePen = true;
        invalidate();
    }
    void show(int target) {
        cancelTouch();
        page = target;
        repaint();
    }

    Paper(Context ctx, java.io.File folder){super(ctx);reviewFolder=folder;setBackgroundColor(0xffecece9);setContentDescription("Review page. Write or draw directly on the page.");}
    private static void newline(SpannableStringBuilder out,int n){
        if(out.length()==0)return;
        int have=0;
        for(int i=out.length()-1;i>=0 && out.charAt(i)=='\n';i--)have++;
        for(int i=have;i<n;i++)out.append('\n');
    }
    private static void span(SpannableStringBuilder out,int start,Object style){
        if(out.length()>start)out.setSpan(style,start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    private static void markdown(Node n, SpannableStringBuilder out){
        boolean block=n instanceof Paragraph || n instanceof Heading || n instanceof BlockQuote || n instanceof FencedCodeBlock || n instanceof IndentedCodeBlock;
        if(block && !(n.getParent() instanceof ListItem))newline(out,2);
        if(n instanceof ListItem){
            newline(out,1);
            int depth=0;
            for(Node p=n.getParent();p!=null;p=p.getParent())if(p instanceof ListItem)depth++;
            for(int i=0;i<depth;i++)out.append("    ");
            if(n.getParent() instanceof OrderedList){
                int number=((OrderedList)n.getParent()).getStartNumber();
                for(Node p=n.getPrevious();p!=null;p=p.getPrevious())number++;
                out.append(Integer.toString(number)).append(". ");
            }else out.append("•  ");
        }
        int start=out.length();
        if(n instanceof Text)out.append(((Text)n).getLiteral());
        else if(n instanceof Code)out.append(((Code)n).getLiteral());
        else if(n instanceof FencedCodeBlock)out.append(((FencedCodeBlock)n).getLiteral());
        else if(n instanceof IndentedCodeBlock)out.append(((IndentedCodeBlock)n).getLiteral());
        else if(n instanceof HtmlInline)out.append(((HtmlInline)n).getLiteral());
        else if(n instanceof HtmlBlock)out.append(((HtmlBlock)n).getLiteral());
        else if(n instanceof SoftLineBreak)out.append(" ");
        else if(n instanceof HardLineBreak)out.append("\n");
        else if(n instanceof ThematicBreak){newline(out,2);out.append("────────────");newline(out,2);}
        else{
            if(n instanceof BlockQuote)out.append("❯  ");
            for(Node child=n.getFirstChild();child!=null;child=child.getNext())markdown(child,out);
        }
        if(n instanceof Heading){
            span(out,start,new RelativeSizeSpan(Math.max(1.05f,1.8f-0.16f*((Heading)n).getLevel())));
            span(out,start,new StyleSpan(Typeface.BOLD));
        }
        if(n instanceof StrongEmphasis)span(out,start,new StyleSpan(Typeface.BOLD));
        if(n instanceof Emphasis)span(out,start,new StyleSpan(Typeface.ITALIC));
        if(n instanceof Code || n instanceof FencedCodeBlock || n instanceof IndentedCodeBlock)span(out,start,new TypefaceSpan("monospace"));
        if(n instanceof Link)span(out,start,new UnderlineSpan());
        if(block)newline(out,n.getParent() instanceof ListItem?1:2);
    }
    void markdown(String source){
        picture=null;page=0;starts.clear();ink.clear();
        SpannableStringBuilder styled=new SpannableStringBuilder();
        markdown(Parser.builder().build().parse(source),styled);
        while(styled.length()>0 && styled.charAt(styled.length()-1)=='\n')styled.delete(styled.length()-1,styled.length());
        TextPaint tp=new TextPaint(Paint.ANTI_ALIAS_FLAG);tp.setColor(0xff191919);tp.setTextSize(30);
        text=StaticLayout.Builder.obtain(styled,0,styled.length(),tp,W-2*M).setIncludePad(false).setLineSpacing(4,1).build();
        starts.add(0);
        for(int i=1;i<text.getLineCount();i++){
            if(text.getLineBottom(i)-starts.get(starts.size()-1)>CONTENT)starts.add(text.getLineTop(i));
        }
        count=starts.size();
    }
    void image(Bitmap bmp){
        text=null;picture=bmp;ink.clear();page=0;starts.clear();
        imageScale=(W-2f*M)/picture.getWidth();
        count=Math.max(1,(int)Math.ceil(picture.getHeight()*imageScale/CONTENT));
    }
    static final class Stroke{
        final int page;
        final Path path=new Path();
        final ArrayList<PointF> points=new ArrayList<>();
        final String raster;
        Stroke(int p){this(p,null);}
        Stroke(int p,String raster){page=p;this.raster=raster;}
        void point(float x,float y){
            // The draft format stores tenths of a page pixel. Commit the same geometry we restore.
            x = Math.round(x * 10) / 10f;
            y = Math.round(y * 10) / 10f;
            if (!points.isEmpty()) {
                PointF last = points.get(points.size()-1);
                if (last.x == x && last.y == y) return;
            }
            if(points.isEmpty())path.moveTo(x,y);else path.lineTo(x,y);
            points.add(new PointF(x,y));
        }
    }
    void restore(String data)throws JSONException{
        JSONArray all=new JSONArray(data);ink.clear();
        for(int i=0;i<all.length();i++){
            JSONObject obj=all.getJSONObject(i);
            if (obj.has("raster")) {
                String hash = obj.getString("raster");
                if (!hash.matches("[a-f0-9]{64}") || !new java.io.File(reviewFolder,hash+".png").isFile())
                    throw new JSONException("Saved Gallery page is missing.");
                ink.add(new Stroke(obj.getInt("page"),hash));
                continue;
            }
            Stroke s=new Stroke(obj.getInt("page"));
            JSONArray pts=obj.getJSONArray("points");
            for(int j=0;j<pts.length();j+=2)s.point((float)pts.getDouble(j),(float)pts.getDouble(j+1));
            ink.add(s);
        }
        invalidate();
    }
    ArrayList<Stroke> snapshot() { return new ArrayList<>(ink); }
    boolean hasInk() { return !ink.isEmpty(); }
    String strokes() throws JSONException { return encode(ink); }
    static String encode(ArrayList<Stroke> ink)throws JSONException{
        JSONArray all=new JSONArray();
        for(Stroke s:ink){
            if (s.raster != null) {
                all.put(new JSONObject().put("page",s.page).put("raster",s.raster));
                continue;
            }
            JSONArray pts=new JSONArray();
            for(PointF p:s.points){pts.put(Math.round(p.x*10)/10.0);pts.put(Math.round(p.y*10)/10.0);}
            all.put(new JSONObject().put("page",s.page).put("points",pts));
        }
        return all.toString();
    }
    java.util.Set<Integer> marked(){
        java.util.Set<Integer> pages=new java.util.TreeSet<>();for(Stroke s:ink)pages.add(s.page);return pages;
    }
    boolean canUndo(){for(Stroke s:ink)if(s.page==page)return true;return false;}
    void undo(){for(int i=ink.size()-1;i>=0;i--)if(ink.get(i).page==page){ink.remove(i);cachedPage=-1;changed.run();repaint();return;}}
    private static void drawStroke(Canvas c,Stroke s,Paint paint){
        if(s==null || s.points.isEmpty())return;
        paint.setColor(0xff191919);paint.setStrokeWidth(4);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        if(s.points.size()==1){paint.setStyle(Paint.Style.FILL);PointF p=s.points.get(0);c.drawCircle(p.x,p.y,2,paint);}
        else{paint.setStyle(Paint.Style.STROKE);c.drawPath(s.path,paint);}
        paint.setStyle(Paint.Style.FILL);
    }
    void drawPage(Canvas c,int p){
        c.save();c.clipRect(0,0,W,H);c.drawColor(Color.WHITE);
        // A Gallery save is a flattened snapshot of this page including all earlier ink.
        int first = 0;
        for (int i=ink.size()-1; i>=0; i--) {
            Stroke stroke = ink.get(i);
            if (stroke.page != p || stroke.raster == null) continue;
            Bitmap raster = BitmapFactory.decodeFile(new java.io.File(reviewFolder,stroke.raster+".png").getPath());
            if (raster == null) throw new IllegalStateException("Could not read saved Gallery page.");
            c.drawBitmap(raster,null,pageRect,null);
            raster.recycle();
            first = i+1;
            break;
        }
        if (first == 0) {
            c.save();c.translate(M,M);
            if(text!=null){
                int start=starts.get(p), end=p+1<count?starts.get(p+1):text.getHeight();
                c.clipRect(0,0,W-2*M,Math.min(CONTENT,end-start));c.translate(0,-start);text.draw(c);
            }else if(picture!=null){
                c.clipRect(0,0,W-2*M,CONTENT);float y=-p*(float)CONTENT;
                pictureRect.set(0,y,W-2*M,y+picture.getHeight()*imageScale);
                c.drawBitmap(picture,null,pictureRect,null);
            }
            c.restore();
        }
        for (int i=first;i<ink.size();i++) if(ink.get(i).page==p) drawStroke(c,ink.get(i),strokePaint);
        c.restore();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (pageBounds.isEmpty()) return;
        if (cached == null) {
            cached = Bitmap.createBitmap(pageBounds.width(), pageBounds.height(), Bitmap.Config.ARGB_8888);
            cachedCanvas = new Canvas(cached);
            cachedCanvas.scale(pageBounds.width() / (float) W, pageBounds.height() / (float) H);
        }
        if (cachedPage != page) {
            drawPage(cachedCanvas, page);
            cachedPage = page;
        }
        canvas.drawBitmap(cached, null, pageBounds, null);
        if (active != null && front == null) {
            canvas.save();
            canvas.translate(left, top);
            canvas.scale(scale, scale);
            drawStroke(canvas, active, paint);
            canvas.restore();
        }
        if (resumePen) { resumePen = false; post(preview::resume); }
    }
    void commit(Stroke stroke) {
        if (stroke.points.isEmpty()) return;
        ink.add(stroke);
        if (cachedPage == stroke.page) drawStroke(cachedCanvas, stroke, paint);
        invalidate();
        changed.run();
    }
    void cancelTouch() {
        if (active != null) {
            if (front != null) front.finish();
            invalidate();
        }
        active = null;
        penId = -1;
    }
    void addViewPoint(Stroke stroke, float x, float y) {
        stroke.point(Math.max(0, Math.min(W, (x-left)/scale)), Math.max(0, Math.min(H, (y-top)/scale)));
    }
    private void move(float x, float y) {
        addViewPoint(active, x, y);
        if (front != null) front.append(Math.max(left, Math.min(left+W*scale, x)),
                Math.max(top, Math.min(top+H*scale, y)));
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!editable || preview.writing()) return true;
        int a=e.getActionMasked(), i=e.getActionIndex();
        boolean stylus = e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS;
        // A finger that starts at the left or right edge turns the page instead of drawing.
        if (swipeId != -1) {
            if (a == MotionEvent.ACTION_CANCEL) {
                // The system claimed the swipe as its back gesture. Back arrives next; see takeEdgeSwipe().
                swipeId = -1;
                stolenDir = swipeDir;
                stolenAt = android.os.SystemClock.uptimeMillis();
            }
            else if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) && e.getPointerId(i) == swipeId) {
                float inward = (e.getX(i) - swipeX) * -swipeDir, across = Math.abs(e.getY(i) - swipeY);
                swipeId = -1;
                if (inward >= swipeMin && inward > 1.5f * across && turner != null) turner.accept(swipeDir);
            }
            return true;
        }
        if (a == MotionEvent.ACTION_DOWN && !stylus && penId == -1) {
            float x = e.getX();
            swipeDir = x <= edge ? -1 : x >= getWidth() - edge ? 1 : 0;
            if (swipeDir != 0) { swipeId = e.getPointerId(0); swipeX = x; swipeY = e.getY(); return true; }
        }
        // TouchHelper suppresses reposted pen events. Keep handling ordinary MotionEvents when
        // the firmware delivers them without a raw stroke, including injected and finger input.
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            if (penId != -1 && !stylus) return true;
            float x=e.getX(i), y=e.getY(i);
            if (!pageBounds.contains((int)x, (int)y)) return true;
            requestUnbufferedDispatch(e);
            penId=e.getPointerId(i);
            active=new Stroke(page);
            addViewPoint(active,x,y);
            if (front != null) front.begin(x, y, scale * 4);
        } else if (a == MotionEvent.ACTION_MOVE && active != null) {
            int k=e.findPointerIndex(penId);
            if(k<0)return true;
            for (int h=0; h<e.getHistorySize(); h++) move(e.getHistoricalX(k,h), e.getHistoricalY(k,h));
            move(e.getX(k), e.getY(k));
        } else if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP)
                && active != null && e.getPointerId(i)==penId) {
            addViewPoint(active,e.getX(i),e.getY(i));
            Stroke finished = active;
            active=null;
            penId=-1;
            commit(finished);
            if (front != null) front.finish();
            return true;
        } else if (a == MotionEvent.ACTION_CANCEL) cancelTouch();
        if (front != null && active != null) front.render();
        else postInvalidateOnAnimation();
        return true;
    }
}
