package com.moispano.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.BitmapFactory;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.opencv.android.OpenCVLoader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class OpenCvPanoramaInstrumentedTest {
    @Test
    public void stitchesTwoOverlappingFrames() throws Exception {
        assertTrue("OpenCV native library failed to load", OpenCVLoader.initDebug());
        Context context = ApplicationProvider.getApplicationContext();
        int sourceWidth = 1280;
        int height = 720;
        int frameWidth = 1020;
        int offset = 260;

        Bitmap source = Bitmap.createBitmap(sourceWidth, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(source);
        canvas.drawColor(Color.rgb(24, 32, 44));
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random random = new Random(20261121L);
        for (int i = 0; i < 180; i++) {
            int x = random.nextInt(sourceWidth - 80);
            int y = random.nextInt(height - 80);
            int size = 12 + random.nextInt(55);
            paint.setColor(Color.rgb(60 + random.nextInt(196), 60 + random.nextInt(196),
                    60 + random.nextInt(196)));
            if (i % 2 == 0) {
                canvas.drawRect(x, y, x + size, y + size, paint);
            } else {
                canvas.drawCircle(x + size / 2f, y + size / 2f, size / 2f, paint);
            }
            paint.setColor(Color.WHITE);
            paint.setTextSize(16f + random.nextInt(18));
            canvas.drawText(String.valueOf(i), x + 4, y + size + 20, paint);
        }

        Bitmap left = Bitmap.createBitmap(source, 0, 0, frameWidth, height);
        Bitmap right = Bitmap.createBitmap(source, offset, 0, frameWidth, height);
        File leftFile = new File(context.getCacheDir(), "opencv_test_left.jpg");
        File rightFile = new File(context.getCacheDir(), "opencv_test_right.jpg");
        File output = new File(context.getCacheDir(), "opencv_test_result.jpg");
        try {
            writeJpeg(left, leftFile);
            writeJpeg(right, rightFile);
            OpenCvPanorama.stitch(Arrays.asList(readBytes(leftFile), readBytes(rightFile)), output);

            assertTrue("No panorama was generated", output.isFile() && output.length() > 0);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(output.getAbsolutePath(), bounds);
            assertTrue("Expected a wider stitched result, got " + bounds.outWidth + "x" + bounds.outHeight,
                    bounds.outWidth > 1100 && bounds.outHeight >= 600);
        } finally {
            left.recycle();
            right.recycle();
            source.recycle();
            //noinspection ResultOfMethodCallIgnored
            leftFile.delete();
            //noinspection ResultOfMethodCallIgnored
            rightFile.delete();
            //noinspection ResultOfMethodCallIgnored
            output.delete();
        }
    }

    private static byte[] readBytes(File file) throws Exception {
        FileInputStream input = new FileInputStream(file);
        ByteArrayOutputStream output = new ByteArrayOutputStream((int) file.length());
        try {
            byte[] buffer = new byte[16 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        } finally {
            input.close();
            output.close();
        }
    }

    private static void writeJpeg(Bitmap bitmap, File file) throws Exception {
        FileOutputStream output = new FileOutputStream(file);
        try {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, output));
        } finally {
            output.close();
        }
    }
}
