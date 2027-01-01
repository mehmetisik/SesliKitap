package tr.seslikitap;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import io.legere.pdfiumandroid.PdfDocument;
import io.legere.pdfiumandroid.PdfPage;
import io.legere.pdfiumandroid.PdfTextPage;
import io.legere.pdfiumandroid.PdfiumCore;
import io.legere.pdfiumandroid.util.Config;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/** PDF'i bir kez yazıya çevirip (veya bilgisayardan gelen hazır yazıyı) kitaplığa ekler. PDF'in kendisi saklanmaz. Ayrı iş parçacığında çalışır. */
final class Aktarici {
    interface Ilerleme {
        /** false dönerse durur. */
        boolean sayfa(int i, int n);
    }

    static final class Hata extends Exception {
        Hata(String s) {
            super(s);
        }
    }

    private Aktarici() { }

    static String aktar(Context c, Uri uri, Ilerleme ilerleme) throws Hata {
        // PDF motoru dosyada ileri geri gider; bulut klasörleri buna izin vermeyebilir, bu yüzden geçici kopya.
        File gecici = new File(c.getCacheDir(), "aktarilan.pdf");
        try {
            String sesli = sesliAktar(c, uri, ilerleme);
            if (sesli != null) return sesli.isEmpty() ? null : sesli;
            String kimlik = kopyala(c, uri, gecici);
            if (Depo.dosya(c, kimlik).exists() && Depo.ayar(c).contains("ad_" + kimlik)) return kimlik;
            if (Kitap.kitapMi(gecici)) {        // bilgisayardaki programın "Telefona aktar" dosyası
                try {
                    Depo.ekle(c, Kitap.oku(gecici, kimlik));
                } catch (IOException h) {
                    throw new Hata("Bu kitap dosyası eksik veya bozuk. Bilgisayardan yeniden gönderin.");
                }
                return kimlik;
            }
            if (!pdfMi(gecici))
                throw new Hata("Bu dosya kitap değil. PDF veya bilgisayardan aktarılan .skitap dosyası seçin.");
            Kitap k = coz(c, ad(c, uri), gecici, ilerleme);
            if (k == null) return null;
            k.kimlik = kimlik;
            Depo.ekle(c, k);
            return kimlik;
        } catch (IOException | SecurityException h) {
            String m = String.valueOf(h.getMessage()).toLowerCase(java.util.Locale.ROOT);
            throw new Hata(m.contains("password") ? "Bu PDF şifreli, açılamıyor."
                    : m.contains("space") ? "Telefonda yer kalmamış." : "Bu PDF açılamadı. Dosya bozuk olabilir.\n\nAyrıntı: " + h.getMessage());
        } catch (OutOfMemoryError h) {
            throw new Hata("Bu kitap telefonun belleğine sığmadı.");
        } finally {
            gecici.delete();
        }
    }

    private static final String SES_IMZA = "SESLIKITAP2\n";

    /**
     * Bilgisayarın "Doğal sesle" dosyası: imza, "yazı boyu ses boyu", yazı (Kitap biçimi), MP3.
     * Yüzlerce MB olabilir: geçici kopya çıkarılmaz, ses doğrudan yerine yazılır.
     * Dosya bu türden değilse null, vazgeçildiyse boş döner.
     */
    private static String sesliAktar(Context c, Uri uri, Ilerleme ilerleme) throws IOException, Hata {
        File yazi = null, ses = null;
        boolean tamam = false;
        try (InputStream g = new java.io.BufferedInputStream(ac(c, uri), 1 << 16)) {
            for (int i = 0; i < SES_IMZA.length(); i++) if (g.read() != SES_IMZA.charAt(i)) return null;
            StringBuilder s = new StringBuilder();
            for (int h; (h = g.read()) != '\n'; s.append((char) h)) if (h < 0 || s.length() > 40) throw eksik();
            String[] boy = s.toString().split(" ");
            int n;
            long m;
            try {
                n = Integer.parseInt(boy[0]);
                m = Long.parseLong(boy[1]);
            } catch (NumberFormatException | IndexOutOfBoundsException h) {
                throw eksik();
            }
            if (n < 1 || n > 50_000_000 || m < 1) throw eksik();
            byte[] b = new byte[n];
            for (int i = 0, k; i < n; i += k) if ((k = g.read(b, i, n - i)) < 0) throw eksik();
            String kimlik = ozet(MessageDigest.getInstance("SHA-256").digest(b));
            File var = Depo.ses(c, kimlik);
            if (var != null && var.length() == m && Depo.dosya(c, kimlik).exists()) {
                tamam = true;
                return kimlik;
            }
            yazi = new File(c.getCacheDir(), "aktarilan.txt");
            try (FileOutputStream y = new FileOutputStream(yazi)) {
                y.write(b);
            }
            Kitap kitap;
            try {
                kitap = Kitap.oku(yazi, kimlik);
            } catch (IOException h) {
                throw eksik();
            }
            if (kitap.zaman == null) throw eksik();
            ses = new File(sesKlasoru(c, m), kimlik + ".mp3");
            int mb = (int) (m >> 20), son = -1;
            b = new byte[1 << 16];
            try (FileOutputStream y = new FileOutputStream(ses)) {
                long yazilan = 0;
                for (int k; yazilan < m && (k = g.read(b, 0, (int) Math.min(b.length, m - yazilan))) > 0; ) {
                    y.write(b, 0, k);
                    yazilan += k;
                    int simdi = (int) (yazilan >> 20);
                    if (simdi != son && !ilerleme.sayfa(son = simdi, -mb)) return "";
                }
                if (yazilan < m) throw eksik();
            }
            Depo.ayar(c).edit().putString("ses_" + kimlik, ses.getPath()).apply();
            Depo.ekle(c, kitap);
            tamam = true;
            return kimlik;
        } catch (java.security.NoSuchAlgorithmException h) {
            throw new IOException(h);
        } finally {
            if (yazi != null) yazi.delete();
            if (!tamam && ses != null) ses.delete();
        }
    }

