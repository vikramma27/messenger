import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;

/**
 * Weighs photos on the phone itself, with the encoders of its Android: app_process / Weigh IN OUT. For every picture in IN, at the sizes the app
 * sends, it writes the plain picture (PNG) and what each format makes of it, and prints one line for each: name, side, format, bytes, dots, times.
 */
public class Weigh {
    interface Make { byte[] go() throws Throwable; }
    static String out;
    static byte[] squeeze(Bitmap b, Bitmap.CompressFormat f, int q) { ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(f, q, o); return o.toByteArray(); }
    static double middle(double[] t) { Arrays.sort(t); return t[t.length / 2]; }
    static void keep(String name, byte[] b) throws Exception { try (FileOutputStream o = new FileOutputStream(out + "/" + name)) { o.write(b); } }

    static Bitmap open(File f, int side, int shorter) throws Exception {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (d, info, s) -> {
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            double k = Math.min(1.0, Math.max((double) side / Math.max(w, h), (double) shorter / Math.min(w, h)));
            if (k < 1) d.setTargetSize((int) (w * k), (int) (h * k));
        });
    }

    static void weigh(String name, String end, int side, String how, Bitmap b, Make make) {
        try {
            byte[] r = null; double[] made = new double[3], read = new double[3], small = new double[3];
            for (int i = 0; i < 3; i++) { long t = System.nanoTime(); r = make.go(); made[i] = (System.nanoTime() - t) / 1e6; }
            if (!how.startsWith("AVIF")) for (int i = 0; i < 3; i++) {
                long t = System.nanoTime(); BitmapFactory.decodeByteArray(r, 0, r.length); read[i] = (System.nanoTime() - t) / 1e6;
                BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 2; t = System.nanoTime(); BitmapFactory.decodeByteArray(r, 0, r.length, o); small[i] = (System.nanoTime() - t) / 1e6;
            }
            keep(name + "-" + side + "-" + how + "." + end, r);
            System.out.printf("W|%s|%d|%s|%d|%d|%d|%.0f|%.0f|%.0f%n", name, side, how, r.length, b.getWidth(), b.getHeight(), middle(made), middle(read), middle(small));
        } catch (Throwable x) { System.out.println("N|" + name + "|" + side + "|" + how + "|" + x); }
    }

    /** The writer of AVIF is a library of its own and needs an encoder for AV1 in the phone: called by its name, so that everything else runs without it. */
    static byte[] avif(Bitmap b, int q) throws Throwable {
        File f = new File(out, "part.avif"); f.delete();
        Class<?> k = Class.forName("androidx.heifwriter.AvifWriter$Builder");
        try {
            Object m = k.getConstructor(String.class, int.class, int.class, int.class).newInstance(f.getPath(), b.getWidth(), b.getHeight(), 2);
            call(m, "setQuality", int.class, q); Object w = call(m, "build", null, null);
            call(w, "start", null, null); call(w, "addBitmap", Bitmap.class, b); call(w, "stop", long.class, 60000L); call(w, "close", null, null);
        } catch (java.lang.reflect.InvocationTargetException x) { throw x.getCause(); }
        return java.nio.file.Files.readAllBytes(f.toPath());
    }

    static Object call(Object on, String name, Class<?> kind, Object with) throws Exception {
        java.lang.reflect.Method m = kind == null ? on.getClass().getMethod(name) : on.getClass().getMethod(name, kind); m.setAccessible(true);
        return kind == null ? m.invoke(on) : m.invoke(on, with);
    }

    public static void main(String[] a) throws Exception {
        out = a[1]; android.os.Looper.prepareMainLooper(); // the encoder of AVIF tells its news to the main thread
        Bitmap.CompressFormat jpeg = Bitmap.CompressFormat.JPEG, webp = Bitmap.CompressFormat.WEBP_LOSSY, exact = Bitmap.CompressFormat.WEBP_LOSSLESS;
        System.out.println("P|" + Build.VERSION.RELEASE + "|" + Build.VERSION.SDK_INT + "|" + Runtime.getRuntime().availableProcessors());
        File[] all = new File(a[0]).listFiles(); Arrays.sort(all);
        for (File f : all) {
            String name = f.getName().replaceAll("\\..*", ""); boolean screen = name.startsWith("screen");
            for (int side : new int[]{2048, 4096}) {
                Bitmap b = open(f, side, screen ? (side == 2048 ? 1080 : 1440) : 0);
                if (side == 4096 && Math.max(b.getWidth(), b.getHeight()) <= 2048) continue; // nothing larger to send
                keep(name + "-" + side + "-plain.png", squeeze(b, Bitmap.CompressFormat.PNG, 100));
                for (int q : side == 2048 ? new int[]{82} : new int[]{92}) weigh(name, "jpg", side, "JPEG " + q, b, () -> squeeze(b, jpeg, q));
                for (int q : side == 2048 ? new int[]{75, 80, 85, 90} : new int[]{85, 90}) weigh(name, "webp", side, "WebP " + q, b, () -> squeeze(b, webp, q));
                if (screen) weigh(name, "webp", side, "WebP exact", b, () -> squeeze(b, exact, 50));
                if (side == 2048) for (int q : new int[]{60, 75, 85}) weigh(name, "avif", side, "AVIF " + q, b, () -> avif(b, q));
                b.recycle();
            }
        }
        System.out.println("END"); System.exit(0);
    }
}
