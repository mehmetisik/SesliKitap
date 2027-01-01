package tr.seslikitap;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

/** Okunmaya hazır kitap. PDF bir kez çözülür, sonra yalnız bu küçük metin dosyası kullanılır. */
final class Kitap {
    private static final String IMZA = "SESLIKITAP1";

    String kimlik, ad;
    int sayfaSayisi;
    String[] cumleler, bolumAd;
    int[] sayfa, bolumIlk;
    boolean[] paragraf;
    /** Hazır ses kaydında her cümlenin başladığı an (ms); kayıt yoksa null ve telefon kendi sesiyle okur. */
    int[] zaman;

    int bolum(int cumle) {
        int b = 0;
        while (b + 1 < bolumIlk.length && bolumIlk[b + 1] <= cumle) b++;
        return b;
    }

    /** Bölümün son cümlesinden bir sonrası. */
    int bolumSonu(int cumle) {
        int b = bolum(cumle);
        return b + 1 < bolumIlk.length ? bolumIlk[b + 1] : cumleler.length;
    }

    /** Kaydın verilen anında okunan cümle. */
    int andaki(int ms) {
        int a = 0, b = zaman.length - 1;
        while (a < b) {
            int o = (a + b + 1) >>> 1;
            if (zaman[o] <= ms) a = o;
            else b = o - 1;
        }
        return a;
    }

    private static String tekSatir(String s) {
        return s.replaceAll("[\\t\\r\\n]+", " ");
    }

    /** Dosya dışarıdan gelebilir; bozuksa okurken değil, eklerken anlaşılsın. */
    private void denetle() throws IOException {
        boolean iyi = cumleler.length > 0 && bolumIlk.length > 0 && bolumIlk[0] == 0 && !ad.isEmpty();
        for (int i = 1; i < bolumIlk.length; i++) iyi &= bolumIlk[i] > bolumIlk[i - 1];
        iyi = iyi && bolumIlk[bolumIlk.length - 1] < cumleler.length;
        for (int i = 0; i < cumleler.length; i++) iyi &= !cumleler[i].isEmpty() && cumleler[i].length() < 4000;
        if (zaman != null) for (int i = 0; i < zaman.length; i++) iyi &= zaman[i] >= (i == 0 ? 0 : zaman[i - 1]);
        if (!iyi) throw new IOException("bozuk kitap dosyası");
    }

    /** Kayıt sayısı dosyadan uzun olamaz; bozuk sayı belleği doldurmasın. */
    private static int sayi(String s, File f) throws IOException {
        int n = Integer.parseInt(s);
        if (n < 0 || n > f.length()) throw new IOException("bozuk kitap dosyası");
        return n;
    }

    static boolean kitapMi(File f) throws IOException {
        byte[] b = new byte[IMZA.length() + 1];
        try (FileInputStream g = new FileInputStream(f)) {
            int n = 0;
            for (int i; n < b.length && (i = g.read(b, n, b.length - n)) > 0; ) n += i;
        }
        return new String(b, StandardCharsets.UTF_8).equals(IMZA + "\n");
    }

    void yaz(File f) throws IOException {
        File gecici = new File(f.getPath() + ".yeni");
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(gecici), StandardCharsets.UTF_8))) {
            w.write(IMZA + "\n" + tekSatir(ad) + "\n" + sayfaSayisi + "\n" + bolumAd.length + "\n");
            for (int i = 0; i < bolumAd.length; i++) w.write(bolumIlk[i] + "\t" + tekSatir(bolumAd[i]) + "\n");
            w.write(cumleler.length + "\n");
            for (int i = 0; i < cumleler.length; i++)
                w.write((paragraf[i] ? "+" : "") + sayfa[i] + "\t" + tekSatir(cumleler[i]) + "\n");
            if (zaman != null) {
                w.write("SES\n");
                for (int z : zaman) w.write(z + "\n");
            }
        }
        if (!gecici.renameTo(f)) {
            f.delete();
            if (!gecici.renameTo(f)) throw new IOException("kitap kaydedilemedi");
        }
    }

    static Kitap oku(File f, String kimlik) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8))) {
            if (!IMZA.equals(r.readLine())) throw new IOException("tanınmayan dosya");
            Kitap k = new Kitap();
            k.kimlik = kimlik;
            k.ad = r.readLine();
            k.sayfaSayisi = Integer.parseInt(r.readLine());
            int n = sayi(r.readLine(), f);
            k.bolumAd = new String[n];
            k.bolumIlk = new int[n];
            for (int i = 0; i < n; i++) {
                String s = r.readLine();
                int t = s.indexOf('\t');
                k.bolumIlk[i] = Integer.parseInt(s.substring(0, t));
                k.bolumAd[i] = s.substring(t + 1);
            }
            n = sayi(r.readLine(), f);
            k.cumleler = new String[n];
            k.sayfa = new int[n];
            k.paragraf = new boolean[n];
            for (int i = 0; i < n; i++) {
                String s = r.readLine();
                int t = s.indexOf('\t');
                k.paragraf[i] = s.charAt(0) == '+';
                k.sayfa[i] = Integer.parseInt(s.substring(k.paragraf[i] ? 1 : 0, t));
                k.cumleler[i] = s.substring(t + 1);
            }
            if ("SES".equals(r.readLine())) {
                k.zaman = new int[n];
                for (int i = 0; i < n; i++) k.zaman[i] = Integer.parseInt(r.readLine());
            }
            k.denetle();
            return k;
        } catch (NumberFormatException | NullPointerException | IndexOutOfBoundsException h) {
            throw new IOException("bozuk kitap dosyası", h);
        }
    }
}
