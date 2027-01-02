package com.iyiki.dogdun;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Base64;
import android.view.Surface;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** Müzikli, hareketli kutlama videosu (720x1280 MP4). */
class Video {
    private static final int W = 720, H = 1280, FPS = 30, RATE = 44100, SECONDS = 11;

    private static class Sample {
        final byte[] data;
        final long time;
        final int flags;

        Sample(byte[] data, long time, int flags) {
            this.data = data;
            this.time = time;
            this.flags = flags;
        }
    }

    static void make(File out, String name, String message, String photo) throws IOException {
        List<Sample> sound = new ArrayList<>();
        MediaFormat soundFormat = encodeSound(melody(), sound);

        MediaFormat format = MediaFormat.createVideoFormat("video/avc", W, H);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaCodec codec = MediaCodec.createEncoderByType("video/avc");
        MediaMuxer muxer = null;
        Surface surface = null;
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            surface = codec.createInputSurface();
            codec.start();
            muxer = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            Scene scene = new Scene(name, message, photo);
            int[] state = {-1, -1, 0}; // video izi, ses izi, yazılan kare
            for (int i = 0; i < FPS * SECONDS; i++) {
                Canvas canvas = surface.lockHardwareCanvas();
                try {
                    scene.draw(canvas, i / (float) FPS);
                } finally {
                    surface.unlockCanvasAndPost(canvas);
                }
                drain(codec, muxer, soundFormat, sound, state, false);
            }
            codec.signalEndOfInputStream();
            drain(codec, muxer, soundFormat, sound, state, true);
            muxer.stop();
        } finally {
            codec.release();
            if (surface != null) surface.release();
            if (muxer != null) muxer.release();
        }
    }

    private static void drain(MediaCodec codec, MediaMuxer muxer, MediaFormat soundFormat,
            List<Sample> sound, int[] state, boolean end) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int waits = 0;
        while (true) {
            int index = codec.dequeueOutputBuffer(info, end ? 10_000 : 0);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!end) return;
                if (++waits > 500) throw new IllegalStateException("Video kodlayıcı yanıt vermiyor");
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                state[0] = muxer.addTrack(codec.getOutputFormat());
                state[1] = muxer.addTrack(soundFormat);
                muxer.start();
                for (Sample s : sound) {
                    MediaCodec.BufferInfo a = new MediaCodec.BufferInfo();
                    a.set(0, s.data.length, s.time, s.flags);
                    muxer.writeSampleData(state[1], ByteBuffer.wrap(s.data), a);
                }
            } else if (index >= 0) {
                boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                if (!config && info.size > 0) {
                    // Kare zamanı çizim hızından bağımsız olsun.
                    info.presentationTimeUs = state[2]++ * 1_000_000L / FPS;
                    muxer.writeSampleData(state[0], codec.getOutputBuffer(index), info);
                }
                codec.releaseOutputBuffer(index, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
            }
        }
    }

    /** "İyi ki doğdun" ezgisi (1893, kamu malı), çan sesiyle üretilir. */
    private static short[] melody() {
        double g = 392, a = 440, b = 493.88, c = 523.25, d = 587.33, e = 659.25, f = 698.46, g2 = 783.99;
        double[][] notes = {
            {g, .75}, {g, .25}, {a, 1}, {g, 1}, {c, 1}, {b, 2},
            {g, .75}, {g, .25}, {a, 1}, {g, 1}, {d, 1}, {c, 2},
            {g, .75}, {g, .25}, {g2, 1}, {e, 1}, {c, 1}, {b, 1}, {a, 1},
            {f, .75}, {f, .25}, {e, 1}, {c, 1}, {d, 1}, {c, 2.5}};
        short[] pcm = new short[RATE * SECONDS];
        double at = 0.3, beat = 0.4;
        for (double[] note : notes) {
            int start = (int) (at * RATE), length = (int) ((note[1] * beat + 0.25) * RATE);
            for (int i = 0; i < length && start + i < pcm.length; i++) {
                double t = i / (double) RATE;
                double wave = Math.sin(2 * Math.PI * note[0] * t)
                        + 0.3 * Math.sin(4 * Math.PI * note[0] * t);
                double volume = Math.min(1, t / 0.01) * Math.exp(-2.5 * t)
                        * Math.min(1, (length - i) / (0.05 * RATE));
                int value = pcm[start + i] + (int) (wave * volume * 11000);
                pcm[start + i] = (short) Math.max(-32768, Math.min(32767, value));
            }
            at += note[1] * beat;
        }
        return pcm;
    }

    private static MediaFormat encodeSound(short[] pcm, List<Sample> out) throws IOException {
        MediaFormat format = MediaFormat.createAudioFormat("audio/mp4a-latm", RATE, 1);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 128_000);
        MediaCodec codec = MediaCodec.createEncoderByType("audio/mp4a-latm");
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MediaFormat result = null;
            int sent = 0, idle = 0;
            boolean closed = false;
            while (true) {
                if (!closed) {
                    int in = codec.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(in);
                        buffer.clear();
                        int count = Math.min(pcm.length - sent, buffer.remaining() / 2);
                        buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, sent, count);
                        long time = sent * 1_000_000L / RATE;
                        sent += count;
                        closed = sent >= pcm.length;
                        codec.queueInputBuffer(in, 0, count * 2, time,
                                closed ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    }
                }
                int index = codec.dequeueOutputBuffer(info, 10_000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    result = codec.getOutputFormat();
                } else if (index >= 0) {
                    idle = 0;
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        byte[] data = new byte[info.size];
                        ByteBuffer buffer = codec.getOutputBuffer(index);
                        buffer.position(info.offset);
                        buffer.get(data);
                        out.add(new Sample(data, info.presentationTimeUs,
                                info.flags & ~MediaCodec.BUFFER_FLAG_END_OF_STREAM));
                    }
                    codec.releaseOutputBuffer(index, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                } else if (closed && ++idle > 500) {
                    throw new IllegalStateException("Ses kodlayıcı yanıt vermiyor");
                }
            }
            if (result == null) throw new IllegalStateException("Ses kodlanamadı");
            return result;
        } finally {
            codec.release();
        }
    }

    private static class Scene {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint back = new Paint();
        private final String name;
        private final Bitmap photo;
        private final StaticLayout message;
        private final int[] colors = {0xffffc43d, 0xffffffff, 0xff6ee7b7, 0xffff8fab};

        Scene(String name, String text, String data) {
            this.name = name;
            Bitmap face = null;
            if (data != null && data.startsWith("data:")) {
                byte[] bytes = Base64.decode(data.substring(data.indexOf(',') + 1), Base64.DEFAULT);
                face = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            }
            photo = face;
            back.setShader(new LinearGradient(0, 0, W, H,
                    new int[]{0xff4b3fd1, 0xff8b5cf6, 0xffec6fa9}, null, Shader.TileMode.CLAMP));
            paint.setTextAlign(Paint.Align.CENTER);
            TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            words.setColor(0xffffffff);
            int size = 42;
            StaticLayout layout;
            do {
                words.setTextSize(size);
                layout = StaticLayout.Builder.obtain(text, 0, text.length(), words, W - 100)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER).build();
                size -= 2;
            } while (layout.getHeight() > 300 && size > 18);
            message = layout;
        }

        /** 0'dan 1'e, sonunda hafifçe taşarak yaklaşır. */
        private static float pop(float t, float from, float length) {
            float x = Math.max(0, Math.min(1, (t - from) / length)) - 1;
            return 1 + x * x * (2.7f * x + 1.7f);
        }

        private static float fade(float t, float from) {
            return Math.max(0, Math.min(1, (t - from) / 0.8f));
        }

        void draw(Canvas c, float t) {
            c.drawRect(0, 0, W, H, back);
            balloons(c, t);
            confetti(c, t);

            float title = pop(t, 0.2f, 0.8f);
            c.save();
            c.scale(title, title, W / 2f, 170);
            text(c, "İyi ki Doğdun", 190, 78, true, 1);
            c.restore();

            float face = pop(t, 0.9f, 0.9f) * (1 + 0.025f * (float) Math.sin(t * 5));
            c.save();
            c.scale(face, face, W / 2f, 460);
            if (photo != null) {
                Path circle = new Path();
                circle.addCircle(W / 2f, 460, 180, Path.Direction.CW);
                c.save();
                c.clipPath(circle);
                c.drawBitmap(photo, new Rect(0, 0, photo.getWidth(), photo.getHeight()),
                        new RectF(W / 2f - 180, 280, W / 2f + 180, 640), paint);
                c.restore();
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(12);
                paint.setColor(0xffffffff);
                c.drawCircle(W / 2f, 460, 180, paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                text(c, "🎂", 550, 250, false, 1);
            }
            c.restore();

            float rise = pop(t, 1.9f, 0.8f);
            if (t > 1.9f) text(c, name, 760 + (1 - rise) * 200, 70, true, fade(t, 1.9f));

            float shown = fade(t, 3.2f);
            if (shown > 0) {
                message.getPaint().setAlpha((int) (255 * shown));
                c.save();
                c.translate(50, 830 + (1 - shown) * 40);
                message.draw(c);
                c.restore();
            }
        }

        private void text(Canvas c, String value, float y, float size, boolean bold, float alpha) {
            paint.setColor(0xffffffff);
            paint.setAlpha((int) (255 * alpha));
            paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            paint.setTextSize(size);
            float width = paint.measureText(value);
            if (width > W - 60) paint.setTextSize(size * (W - 60) / width);
            c.drawText(value, W / 2f, y, paint);
            paint.setAlpha(255);
        }

        private void confetti(Canvas c, float t) {
            for (int i = 0; i < 110; i++) {
                float x = (i * 397) % W + 25 * (float) Math.sin(t * 2 + i);
                float y = ((i * 733) % (H + 100) + t * (90 + i % 7 * 28)) % (H + 100) - 50;
                c.save();
                c.translate(x, y);
                c.rotate(i * 37 + t * (60 + i % 5 * 30));
                paint.setColor(colors[i % 4]);
                paint.setAlpha(200);
                c.drawRect(-9, -5, 9, 5, paint);
                c.restore();
            }
            paint.setAlpha(255);
        }

        private void balloons(Canvas c, float t) {
            for (int i = 0; i < 7; i++) {
                float x = 60 + i * 100 + 20 * (float) Math.sin(t * 1.5f + i * 2);
                float y = H + 150 + (i * 271) % 600 - t * (150 + i % 3 * 35);
                paint.setColor(colors[i % 4]);
                paint.setStrokeWidth(3);
                paint.setAlpha(120);
                c.drawLine(x, y + 60, x - 10, y + 180, paint);
                paint.setAlpha(170);
                c.drawOval(x - 48, y - 62, x + 48, y + 62, paint);
            }
            paint.setAlpha(255);
        }
    }
}
