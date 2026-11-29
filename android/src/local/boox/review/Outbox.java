package local.boox.review;

import android.app.job.*;
import android.content.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Keeps complete, immutable submissions until the Mac confirms thread queueing. */
public final class Outbox extends JobService {
    private static final int JOB=36790;
    static File directory(Context context){
        File dir=new File(context.getFilesDir(),"outbox");
        if(!dir.isDirectory() && !dir.mkdirs())throw new IllegalStateException("Could not open outbox");
        return dir;
    }
    static void schedule(Context ctx){
        JobScheduler jobs=ctx.getSystemService(JobScheduler.class);
        JobInfo job=new JobInfo.Builder(JOB,new ComponentName(ctx,Outbox.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
            .setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
        jobs.schedule(job);
    }
    static String status(Context ctx,String key){
        return ctx.getSharedPreferences("receipts",MODE_PRIVATE).getString(key,"Waiting for Mac.");
    }
    static synchronized String deliver(Context ctx,File packet,Mac mac)throws Exception{
        String filename=packet.getName();
        String key=filename.substring(0,32);
        if(!packet.exists())return status(ctx,key);
        if(!filename.endsWith("-"+mac.pin+".zip"))return "Pair the originating Mac to send.";
        String result=new JSONObject(new String(mac.request("/reviews/"+key+"/reply",packet,8192),StandardCharsets.UTF_8)).getString("status");
        String label=result.equals("queued")?"Queued in the original Codex conversation.":
            result.equals("saved")?"Saved on Mac. Thread delivery will retry.":"Saved on Mac. Check the original conversation.";
        ctx.getSharedPreferences("receipts",MODE_PRIVATE).edit().putString(key,label).commit();
        if(result.equals("queued") || result.equals("notifying"))packet.delete();
        return label;
    }
    @Override public boolean onStartJob(JobParameters params){
        new Thread(()->{
            boolean retry=false;
            try{
                Mac mac=new Mac(new JSONObject(getSharedPreferences("ReviewActivity",MODE_PRIVATE).getString("mac","{}")));
                File[] files=directory(this).listFiles((dir,n)->n.matches("[a-f0-9]{32}-[a-f0-9]{64}-[a-f0-9]{64}\\.zip"));
                if(files!=null)for(File file:files){
                    if(!file.getName().endsWith("-"+mac.pin+".zip"))continue;
                    try{deliver(this,file,mac);retry|=file.exists();}catch(Exception ex){retry=true;}
                }
            }catch(Exception e){retry=true;}
            jobFinished(params,retry);
        },"boox-review-delivery").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){return true;}
}
