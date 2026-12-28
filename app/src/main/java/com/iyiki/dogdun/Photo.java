package com.iyiki.dogdun;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

class Photo {
    static String square(ContentResolver resolver, Uri uri, int size) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, options);
        }
        int shortest = Math.min(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (shortest / (options.inSampleSize * 2) >= size) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap full;
        try (InputStream in = resolver.openInputStream(uri)) {
            full = BitmapFactory.decodeStream(in, null, options);
        }
        if (full == null) throw new IOException("Resim okunamadı");
        Matrix turn = new Matrix();
        try (InputStream in = resolver.openInputStream(uri)) {
            int way = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            if (way == ExifInterface.ORIENTATION_ROTATE_90) turn.postRotate(90);
            if (way == ExifInterface.ORIENTATION_ROTATE_180) turn.postRotate(180);
            if (way == ExifInterface.ORIENTATION_ROTATE_270) turn.postRotate(270);
        }
        int side = Math.min(full.getWidth(), full.getHeight());
        float scale = (float) size / side;
        turn.postScale(scale, scale);
        Bitmap small = Bitmap.createBitmap(full, (full.getWidth() - side) / 2,
                (full.getHeight() - side) / 2, side, side, turn, true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 82, out);
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }
}
