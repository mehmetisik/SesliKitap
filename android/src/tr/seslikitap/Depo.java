package tr.seslikitap;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Kitap dosyaları, kalınan yerler ve ayarlar. */
final class Depo {
    /** Açık olan kitap; bellekte tek kitap durur. Yalnız ana iş parçacığı kullanır. */
    static Kitap kitap;
    static int yer;

    static final class Kayit {
        String kimlik, ad;
        int yer, toplam;
        long son;
        boolean bitti, sesli;
    }

    private Depo() { }

    static SharedPreferences ayar(Context c) {
        return c.getSharedPreferences("ayar", Context.MODE_PRIVATE);
    }

    static File dosya(Context c, String kimlik) {
        File k = new File(c.getFilesDir(), "kitap");
        k.mkdirs();
        return new File(k, kimlik + ".txt");
    }

    /** Hazır ses kaydı; kitapta yoksa null. Yedeklenmez: büyüktür. */
    static File ses(Context c, String kimlik) {
        String y = ayar(c).getString("ses_" + kimlik, "");
        return y.isEmpty() ? null : new File(y);
    }

    static boolean ac(Context c, String kimlik) {
        if (kitap != null && kitap.kimlik.equals(kimlik)) return true;
        try {
            Kitap k = Kitap.oku(dosya(c, kimlik), kimlik);
            if (k.cumleler.length == 0) return false;
            kitap = k;
            yer = Math.max(0, Math.min(ayar(c).getInt("yer_" + kimlik, 0), k.cumleler.length - 1));
            ayar(c).edit().putLong("son_" + kimlik, System.currentTimeMillis()).putString("acik", kimlik).apply();
            return true;
        } catch (IOException h) {
            return false;
        }
    }

    static void ekle(Context c, Kitap k) throws IOException {
        k.yaz(dosya(c, k.kimlik));
        ayar(c).edit().putString("ad_" + k.kimlik, k.ad).putInt("top_" + k.kimlik, k.cumleler.length).apply();
    }

    static void yeriYaz(Context c, boolean bitti) {
        if (kitap != null)
            ayar(c).edit().putInt("yer_" + kitap.kimlik, yer).putBoolean("bitti_" + kitap.kimlik, bitti).apply();
    }

    static List<Kayit> liste(Context c) {
        SharedPreferences a = ayar(c);
        List<Kayit> l = new ArrayList<>();
        for (String anahtar : a.getAll().keySet()) {
            if (!anahtar.startsWith("ad_")) continue;
            Kayit k = new Kayit();
            k.kimlik = anahtar.substring(3);
            k.ad = a.getString(anahtar, "");
            k.yer = a.getInt("yer_" + k.kimlik, 0);
            k.toplam = Math.max(1, a.getInt("top_" + k.kimlik, 1));
            k.son = a.getLong("son_" + k.kimlik, 0);
            k.bitti = a.getBoolean("bitti_" + k.kimlik, false);
            k.sesli = a.contains("ses_" + k.kimlik);
            l.add(k);
        }
        Collections.sort(l, (x, y) -> Long.compare(y.son, x.son));
        return l;
    }

    static void sil(Context c, String kimlik) {
        dosya(c, kimlik).delete();
        File s = ses(c, kimlik);
        if (s != null) s.delete();
        SharedPreferences.Editor e = ayar(c).edit();
        for (String on : new String[]{"ad_", "yer_", "top_", "son_", "bitti_", "ses_"}) e.remove(on + kimlik);
        e.apply();
        if (kitap != null && kitap.kimlik.equals(kimlik)) kitap = null;
    }

    static List<Duzeltici.Kural> kurallar(Context c) {
        List<Duzeltici.Kural> l = new ArrayList<>();
        try {
            JSONArray d = new JSONArray(ayar(c).getString("duzeltmeler", "[]"));
            for (int i = 0; i < d.length(); i++) {
                JSONObject o = d.getJSONObject(i);
                Duzeltici.Kural k = new Duzeltici.Kural();
                k.yanlis = o.getString("yanlis");
                k.dogru = o.getString("dogru");
                k.kitap = o.optString("kitap", "");
                k.ekli = o.optBoolean("ekli");
                l.add(k);
            }
        } catch (JSONException h) {
            l.clear();
        }
        return l;
    }

    static void kurallariYaz(Context c, List<Duzeltici.Kural> l) {
        JSONArray d = new JSONArray();
        try {
            for (Duzeltici.Kural k : l)
                d.put(new JSONObject().put("yanlis", k.yanlis).put("dogru", k.dogru).put("kitap", k.kitap).put("ekli", k.ekli));
        } catch (JSONException h) {
            return;
        }
        ayar(c).edit().putString("duzeltmeler", d.toString()).apply();
    }
}
