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

    Paper(Context ctx){super(ctx);setBackgroundColor(0xffecece9);setContentDescription("Review page. Write or draw directly on the page.");}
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
        Stroke(int p){page=p;}
        void point(float x,float y){
            if(points.isEmpty())path.moveTo(x,y);else path.lineTo(x,y);
            points.add(new PointF(x,y));
        }
    }
    void restore(String data)throws JSONException{
        JSONArray all=new JSONArray(data);ink.clear();
        for(int i=0;i<all.length();i++){
            JSONObject obj=all.getJSONObject(i);Stroke s=new Stroke(obj.getInt("page"));
            JSONArray pts=obj.getJSONArray("points");
            for(int j=0;j<pts.length();j+=2)s.point((float)pts.getDouble(j),(float)pts.getDouble(j+1));
            ink.add(s);
        }
        invalidate();
    }
    String strokes()throws JSONException{
        JSONArray all=new JSONArray();
        for(Stroke s:ink){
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
    void undo(){for(int i=ink.size()-1;i>=0;i--)if(ink.get(i).page==page){ink.remove(i);changed.run();invalidate();return;}}
    private void drawStroke(Canvas c,Stroke s){
        if(s==null || s.points.isEmpty())return;
        paint.setColor(0xff191919);paint.setStrokeWidth(4);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        if(s.points.size()==1){paint.setStyle(Paint.Style.FILL);PointF p=s.points.get(0);c.drawCircle(p.x,p.y,2,paint);}
        else{paint.setStyle(Paint.Style.STROKE);c.drawPath(s.path,paint);}
        paint.setStyle(Paint.Style.FILL);
    }
    void drawPage(Canvas c,int p){
        c.save();c.clipRect(0,0,W,H);c.drawColor(Color.WHITE);
        c.save();c.translate(M,M);
        if(text!=null){
            int start=starts.get(p), end=p+1<count?starts.get(p+1):text.getHeight();
            c.clipRect(0,0,W-2*M,Math.min(CONTENT,end-start));c.translate(0,-start);text.draw(c);
        }else if(picture!=null){
            c.clipRect(0,0,W-2*M,CONTENT);float y=-p*(float)CONTENT;
            c.drawBitmap(picture,null,new RectF(0,y,W-2*M,y+picture.getHeight()*imageScale),null);
        }
        c.restore();for(Stroke s:ink)if(s.page==p)drawStroke(c,s);
        if(active!=null && active.page==p)drawStroke(c,active);c.restore();
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);scale=Math.min(getWidth()/(float)W,getHeight()/(float)H);
        left=(getWidth()-W*scale)/2;top=(getHeight()-H*scale)/2;
        c.save();c.translate(left,top);c.scale(scale,scale);drawPage(c,page);c.restore();
    }
    private void point(float x,float y){active.point(Math.max(0,Math.min(W,(x-left)/scale)),Math.max(0,Math.min(H,(y-top)/scale)));}
    @Override public boolean onTouchEvent(MotionEvent e){
        int a=e.getActionMasked(),i=e.getActionIndex();
        if(a==MotionEvent.ACTION_DOWN || a==MotionEvent.ACTION_POINTER_DOWN){
            if(penId!=-1 && e.getToolType(i)!=MotionEvent.TOOL_TYPE_STYLUS)return true;
            float x=e.getX(i),y=e.getY(i);
            if(x<left || y<top || x>left+W*scale || y>top+H*scale)return true;
            penId=e.getPointerId(i);active=new Stroke(page);point(x,y);
        }else if(a==MotionEvent.ACTION_MOVE && active!=null){
            int k=e.findPointerIndex(penId);if(k<0)return true;
            for(int h=0;h<e.getHistorySize();h++)point(e.getHistoricalX(k,h),e.getHistoricalY(k,h));
            point(e.getX(k),e.getY(k));
        }else if((a==MotionEvent.ACTION_UP || a==MotionEvent.ACTION_POINTER_UP) && active!=null && e.getPointerId(i)==penId){
            point(e.getX(i),e.getY(i));ink.add(active);active=null;penId=-1;changed.run();
        }else if(a==MotionEvent.ACTION_CANCEL){active=null;penId=-1;}
        invalidate();return true;
    }
}
