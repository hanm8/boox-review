package local.boox.review;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.zip.*;
import org.json.*;

public final class ReviewActivity extends Activity{
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout root,bar;
    private Button back,forward,undo,send,gallery;
    private static final int EDIT_PAGE=2, PICK_MARKED_PAGE=3;
    private android.net.Uri galleryResult;
    private boolean resumed, awaitingGallery;
    private TextView title,counter,status;
    private Mac mac;
    private Paper paper;
    private JSONArray items=new JSONArray();
    private JSONObject current;
    private File folder;
    private boolean busy;
    private int generation, editNumber;
    private static final int DARK=0xff161614;
    private static final int MIB=1024*1024;
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static String str(byte[] b){return new String(b,StandardCharsets.UTF_8);}
    private String pref(String key,String fallback){return getPreferences(0).getString(key,fallback);}
    private void save(String key,String value){getPreferences(0).edit().putString(key,value).apply();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(android.os.Build.VERSION.SDK_INT>=35)getWindow().setDecorFitsSystemWindows(true);
        try{mac=new Mac(new JSONObject(pref("mac","{}")));items=new JSONArray(pref("items","[]"));}catch(Exception ignored){}
        if(mac!=null)Outbox.schedule(this);
        inbox();
        if(state!=null && state.containsKey("open")){
            try{JSONObject item=new JSONObject(state.getString("open"));open(item,state.getInt("page"));return;}catch(Exception ignored){}
        }
        if(mac!=null)refresh();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        if(current!=null && paper!=null){state.putString("open",current.toString());state.putInt("page",paper.page);}
    }
    int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    TextView label(String s,int size){
        TextView v=new TextView(this);v.setText(s);v.setTextColor(DARK);v.setTextSize(size);v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(dp(8),dp(4),dp(8),dp(4));return v;
    }
    Button button(LinearLayout group,String s,Runnable click){
        Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(15);b.setMinWidth(0);b.setMinimumWidth(0);
        b.setPadding(dp(10),dp(3),dp(10),dp(3));b.setOnClickListener(v->click.run());group.addView(b);return b;
    }
    void frame(){
        generation++;root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(-1);setContentView(root);
        if(android.os.Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,in)->{
            android.graphics.Insets i=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(i.left,i.top,i.right,i.bottom);return in;});
        bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);root.addView(bar);
    }
    void inbox(){
        current=null;paper=null;busy=false;frame();title=label("Review inbox",24);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(mac!=null)button(bar,"Refresh",this::refresh);button(bar,"Pair Mac",this::picker);
        status=label(mac==null?"Choose the pairing file from your Mac.":"Tap a file to review it.",15);root.addView(status);
        ScrollView scroll=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(1);scroll.addView(list);root.addView(scroll);
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);if(item!=null)button(list,item.optString("name"),()->open(item,0));
        }
    }
    void picker(){
        Intent it=new Intent(Intent.ACTION_OPEN_DOCUMENT);it.setType("*/*");it.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(it,1);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if (code==EDIT_PAGE || code==PICK_MARKED_PAGE) {
            awaitingGallery=false;
            galleryResult=result==RESULT_OK && data!=null ? data.getData() : null;
            restoreGalleryEdit();
            return;
        }
        if(code!=1 || result!=RESULT_OK || data==null)return;
        try{
            String cfg=str(Mac.read(getContentResolver().openInputStream(data.getData()),8192));
            mac=new Mac(new JSONObject(cfg));getPreferences(0).edit().putString("mac",cfg).commit();Outbox.schedule(this);items=new JSONArray();save("items","[]");inbox();refresh();
        }catch(Exception e){status.setText("Could not pair. "+e.getMessage());}
    }
    interface Work{void run()throws Exception;}
    void work(Work task){
        int owner=generation;
        worker.submit(()->{try{task.run();}catch(Exception e){runOnUiThread(()->{
            if(owner==generation){busy=false;status.setText("Could not complete. "+e.getMessage());if(paper!=null)controls();}
        });}});
    }
    void refresh(){
        if(mac==null || busy)return;busy=true;status.setText("Checking Mac…");int owner=generation;Mac connection=mac;
        work(()->{
            JSONArray fresh=new JSONArray(str(connection.request("/reviews",null,4*MIB)));
            runOnUiThread(()->{if(owner!=generation)return;items=fresh;save("items",fresh.toString());inbox();
                if(items.length()==0)status.setText("Inbox empty. Send a file from Codex.");});
        });
    }
    void open(JSONObject item,int page){
        if(mac==null)return;
        String id=item.optString("id");if(!id.matches("[0-9a-f]{32}"))return;
        frame();busy=true;current=item;paper=null;title=label(item.optString("name"),20);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        button(bar,"Inbox",()->{if(!busy)inbox();});status=label("Opening…",14);root.addView(status);
        File dir=new File(getFilesDir(),id);dir.mkdirs();folder=dir;Mac connection=mac;int owner=generation;
        work(()->{
            File src=new File(dir,"original");byte[] data;
            if(src.isFile())data=Mac.read(new FileInputStream(src),20*MIB);
            else data=connection.request("/reviews/"+id+"/original",null,20*MIB);
            if(!Mac.sha(data).equals(item.getString("sha256")))throw new IOException("Original does not match the Mac copy.");
            if(!src.isFile())Mac.write(src,data);
            File draft=new File(dir,"ink.json");String ink=Drafts.load(draft);
            runOnUiThread(()->{if(owner!=generation)return;try{reader(data,ink,page);}catch(Exception e){busy=false;status.setText("Could not open file. "+e.getMessage());}});
        });
    }
    void reader(byte[] data,String ink,int page)throws Exception{
        Paper view=new Paper(this,folder);String name=current.getString("name").toLowerCase(java.util.Locale.ROOT);
        if(name.endsWith(".md")||name.endsWith(".markdown"))view.markdown(str(data));
        else{
            BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,opt);
            if(opt.outWidth<=0 || opt.outHeight<=0)throw new IOException("Unsupported or damaged image.");
            opt.inSampleSize=1;
            while((long)(opt.outWidth/opt.inSampleSize)*(opt.outHeight/opt.inSampleSize)>12000000)opt.inSampleSize*=2;
            opt.inJustDecodeBounds=false;Bitmap bmp=BitmapFactory.decodeByteArray(data,0,data.length,opt);
            if(bmp==null)throw new IOException("Unable to decode image.");view.image(bmp);
        }
        view.restore(ink);view.page=Math.min(page,view.count-1);paper=view;
        root.addView(view.layeredView(),new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout tools=new LinearLayout(this);tools.setGravity(Gravity.CENTER);root.addView(tools);
        back=button(tools,"‹",()->turn(-1));back.setContentDescription("Previous page");
        counter=label("",15);tools.addView(counter);forward=button(tools,"›",()->turn(1));forward.setContentDescription("Next page");
        undo=button(tools,"Undo",()->paper.undo());
        gallery=GalleryEdit.available(this)?button(tools,"Write with BOOX pen",this::startGalleryEdit):null;
        send=button(tools,"Send to Codex",this::submit);
        File draft = new File(folder, "ink.json");
        String id = current.getString("id");
        view.changed = () -> {
            int edit = ++editNumber;
            getSharedPreferences("receipts", MODE_PRIVATE).edit().remove(id).apply();
            Drafts.save(draft, view.snapshot(), error -> runOnUiThread(() -> {
                if (paper != view || edit != editNumber || busy) return;
                String message = error == null ? "Draft saved on this tablet." : "Could not save draft. " + error.getMessage();
                if (!message.contentEquals(status.getText())) status.setText(message);
            }));
            undo.setEnabled(view.canUndo());
            send.setEnabled(view.hasInk());
        };
        busy=false;status.setText(getSharedPreferences("receipts",MODE_PRIVATE).getString(current.optString("id"),ink.equals("[]")?"Write or draw on the page.":"Saved marks restored."));controls();
        restoreGalleryEdit();
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        resumed = true;
        restoreGalleryEdit();
    }
    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }
    private void startGalleryEdit() {
        if (busy || paper == null) return;
        String id=current.optString("id");
        try {
            if (GalleryEdit.pending(this,id)!=null) { restoreGalleryEdit(); return; }
        } catch (Exception e) { status.setText(e.getMessage()); return; }
        int owner=generation, page=paper.page;
        busy=true; controls(); paper.setEditable(false);
        status.setText("Opening this page in BOOX Gallery…");
        Bitmap base=paper.pageImage(page);
        worker.execute(()->{
            try {
                GalleryEdit edit=GalleryEdit.create(this,base,page,id);
                runOnUiThread(()->{
                    if (owner!=generation || isDestroyed()) { edit.finish(this,id); return; }
                    try {
                        awaitingGallery=true;
                        startActivityForResult(GalleryEdit.intent(edit.image),EDIT_PAGE);
                    } catch (RuntimeException e) {
                        edit.finish(this,id); awaitingGallery=false; galleryDone("Could not open Gallery. "+e.getMessage());
                    }
                });
            } catch (Exception e) { runOnUiThread(()->{if(owner==generation) galleryDone(e.getMessage());}); }
        });
    }
    private void galleryDone(String message) {
        busy=false;
        if (paper!=null) paper.setEditable(true);
        status.setText(message); controls();
    }
    private void restoreGalleryEdit() {
        if (!resumed || awaitingGallery || paper==null || current==null || isFinishing()) return;
        String id=current.optString("id");
        GalleryEdit edit;
        try { edit=GalleryEdit.pending(this,id); }
        catch (Exception e) { galleryDone(e.getMessage()); return; }
        if (edit==null || importingGallery) return;
        importingGallery=true;
        int owner=generation;
        busy=true; controls(); paper.setEditable(false);
        android.net.Uri returned=galleryResult;
        galleryResult=null;
        File dir=folder;
        Paper view=paper;
        Bitmap base=view.pageImage(edit.page);
        worker.execute(()->{
            try {
                Bitmap marked;
                if(returned!=null && "content".equals(returned.getScheme()) && !returned.equals(edit.image)) {
                    marked=GalleryEdit.read(this,returned);
                } else marked=GalleryEdit.read(this,edit.image);
                boolean changed=!marked.sameAs(base);
                String hash=changed?GalleryEdit.store(dir,marked):null;
                runOnUiThread(()->{
                    if(owner!=generation || isDestroyed()) return;
                    if (hash==null) {
                        edit.finish(this,id); importingGallery=false; galleryDone("Back from Gallery. Page unchanged."); return;
                    }
                    java.util.ArrayList<Paper.Stroke> snapshot=view.snapshot();
                    snapshot.add(new Paper.Stroke(edit.page,hash));
                    Drafts.save(new File(dir,"ink.json"),snapshot,error->runOnUiThread(()->{
                        importingGallery=false;
                        if (error!=null) {
                            if(owner==generation) galleryDone("Could not save Gallery draft. "+error.getMessage());
                            return;
                        }
                        getSharedPreferences("receipts",MODE_PRIVATE).edit().remove(id).apply();
                        edit.finish(this,id);
                        if(owner==generation && !isDestroyed()) {
                            view.addGalleryPage(edit.page,hash);
                            galleryDone("BOOX pen marks saved on this page.");
                        }
                    }));
                });
            } catch (Exception e) { runOnUiThread(()->{
                importingGallery=false;
                if(owner!=generation || isDestroyed())return;
                galleryDone("Could not import the Gallery image. "+e.getMessage());
                new AlertDialog.Builder(this).setMessage("Select the saved Gallery page to recover your marks.")
                    .setPositiveButton("Select image",(d,w)->{
                        awaitingGallery=true;
                        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*"),PICK_MARKED_PAGE);
                    }).setNegativeButton("Later",null).setNeutralButton("Discard edit",(d,w)->edit.finish(this,id)).show();
            }); }
        });
    }
    private boolean importingGallery;
    void controls(){
        if(paper==null || send==null)return;
        counter.setText((paper.page+1)+" / "+paper.count);back.setEnabled(!busy && paper.page>0);
        forward.setEnabled(!busy && paper.page+1<paper.count);undo.setEnabled(!busy && paper.canUndo());
        send.setEnabled(!busy && paper.hasInk());
        if(gallery!=null)gallery.setEnabled(!busy);
    }
    void turn(int delta){paper.setEditable(false);paper.page+=delta;paper.setEditable(true);paper.invalidate();controls();}
    static void entry(ZipOutputStream z,String name,byte[] data)throws IOException{
        z.putNextEntry(new ZipEntry(name));z.write(data);z.closeEntry();
    }
    void submit(){
        if(busy || paper==null)return;busy=true;controls();status.setText("Returning original and marked pages…");
        Paper sheet=paper;editNumber++;sheet.setEditable(false);File dir=folder;
        String key=current.optString("id");int owner=generation;
        Mac connection=mac;
        work(()->{
            File bundle=File.createTempFile("return-",".part",Outbox.directory(this));
            try{
                try(ZipOutputStream z=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(bundle)))){
                    entry(z,"original",Mac.read(new FileInputStream(new File(dir,"original")),20*MIB));entry(z,"ink.json",bytes(sheet.strokes()));
                    for(int idx:sheet.marked()){
                        Bitmap b=Bitmap.createBitmap(Paper.W,Paper.H,Bitmap.Config.ARGB_8888);sheet.drawPage(new Canvas(b),idx);
                        z.putNextEntry(new ZipEntry("page-"+(idx+1)+".png"));b.compress(Bitmap.CompressFormat.PNG,100,z);z.closeEntry();b.recycle();
                    }
                }
                String version=Mac.sha(bytes(sheet.strokes()));
                File pending=new File(Outbox.directory(this),key+"-"+version+"-"+connection.pin+".zip");
                if(!pending.exists() && !bundle.renameTo(pending))throw new IOException("Could not save submission.");
                getSharedPreferences("receipts",MODE_PRIVATE).edit().putString(key,"Waiting for Mac.").commit();
                Outbox.schedule(this);
                String result;
                try{result=Outbox.deliver(this,pending,connection);}
                catch(Exception offline){result="Waiting for Mac. Saved for background retry.";}
                final String label=result;
                runOnUiThread(()->{if(owner!=generation)return;busy=false;status.setText(label);controls();});
            }finally{bundle.delete();runOnUiThread(()->sheet.setEditable(true));}
        });
    }
    @Override public void onBackPressed(){if(busy && paper!=null)return;if(current!=null)inbox();else super.onBackPressed();}
    @Override public void onDestroy(){worker.shutdown();super.onDestroy();}
}
