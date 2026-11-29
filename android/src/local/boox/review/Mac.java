package local.boox.review;

import android.util.AtomicFile;
import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.security.cert.*;
import javax.net.ssl.*;
import org.json.*;

final class Mac {
    final String base,token,pin;
    Mac(JSONObject config)throws Exception{
        URL url=new URL(config.getString("url"));
        if(!url.getProtocol().equals("https") || url.getHost().isEmpty() || url.getUserInfo()!=null)throw new IOException("Choose a Mac pairing file.");
        base=url.toExternalForm();token=config.getString("token");pin=config.getString("pin");
        if(!pin.matches("[a-f0-9]{64}") || token.length()<32)throw new IOException("Invalid pairing file.");
    }
    static String sha(byte[] data)throws Exception{
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder out=new StringBuilder();
        for(byte b:digest)out.append(String.format(java.util.Locale.US,"%02x",b&255));
        return out.toString();
    }
    static byte[] read(InputStream source,int limit)throws IOException{
        try(InputStream in=source;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[16384];int size;
            while((size=in.read(buffer))!=-1){
                if(out.size()+size>limit)throw new IOException("File exceeds the review size limit.");
                out.write(buffer,0,size);
            }
            return out.toByteArray();
        }
    }
    static void write(File file,byte[] data)throws IOException{
        AtomicFile af=new AtomicFile(file);FileOutputStream stream=af.startWrite();
        try{stream.write(data);af.finishWrite(stream);}catch(IOException e){af.failWrite(stream);throw e;}
    }
    byte[] request(String route,File upload,int limit)throws Exception{
        X509TrustManager trust=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] chain,String type)throws CertificateException{throw new CertificateException();}
            public void checkServerTrusted(X509Certificate[] chain,String type)throws CertificateException{
                try{if(chain.length==0 || !sha(chain[0].getEncoded()).equals(pin))throw new CertificateException("Mac identity changed. Pair again.");}
                catch(Exception e){throw new CertificateException(e);}
            }
        };
        SSLContext tls=SSLContext.getInstance("TLS");tls.init(null,new TrustManager[]{trust},null);
        HttpsURLConnection conn=(HttpsURLConnection)new URL(base+route).openConnection();
        conn.setSSLSocketFactory(tls.getSocketFactory());
        // The pairing file pins the exact leaf certificate, including for LAN IP URLs.
        conn.setHostnameVerifier((host,session)->true);conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("Authorization","Bearer "+token);
        conn.setConnectTimeout(8000);conn.setReadTimeout(65000);
        try{
            if(upload!=null){
                conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setFixedLengthStreamingMode(upload.length());
                conn.setRequestProperty("Content-Type","application/zip");
                try(InputStream in=new FileInputStream(upload);OutputStream out=conn.getOutputStream()){
                    byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }
            }
            if(conn.getResponseCode()!=200)throw new IOException("Mac returned HTTP "+conn.getResponseCode());
            return read(conn.getInputStream(),limit);
        }finally{conn.disconnect();}
    }
}
