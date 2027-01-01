package tr.seslikitap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** PDF sayfalarının ham yazısını cümlelere ve bölümlere ayırır. Bilgisayardaki src/metin.py'nin karşılığıdır;
 *  Android sınıfı kullanmaz, böylece bilgisayarda sınanabilir. */
final class Metin {
    static final int CUMLE_EN_COK = 1200;
    static final int U = unicode();

    /** Android'de \\w, \\d zaten bütün dilleri kapsar ve bu bayrak hata verebilir; bilgisayarda ise gerekir. */
    private static int unicode() {
        try {
            Pattern.compile("a", Pattern.UNICODE_CHARACTER_CLASS);
            return Pattern.UNICODE_CHARACTER_CLASS;
        } catch (IllegalArgumentException h) {
            return 0;
        }
    }

    private static final Pattern BITIS = Pattern.compile("[.!?…:][\"”’'»)\\]]*$");
    private static final Pattern ICINDEKILER = Pattern.compile("^(.*?)\\s*(?:\\.\\s?){4,}\\s*(\\d{1,4})\\s*$", U);
    private static final Pattern NO_BASTA = Pattern.compile("^\\W*(\\d{1,4})\\b", U);
    private static final Pattern NO_SONDA = Pattern.compile("(\\d{1,4})\\W*$", U);
    private static final Pattern NUMARALI = Pattern.compile("^\\d+\\s*\\..*", U);
    private static final Pattern CUMLE_SONU = Pattern.compile(
            "[.!?…]+[\"”’'»)\\]]*\\s+(?=[\"“‘'«(\\[\\-–—•]*\\s*[^\\W_])", U);
    private static final Pattern SAYI = Pattern.compile("\\d+", U);
    private static final Pattern ILK_HARF = Pattern.compile("^\\W*(\\w)", U);
    private static final Pattern SON_KELIME = Pattern.compile("([^\\W_]+)$", U);
    private static final Set<String> KISALTMA = new HashSet<>(Arrays.asList(
            "dr", "mr", "mrs", "ms", "mc", "st", "prof", "doç", "av", "sn", "vb", "vs", "bkz", "yy", "no", "cad", "sok",
            "mah", "apt", "op", "müh", "alb", "gen", "org", "jr", "hz", "çev", "ör", "s", "c"));

    static final class Baslik {
        final String ad;
        final int sayfa;

        Baslik(String ad, int sayfa) {
            this.ad = ad;
            this.sayfa = sayfa;
        }
    }

    private Metin() { }

    static Kitap coz(String ad, List<String> ham, List<Baslik> yerImleri) {
        int toplam = ham.size();
        List<List<String>> sayfalar = new ArrayList<>();
        for (int i = 0; i < toplam; i++) {
            sayfalar.add(satirlar(ham.get(i)));
            ham.set(i, null);       // büyük kitapta bellek boşalsın
        }
        TreeMap<Integer, Integer> numaralar = new TreeMap<>();
        basliklariAyikla(sayfalar, numaralar);
        List<Baslik> girdiler = icindekilerAyikla(sayfalar);

        Kitap k = new Kitap();
        k.ad = ad;
        k.sayfaSayisi = toplam;
        cumlelereAyir(sayfalar, k);
        long harf = 0;
        for (String c : k.cumleler) harf += c.length();
        if (harf < 20L * Math.max(1, Math.min(toplam, 10))) return null;

        List<Baslik> adaylar = yerImleri;
        if (girdiler.size() > yerImleri.size()) {
            adaylar = new ArrayList<>();
            for (Baslik g : girdiler) adaylar.add(new Baslik(g.ad, basilidanSayfa(g.sayfa, numaralar, toplam)));
        }
        bolumleriBul(k, adaylar, toplam);
        return k;
    }

    static List<String> satirlar(String ham) {
        List<String> sonuc = new ArrayList<>();
        for (String s : ham.split("[\\r\\n]+")) {
            int a = 0, b = s.length();
            while (a < b && bosluk(s.charAt(a))) a++;
            while (b > a && bosluk(s.charAt(b - 1))) b--;
            if (b > a) sonuc.add(s.substring(a, b));
        }
        return sonuc;
    }

    static boolean bosluk(char h) {
        return Character.isWhitespace(h) || Character.isSpaceChar(h) || h == '\u0085';
    }

