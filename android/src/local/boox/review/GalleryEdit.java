package local.boox.review;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.*;
import java.util.UUID;
import org.json.JSONObject;

/** One disposable Gallery image per edit. The source review stays in private storage. */
final class GalleryEdit {
    static final String PACKAGE = "com.onyx.gallery";
    final Uri image;
    final int page;

    GalleryEdit(Uri image, int page) { this.image = image; this.page = page; }

    static boolean available(Context ctx) {
        return Build.VERSION.SDK_INT >= 29 && intent(Uri.parse("content://media/external/images/media/1"))
                .resolveActivity(ctx.getPackageManager()) != null;
    }
    static Intent intent(Uri uri) {
        Intent edit = new Intent(Intent.ACTION_EDIT).setPackage(PACKAGE).setDataAndType(uri, "image/png");
        edit.setClipData(ClipData.newRawUri("Review page", uri));
        return edit.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    }
    static GalleryEdit create(Context ctx, Bitmap bitmap, int page, String id) throws Exception {
        ContentResolver media = ctx.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "Review-p" + (page+1) + "-" + UUID.randomUUID() + ".png");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BOOX Review/");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = media.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Could not create a Gallery working copy.");
        try {
            try (OutputStream out = media.openOutputStream(uri)) {
                if (out == null || !bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                    throw new IOException("Could not write the Gallery page.");
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            media.update(uri, values, null, null);
            String pending = new JSONObject().put("uri",uri.toString()).put("page",page).toString();
            if (!ctx.getSharedPreferences("gallery",0).edit().putString(id,pending).commit())
                throw new IOException("Could not save the return address for this page.");
            return new GalleryEdit(uri, page);
        } catch (Exception error) {
            media.delete(uri, null, null);
            throw error;
        }
    }
    static GalleryEdit pending(Context ctx, String id) throws Exception {
        String data = ctx.getSharedPreferences("gallery",0).getString(id,null);
        if (data == null) return null;
        JSONObject json = new JSONObject(data);
        return new GalleryEdit(Uri.parse(json.getString("uri")), json.getInt("page"));
    }
    void finish(Context ctx, String id) {
        ctx.getSharedPreferences("gallery",0).edit().remove(id).commit();
        try { ctx.getContentResolver().delete(image,null,null); }
        catch (RuntimeException ignored) { /* The editor may already have removed the copy. */ }
    }
    static Bitmap read(Context ctx, Uri uri) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException("Gallery returned an unsupported image address.");
        byte[] data = Mac.read(ctx.getContentResolver().openInputStream(uri),24*1024*1024);
        BitmapFactory.Options info = new BitmapFactory.Options();
        info.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data,0,data.length,info);
        if (info.outWidth != Paper.W || info.outHeight != Paper.H)
            throw new IOException("Keep the original page dimensions in Gallery.");
        Bitmap image = BitmapFactory.decodeByteArray(data,0,data.length);
        if (image == null) throw new IOException("Could not read the marked page.");
        return image;
    }
    static String store(File folder, Bitmap bitmap) throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.PNG,100,png)) throw new IOException("Could not encode the marked page.");
        byte[] data = png.toByteArray();
        String hash = Mac.sha(data);
        File file = new File(folder,hash+".png");
        if (!file.exists()) Mac.write(file,data);
        return hash;
    }
}