    private static Hata eksik() {
        return new Hata("Bu kitap dosyası eksik veya bozuk. Bilgisayardan yeniden gönderin.");
    }

    /** Telefonda yer yoksa hafıza kartı kullanılır. */
    private static File sesKlasoru(Context c, long boy) throws Hata {
        List<File> l = new ArrayList<>();
        l.add(c.getNoBackupFilesDir());
        for (File f : c.getExternalFilesDirs(null)) if (f != null) l.add(f);
        for (File f : l) {
            File k = new File(f, "ses");
            if ((k.isDirectory() || k.mkdirs()) && k.getUsableSpace() > boy + (50L << 20)) return k;
        }
        throw new Hata("Telefonda yer yok. Bu kitap için " + ((boy >> 20) + 50) + " MB boş yer gerekiyor.");
    }

    private static InputStream ac(Context c, Uri uri) throws IOException {
        InputStream g = c.getContentResolver().openInputStream(uri);
        if (g == null) throw new IOException("açılamadı");
        return g;
    }

    private static String ozet(byte[] o) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 16; i++) s.append(String.format("%02x", o[i]));
        return s.toString();
    }

    private static Kitap coz(Context c, String ad, File f, Ilerleme ilerleme) throws IOException, Hata {
        List<String> ham = new ArrayList<>();
        List<Metin.Baslik> yer = new ArrayList<>();
        PdfiumCore motor = new PdfiumCore(c, new Config());
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfDocument d = motor.newDocument(pfd)) {
            int n = d.getPageCount();
            for (int i = 0; i < n; i++) {
                if (!ilerleme.sayfa(i + 1, n)) return null;
                String s = null;
                try (PdfPage p = d.openPage(i)) {
                    if (p != null) try (PdfTextPage t = p.openTextPage()) {
                        int h = t.textPageCountChars();
                        s = h > 0 ? t.textPageGetText(0, h) : null;
                    }
                }
                ham.add(s == null ? "" : s);
            }
            List<PdfDocument.Bookmark> b = d.getTableOfContents();
            if (b.size() == 1 && !b.get(0).getChildren().isEmpty()) b = b.get(0).getChildren();
            for (PdfDocument.Bookmark x : b)
                if (x.getTitle() != null && !x.getTitle().trim().isEmpty() && x.getPageIdx() >= 0)
                    yer.add(new Metin.Baslik(x.getTitle().trim(), (int) x.getPageIdx()));
        }
        Kitap k = Metin.coz(ad, ham, yer);
        if (k == null)
            throw new Hata("Bu PDF'te okunacak yazı yok; sayfalar taranmış resim olabilir. "
                    + "Kitabı bilgisayardaki Sesli Kitap'ta açın, \"Telefona aktar\" ile kaydettiğiniz dosyayı buraya ekleyin.");
        return k;
    }

    private static boolean pdfMi(File f) throws IOException {
        byte[] b = new byte[1024];
        try (InputStream g = new java.io.FileInputStream(f)) {
            int n = Math.max(0, g.read(b));
            return new String(b, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1).contains("%PDF");
        }
    }

    private static String kopyala(Context c, Uri uri, File hedef) throws IOException {
        try (InputStream g = ac(c, uri);
             FileOutputStream y = new FileOutputStream(hedef)) {
            MessageDigest ozet = MessageDigest.getInstance("SHA-256");
            byte[] b = new byte[1 << 16];
            for (int n; (n = g.read(b)) > 0; ) {
                ozet.update(b, 0, n);
                y.write(b, 0, n);
            }
            return ozet(ozet.digest());
        } catch (java.security.NoSuchAlgorithmException h) {
            throw new IOException(h);
        }
    }

    private static String ad(Context c, Uri uri) {
        String s = null;
        try (Cursor i = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (i != null && i.moveToFirst()) s = i.getString(0);
        } catch (RuntimeException h) {
            // ad verilmiyorsa adresin sonu kullanılır
        }
        if (s == null) s = uri.getLastPathSegment();
        if (s == null || s.isEmpty()) s = "Kitap";
        return s.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf") ? s.substring(0, s.length() - 4) : s;
    }
}