    static String harfler(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) b.append(s.charAt(i));
        return b.toString();
    }

    static String kucuk(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    /** Karşılaştırma için: yalnız harfler, büyük/küçük ve İ/I/ı farkı olmadan. */
    static String yalin(String s) {
        return kucuk(harfler(s).replace('İ', 'i').replace('I', 'i')).replace('ı', 'i');
    }

    // Map.merge, putIfAbsent, List.sort gibi yöntemler Android 6'da yoktur.
    private static int say(Map<String, Integer> m, String s) {
        Integer n = m.get(s);
        return n == null ? 0 : n;
    }

    private static <V> void yoksaKoy(Map<Integer, V> m, int k, V v) {
        if (!m.containsKey(k)) m.put(k, v);
    }

    private static int basiliNo(String s) {
        Matcher m = NO_BASTA.matcher(s);
        if (m.find()) return Integer.parseInt(m.group(1));
        m = NO_SONDA.matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    private static void basliklariAyikla(List<List<String>> sayfalar, Map<Integer, Integer> numaralar) {
        Map<String, Integer> sayac = new HashMap<>();
        for (List<String> sat : sayfalar) {
            if (sat.isEmpty()) continue;
            for (int uc = 0; uc < Math.min(2, sat.size()); uc++) {
                String h = kucuk(harfler(sat.get(uc == 0 ? 0 : sat.size() - 1)));
                if (!h.isEmpty()) sayac.put(h, say(sayac, h) + 1);
            }
        }
        List<String> sik = new ArrayList<>();
        for (Map.Entry<String, Integer> e : sayac.entrySet())
            if (e.getValue() >= 3 && e.getKey().length() > 4) sik.add(e.getKey());

        for (int no = 0; no < sayfalar.size(); no++) {
            List<String> sat = sayfalar.get(no);
            for (int uc = 0; uc < 2 && !sat.isEmpty(); uc++) {
                int yer = uc == 0 ? 0 : sat.size() - 1;
                String s = sat.get(yer), h = harfler(s), hk = kucuk(h);
                int basili = basiliNo(s), buyukSay = 0;
                for (int i = 0; i < h.length(); i++) if (Character.isUpperCase(h.charAt(i))) buyukSay++;
                boolean yalnizNo = h.isEmpty() && basili >= 0 && s.length() < 12;
                boolean buyuk = h.length() > 4 && buyukSay >= h.length() * .85 && basili >= 0 && sat.size() > 3;
                // Taramadan gelen PDF'lerde başlık her sayfada biraz farklı bozulur.
                if (!buyuk && basili >= 0 && h.length() > 8 && s.length() < 120)
                    for (String x : sik)
                        if (Math.abs(x.length() - h.length()) < 8 && benzerlik(x, hk) > .8) {
                            buyuk = true;
                            break;
                        }
                boolean tekrar = !h.isEmpty() && say(sayac, hk) >= 3 && s.length() < 120;
                if (yalnizNo || buyuk || tekrar) {
                    if (basili >= 0) yoksaKoy(numaralar, no, basili);
                    sat.remove(yer);
                }
            }
        }
    }

    /** difflib.SequenceMatcher(None, a, b).ratio() */
    static double benzerlik(String a, String b) {
        int n = a.length() + b.length();
        return n == 0 ? 1 : 2.0 * ortak(a, 0, a.length(), b, 0, b.length()) / n;
    }

    private static int ortak(String a, int a1, int a2, String b, int b1, int b2) {
        int en = 0, ea = a1, eb = b1;
        int[] once = new int[b2 - b1 + 1];
        for (int i = a1; i < a2; i++) {
            int[] simdi = new int[b2 - b1 + 1];
            for (int j = b1; j < b2; j++)
                if (a.charAt(i) == b.charAt(j)) {
                    int u = simdi[j - b1 + 1] = once[j - b1] + 1;
                    if (u > en) {
                        en = u;
                        ea = i - u + 1;
                        eb = j - u + 1;
                    }
                }
            once = simdi;
        }
        return en == 0 ? 0 : en + ortak(a, a1, ea, b, b1, eb) + ortak(a, ea + en, a2, b, eb + en, b2);
    }

    private static List<Baslik> icindekilerAyikla(List<List<String>> sayfalar) {
        List<Baslik> girdiler = new ArrayList<>();
        for (List<String> sat : sayfalar) {
            List<Matcher> eslesen = new ArrayList<>();
            int say = 0;
            for (String s : sat) {
                // Pahalı deseni yalnız noktalı satırlarda dene.
                Matcher m = s.contains("..") || s.contains(". .") ? ICINDEKILER.matcher(s) : null;
                if (m != null && !m.find()) m = null;
                if (m != null) say++;
                eslesen.add(m);
            }
            if (say < 3) continue;
            String bekleyen = "";
            for (int i = 0; i < sat.size(); i++) {
                String s = sat.get(i);
                Matcher m = eslesen.get(i);
                if (m != null) {
                    String ad = m.group(1).trim();
                    if (!bekleyen.isEmpty() && !NUMARALI.matcher(ad).matches()) ad = bekleyen + " " + ad;
                    if (!ad.isEmpty())
                        girdiler.add(new Baslik(ad.replaceFirst("^(\\d+\\.)(?=\\S)", "$1 "), Integer.parseInt(m.group(2))));
                    bekleyen = "";
                } else if (NUMARALI.matcher(s).matches()) bekleyen = s;
                else if (!bekleyen.isEmpty()) bekleyen += " " + s;
            }
            sat.clear();
        }
        return girdiler;
    }

    private static void cumlelereAyir(List<List<String>> sayfalar, Kitap k) {
        StringBuilder b = new StringBuilder();
        // Her satırın metindeki başlangıcı ve sayfası; harf başına sayfa tutmak bellek harcar.
        List<int[]> satirYeri = new ArrayList<>();
        TreeSet<Integer> paragraflar = new TreeSet<>();
        paragraflar.add(0);
        String onceki = null;
        boolean oncekiKisa = false;
        for (int no = 0; no < sayfalar.size(); no++) {
            List<String> sat = sayfalar.get(no);
            if (sat.isEmpty()) continue;
            int[] boylar = new int[sat.size()];
            for (int i = 0; i < boylar.length; i++) boylar[i] = sat.get(i).length();
            Arrays.sort(boylar);
            int genis = boylar[(int) (boylar.length * .75)];
            for (String s : sat) {
                char ilk = s.charAt(0);
                if (onceki != null) {
                    char son = onceki.charAt(onceki.length() - 1);
                    boolean kucuk = Character.isLowerCase(ilk);
                    if (son == '\ufffe' || son == '\u00ad' || ((son == '-' || son == '‐') && onceki.length() > 1
                            && Character.isLetter(onceki.charAt(onceki.length() - 2)) && kucuk)) {
                        b.setLength(b.length() - 1);
                    } else {
                        boolean bitti = BITIS.matcher(onceki).find();
                        boolean yeni = !kucuk && ((bitti && (oncekiKisa || "-–—•".indexOf(ilk) >= 0))
                                || (!bitti && oncekiKisa && son != ',' && son != ';'
                                && (s.length() >= genis * .8 || Character.isDigit(ilk))));
                        b.append(' ');
                        if (yeni) paragraflar.add(b.length());
                    }
                }
                satirYeri.add(new int[]{b.length(), no});
                for (int i = 0; i < s.length(); i++) {
                    char h = s.charAt(i);
                    if ((h == '\ufffe' || h == '\u00ad') && i < s.length() - 1) continue;
                    b.append(bosluk(h) ? ' ' : h);
                }
                onceki = s;
                oncekiKisa = s.length() < genis * .8;
            }
        }
        if (b.length() > 0 && (b.charAt(b.length() - 1) == '\ufffe' || b.charAt(b.length() - 1) == '\u00ad'))
            b.setLength(b.length() - 1);
        String metin = b.toString();

        TreeSet<Integer> kesikler = new TreeSet<>(paragraflar);
        Matcher m = CUMLE_SONU.matcher(metin);
        while (m.find()) {
            Matcher x = ILK_HARF.matcher(metin.substring(m.end(), Math.min(metin.length(), m.end() + 8)));
            if (x.find() && Character.isLowerCase(x.group(1).charAt(0))) continue;
            if (m.group().trim().equals(".")) {
                x = SON_KELIME.matcher(metin.substring(Math.max(0, m.start() - 20), m.start()));
                String w = x.find() ? x.group(1) : "";
                if (KISALTMA.contains(kucuk(w)) || (w.length() == 1 && Character.isLetter(w.charAt(0)))
                        || (!w.isEmpty() && w.length() < 3 && SAYI.matcher(w).matches())) continue;
            }
            kesikler.add(m.end());
        }
        kesikler.add(metin.length());

        List<String> cumleler = new ArrayList<>();
        List<Integer> sayfa = new ArrayList<>();
        List<Boolean> paragraf = new ArrayList<>();
        int a = -1, satir = 0;
        for (int son : kesikler) {
            if (a >= 0) {
                boolean p = paragraflar.contains(a);
                while (a < son) {
                    int c = son;
                    if (c - a > CUMLE_EN_COK) {
                        c = metin.lastIndexOf(' ', a + CUMLE_EN_COK - 1) + 1;
                        if (c <= a) c = a + CUMLE_EN_COK;
                    }
                    String duz = duzle(metin, a, c);
                    if (duz != null) {
                        while (satir + 1 < satirYeri.size() && satirYeri.get(satir + 1)[0] <= a) satir++;
                        cumleler.add(duz);
                        sayfa.add(satirYeri.get(satir)[1]);
                        paragraf.add(p);
                        p = false;
                    }
                    a = c;
                }
            }
            a = son;
        }
        int n = cumleler.size();
        k.cumleler = cumleler.toArray(new String[0]);
        k.sayfa = new int[n];
        k.paragraf = new boolean[n];
        for (int i = 0; i < n; i++) {
            k.sayfa[i] = sayfa.get(i);
            k.paragraf[i] = paragraf.get(i);
        }
    }

    /** Boşlukları teke indirir; okunacak harf yoksa null. */
    private static String duzle(String s, int a, int b) {
        StringBuilder y = new StringBuilder(b - a);
        boolean var = false;
        for (int i = a; i < b; i++) {
            char h = s.charAt(i);
            if (h == ' ') {
                if (y.length() > 0 && y.charAt(y.length() - 1) != ' ') y.append(' ');
            } else {
                y.append(h);
                var |= Character.isLetterOrDigit(h);
            }
        }
        while (y.length() > 0 && y.charAt(y.length() - 1) == ' ') y.setLength(y.length() - 1);
        return var ? y.toString() : null;
    }

    /** Kitapta basılı numarayı PDF sayfasına çevirir (kapak, eksik sayfa olabilir). */
    private static int basilidanSayfa(int hedef, TreeMap<Integer, Integer> numaralar, int toplam) {
        Integer onceki = null;
        for (Map.Entry<Integer, Integer> e : numaralar.entrySet()) {
            int sayfa = e.getKey(), n = e.getValue();
            if (n == hedef) return sayfa;
            if (n > hedef) return Math.max(sayfa - (n - hedef), onceki == null ? 0 : onceki + 1);
            onceki = sayfa;
        }
        if (onceki == null) return Math.max(0, Math.min(hedef - 1, toplam - 1));
        return Math.min(onceki + hedef - numaralar.get(onceki), toplam - 1);
    }

    private static void bolumleriBul(Kitap k, List<Baslik> adaylar, int toplam) {
        int n = k.cumleler.length;
        TreeMap<Integer, Integer> ilk = new TreeMap<>();    // sayfa -> ilk cümle
        for (int i = 0; i < n; i++) yoksaKoy(ilk, k.sayfa[i], i);
        TreeMap<Integer, String> baslar = new TreeMap<>();
        for (Baslik a : adaylar) {
            String aranan = yalin(a.ad);
            aranan = aranan.substring(0, Math.min(14, aranan.length()));
            int yer = -1;
            for (int s : new int[]{a.sayfa, a.sayfa + 1, a.sayfa - 1}) {
                Integer i = aranan.length() < 5 ? null : ilk.get(s);
                for (int j = i == null ? n : i; j < n && k.sayfa[j] == s && yer < 0; j++) {
                    String c = k.cumleler[j];
                    if (yalin(c.substring(0, Math.min(40, c.length()))).startsWith(aranan)) yer = j;
                }
                if (yer >= 0) break;
            }
            if (yer < 0) {
                Map.Entry<Integer, Integer> e = ilk.ceilingEntry(a.sayfa);
                if (e != null) yer = e.getValue();
            }
            if (yer >= 0) yoksaKoy(baslar, yer, a.ad);
        }
        if (baslar.size() >= 2) {
            yoksaKoy(baslar, 0, "Giriş");
        } else {
            baslar.clear();
            int onceki = -1;
            for (int i = 0; i < n; i++) {
                int grup = k.sayfa[i] / 20;
                if (grup != onceki)
                    baslar.put(i, "Sayfa " + (grup * 20 + 1) + "–" + Math.min(toplam, grup * 20 + 20));
                onceki = grup;
            }
        }
        k.bolumAd = baslar.values().toArray(new String[0]);
        k.bolumIlk = new int[k.bolumAd.length];
        int i = 0;
        for (int b : baslar.keySet()) k.bolumIlk[i++] = b;
    }
}
