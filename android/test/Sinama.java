package tr.seslikitap;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Bilgisayarda çalışır: ham sayfaları okur, kitabı çözer, sonucu yazar (karsilastir.py kullanır). */
public final class Sinama {
    static void es(Object a, Object b) {
        if (!a.equals(b)) throw new AssertionError(a + " != " + b);
    }

    static Duzeltici.Kural k(String y, String d, boolean e, String kitap) {
        Duzeltici.Kural k = new Duzeltici.Kural();
        k.yanlis = y; k.dogru = d; k.ekli = e; k.kitap = kitap;
        return k;
    }

    public static void main(String[] a) throws Exception {
        List<Duzeltici.Kural> l = new ArrayList<>();
        l.add(k("Carnegie", "karnegi", false, "")); l.add(k("tanışma", "tartışma", true, "")); l.add(k("new", "niv", false, ""));
        l.add(k("New York", "nüyork", false, "")); l.add(k("ışık", "x", false, "")); l.add(k("İNEK", "inek", false, ""));
        l.add(k("C++", "si $1", false, "")); l.add(k("gece", "gündüz", false, "baska"));
        Duzeltici z = new Duzeltici(l, "bu");
        String[][] c = {{"Carnegie'nin", "Karnegi'nin"}, {"Carnegies", "Carnegies"}, {"Tanışmalarda", "Tartışmalarda"},
                {"new york new", "nüyork niv"}, {"IŞIK işik", "X işik"}, {"inek İnek", "inek İnek"}, {"C++ dili", "Si $1 dili"},
                {"gece", "gece"}};
        for (String[] x : c) es(z.metin(x[0]), x[1]);
        es(new Duzeltici(new ArrayList<>(), "").metin("a"), "a");

        for (int i = 0; i + 1 < a.length; i += 2) {
            String[] ham = new String(Files.readAllBytes(new File(a[i]).toPath()), StandardCharsets.UTF_8).split("\u0001", -1);
            List<String> sayfalar = new ArrayList<>();
            List<Metin.Baslik> yer = new ArrayList<>();
            for (String s : ham[0].split("\u0002", -1))
                if (!s.isEmpty()) yer.add(new Metin.Baslik(s.substring(s.indexOf('\t') + 1), Integer.parseInt(s.substring(0, s.indexOf('\t')))));
            for (int j = 1; j < ham.length; j++) sayfalar.add(ham[j]);
            long t = System.nanoTime();
            Kitap k = Metin.coz("ad\n", sayfalar, yer);
            System.out.println(new File(a[i]).getName() + " " + (System.nanoTime() - t) / 1000000 + " ms " + (k == null ? "YAZI YOK" : k.cumleler.length));
            File f = new File(a[i + 1]);
            if (k == null) { Files.write(f.toPath(), new byte[0]); continue; }
            k.yaz(f);
            Kitap o = Kitap.oku(f, "x");
            es(String.join("|", o.cumleler), String.join("|", k.cumleler));
            es(java.util.Arrays.toString(o.sayfa) + java.util.Arrays.toString(o.paragraf), java.util.Arrays.toString(k.sayfa) + java.util.Arrays.toString(k.paragraf));
            es(o.bolum(o.cumleler.length - 1), o.bolumAd.length - 1);
        }
        System.out.println("TAMAM");
    }
}
