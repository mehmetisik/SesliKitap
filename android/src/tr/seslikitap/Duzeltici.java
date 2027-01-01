package tr.seslikitap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Kelime düzeltme kuralları; bilgisayardaki src/duzelt.py ile aynı davranır. */
final class Duzeltici {
    static final class Kural {
        String yanlis, dogru, kitap;    // kitap boşsa bütün kitaplarda
        boolean ekli;
    }

    private final List<Kural> kurallar = new ArrayList<>();
    private final Pattern desen;

    Duzeltici(List<Kural> hepsi, String kitap) {
        for (Kural k : hepsi)
            if (k.kitap.isEmpty() || k.kitap.equals(kitap)) kurallar.add(k);
        // Uzun olan önce: "New York" kuralı "New" kuralından önce denensin.
        Collections.sort(kurallar, (a, b) -> b.yanlis.length() - a.yanlis.length());
        StringBuilder s = new StringBuilder();
        for (Kural k : kurallar)
            s.append(s.length() > 0 ? "|" : "").append("((?<!\\w)").append(desen(k.yanlis))
                    .append(k.ekli ? ")" : "(?!\\w))");
        desen = kurallar.isEmpty() ? null : Pattern.compile(s.toString(), Metin.U);
    }

    static String desen(String s) {
        StringBuilder b = new StringBuilder();
        for (char h : s.trim().replaceAll("\\s+", " ").toCharArray()) {
            if (h == ' ') b.append("\\s+");
            else if (h == 'i' || h == 'İ') b.append("[iİ]");
            else if (h == 'ı' || h == 'I') b.append("[ıI]");
            else if (Character.isLetter(h))
                b.append('[').append(Character.toLowerCase(h)).append(Character.toUpperCase(h)).append(']');
            else if (Character.isDigit(h)) b.append(h);
            else b.append('\\').append(h);
        }
        return b.toString();
    }

    String metin(String s) {
        if (desen == null) return s;
        Matcher m = desen.matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String yeni = "";
            for (int i = 0; i < kurallar.size(); i++)
                if (m.group(i + 1) != null) yeni = kurallar.get(i).dogru;
            if (Character.isUpperCase(m.group().charAt(0)) && !yeni.isEmpty())
                yeni = (yeni.charAt(0) == 'i' ? "İ" : yeni.substring(0, 1).toUpperCase(Locale.ROOT)) + yeni.substring(1);
            m.appendReplacement(b, Matcher.quoteReplacement(yeni));
        }
        return m.appendTail(b).toString();
    }
}
