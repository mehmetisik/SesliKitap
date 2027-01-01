package tr.seslikitap;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** Kitaplık ve okuma ekranı. Görünmezken hiçbir iş yapmaz; okuma {@link Okuyucu} servisindedir. */
public final class AnaEkran extends Activity implements Okuyucu.Dinleyici {
    private static final int ZEMIN = 0xFF14161A, YUZEY = 0xFF25282D, VURGU = 0xFFFFB454, YAZI = 0xFFE8EAED,
            SOLUK = 0xFFA3A8B0, OKUNAN = 0xFF4A3C26;
    private static final int PDF_SEC = 1;

    private LinearLayout kok;               // ekle() buraya koyar
    private boolean buyuk;                  // okuyucu ekranı: iri yazı ve düğmeler, tam ekran
    private ListView liste;                 // okuma ekranındaki cümleler; kitaplıkta null
    private BaseAdapter cumleler;
    private TextView durum;
    private Button oynat, hiz, uyku;
    private int cizilen = -1;
    private String mesaj = "";
    private volatile int aktarma;           // artınca süren aktarma durur
    private boolean aktariliyor;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String acik = Depo.ayar(this).getString("acik", "");
        if (b != null && b.getBoolean("okuma") && !acik.isEmpty() && Depo.ac(this, acik)) okumaEkrani();
        else if (Okuyucu.o != null && Depo.kitap != null) okumaEkrani();
        // Telefon yalnız kitap okuyucuysa son kitap doğrudan gelir; okuma kendiliğinden başlamaz.
        else if (b == null && Depo.ayar(this).getBoolean("buyuk", false) && !acik.isEmpty() && Depo.ac(this, acik)) okumaEkrani();
        else kitaplik();
        if (b == null) gelen(getIntent());
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putBoolean("okuma", liste != null);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        gelen(i);
    }

    private void gelen(Intent i) {
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) aktar(i.getData());
    }

    @Override
    protected void onStart() {
        super.onStart();
        Okuyucu.ekran = this;
        if (Okuyucu.o != null) Okuyucu.o.esitle();
        if (liste != null) {
            degisti(null);
            yerineKaydir();
        }
    }

    @Override
    protected void onStop() {
        Okuyucu.ekran = null;               // ekran kapalıyken arayüz güncellenmez
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        aktarma++;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (aktariliyor) {
            aktarma++;
            aktariliyor = false;
            kitaplik();
        } else if (liste != null) kitaplik();
        else super.onBackPressed();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (liste != null && buyuk) okumaEkrani();      // düğmeler yan çevrilince sağa geçer
    }

    @Override
    public void onWindowFocusChanged(boolean var) {
        super.onWindowFocusChanged(var);
        if (var) tamEkran();                // kutu kapanınca çubuklar geri gelmesin
    }

    @SuppressWarnings("deprecation")
    private void tamEkran() {
        getWindow().getDecorView().setSystemUiVisibility(liste == null || !buyuk ? 0
                : View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    private void acikTut(boolean tut) {
        if (tut) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    // ---- küçük yapı taşları
    private int dp(float x) {
        return Math.round(x * getResources().getDisplayMetrics().density);
    }

    private TextView yazi(String s, float boy, int renk) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(boy);
        t.setTextColor(renk);
        return t;
    }

    private Button dugme(String s, boolean asil, Runnable is) {
        Button d = new Button(this);
        d.setText(s);
        d.setAllCaps(false);
        d.setTextSize(15);
        d.setTextColor(asil ? 0xFF1B1D21 : YAZI);
        d.setMinWidth(0);
        d.setMinimumWidth(0);
        d.setMinHeight(dp(48));
        d.setMinimumHeight(dp(48));
        d.setPadding(dp(14), 0, dp(14), 0);
        d.setStateListAnimator(null);
        GradientDrawable z = new GradientDrawable();
        z.setColor(asil ? VURGU : YUZEY);
        z.setCornerRadius(dp(10));
        d.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), z, null));
        d.setOnClickListener(v -> is.run());
        return d;
    }

    private LinearLayout satir(int bosluk, View... g) {
        LinearLayout s = new LinearLayout(this);
        s.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < g.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) p.setMarginStart(dp(bosluk));
            s.addView(g[i], p);
        }
        return s;
    }

    private void yeniEkran() {
        kok = new LinearLayout(this);
        kok.setOrientation(LinearLayout.VERTICAL);
        kok.setBackgroundColor(ZEMIN);
        kok.setPadding(dp(14), dp(10), dp(14), dp(10));
        kok.setFitsSystemWindows(false);
        liste = null;
        cumleler = null;
        durum = null;
        cizilen = -1;
        acikTut(false);
        setContentView(kok);
    }

    private void ekle(View v, int ust, float agirlik) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                agirlik > 0 ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT, agirlik);
        p.topMargin = dp(ust);
        kok.addView(v, p);
    }

    private AlertDialog.Builder kutu(String baslik) {
        return new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(baslik);
    }

    // ---- kitaplık
    private void kitaplik() {
        yeniEkran();
        tamEkran();
        TextView b = yazi("Sesli Kitap", 22, YAZI);
        ekle(b, 4, 0);
        List<Depo.Kayit> l = Depo.liste(this);
        ListView v = new ListView(this);
        v.setDivider(null);
        v.setDividerHeight(dp(8));
        v.setSelector(android.R.color.transparent);
        v.setAdapter(new BaseAdapter() {
            @Override
            public int getCount() {
                return l.size();
            }

            @Override
            public Object getItem(int i) {
                return l.get(i);
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public View getView(int i, View eski, ViewGroup ust) {
                LinearLayout s = (LinearLayout) eski;
                if (s == null) {
                    s = new LinearLayout(AnaEkran.this);
                    s.setOrientation(LinearLayout.VERTICAL);
                    s.setPadding(dp(14), dp(12), dp(14), dp(12));
                    GradientDrawable z = new GradientDrawable();
                    z.setColor(YUZEY);
                    z.setCornerRadius(dp(10));
                    s.setBackground(z);
                    s.addView(yazi("", 17, YAZI));
                    s.addView(yazi("", 14, SOLUK));
                }
                Depo.Kayit k = l.get(i);
                ((TextView) s.getChildAt(0)).setText(k.ad);
                ((TextView) s.getChildAt(1)).setText((k.bitti ? "Bitti"
                        : "%" + (100L * k.yer / k.toplam) + " dinlendi") + (k.sesli ? " · doğal ses kaydı" : ""));
                return s;
            }
        });
        v.setOnItemClickListener((a, w, i, no) -> ac(l.get(i).kimlik));
        v.setOnItemLongClickListener((a, w, i, no) -> {
            Depo.Kayit k = l.get(i);
            if (Okuyucu.o != null && Okuyucu.o.okuyor && Depo.kitap != null && Depo.kitap.kimlik.equals(k.kimlik)) {
                kutu(k.ad).setMessage("Bu kitap şu an okunuyor. Kaldırmak için önce duraklatın.")
                        .setPositiveButton("Tamam", null).show();
                return true;
            }
            kutu("Kitap kaldırılsın mı?").setMessage(k.ad + "\n\nKaldığınız yer "
                    + (k.sesli ? "ve telefondaki ses kaydı silinir." : "silinir. PDF dosyanıza dokunulmaz."))
                    .setNegativeButton("Vazgeç", null)
                    .setPositiveButton("Kaldır", (d, n) -> {
                        Depo.sil(this, k.kimlik);
                        kitaplik();
                    }).show();
            return true;
        });
        if (l.isEmpty()) {
            TextView t = yazi("Henüz kitap yok. Telefonunuzdaki bir PDF'i veya bilgisayardan aktardığınız kitabı ekleyin.", 16, SOLUK);
            t.setGravity(Gravity.CENTER);
            ekle(t, 12, 1);
        } else ekle(v, 12, 1);
        durum = yazi(l.isEmpty() ? "" : "Kaldırmak için kitaba basılı tutun.", 13, SOLUK);
        ekle(durum, 8, 0);
        ekle(dugme("Kitap ekle", true, this::pdfSec), 8, 0);
    }

    private void pdfSec() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"), PDF_SEC);       // .skitap için telefonların bildiği bir tür yok
        } catch (android.content.ActivityNotFoundException h) {
            durum.setText("Telefonda dosya seçici bulunamadı.");
        }
    }

    @Override
    protected void onActivityResult(int istek, int sonuc, Intent i) {
        if (istek == PDF_SEC && sonuc == RESULT_OK && i != null && i.getData() != null) aktar(i.getData());
    }

    private void aktar(Uri uri) {
        int no = ++aktarma;
        aktariliyor = true;
        yeniEkran();
        TextView t = yazi("Kitap hazırlanıyor…", 18, YAZI);
        t.setGravity(Gravity.CENTER);
        ekle(t, 0, 1);
        ekle(dugme("Vazgeç", false, this::onBackPressed), 8, 0);
        android.content.Context c = getApplicationContext();
        Thread is = new Thread(() -> {
            String kimlik = null, hata = null;
            try {
                kimlik = Aktarici.aktar(c, uri, (i, n) -> {
                    if (n < 0 ? i % 5 == 0 : i % 20 == 0) runOnUiThread(() -> t.setText(n < 0
                            ? "Kitap ve ses kaydı kopyalanıyor…\n" + i + " / " + -n + " MB"
                            : "Kitap hazırlanıyor…\n" + i + " / " + n + " sayfa"));
                    return aktarma == no;
                });
            } catch (Aktarici.Hata h) {
                hata = h.getMessage();
            } catch (RuntimeException | LinkageError h) {
                // Beklenmeyen hata: sebebi görünsün ki düzeltilebilsin.
                Throwable s = h;
                while (s.getCause() != null) s = s.getCause();
                hata = "Bu PDF açılamadı.\n\nAyrıntı: " + s.getClass().getSimpleName() + ": " + s.getMessage();
            }
            String k = kimlik, m = hata;
            runOnUiThread(() -> {
                if (aktarma != no || isDestroyed()) return;
                aktariliyor = false;
                if (k != null) ac(k);
                else {
                    kitaplik();
                    if (m != null) kutu("Kitap eklenemedi").setMessage(m).setPositiveButton("Tamam", null).show();
                }
            });
        }, "aktar");
        is.setPriority(Thread.NORM_PRIORITY - 1);
        is.start();
    }

    private void ac(String kimlik) {
        boolean ayni = Depo.kitap != null && Depo.kitap.kimlik.equals(kimlik);
        if (!ayni && Okuyucu.o != null) Okuyucu.o.duraklat(null);
        if (!Depo.ac(this, kimlik)) {
            kutu("Kitap açılamadı").setMessage("Kitabı kaldırıp yeniden ekleyin.")
                    .setPositiveButton("Tamam", null).show();
            return;
        }
        if (!ayni && Okuyucu.o != null) Okuyucu.o.ayarla();
        mesaj = "";
        okumaEkrani();
    }

    // ---- okuma ekranı
    private void okumaEkrani() {
        Kitap k = Depo.kitap;
        buyuk = Depo.ayar(this).getBoolean("buyuk", false);
        boolean yan = buyuk && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        yeniEkran();
        LinearLayout sag = kok;
        if (buyuk) kok.setBackgroundColor(Color.BLACK);
        if (yan) {
            LinearLayout ana = kok, sol = new LinearLayout(this);
            sag = new LinearLayout(this);
            ana.setOrientation(LinearLayout.HORIZONTAL);
            for (LinearLayout s : new LinearLayout[]{sol, sag}) {
                s.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, s == sol ? 3 : 2);
                if (s == sag) p.setMarginStart(dp(12));
                ana.addView(s, p);
            }
            kok = sol;
        }
        TextView ad = yazi(k.ad, 17, YAZI);
        ad.setSingleLine(true);
        ad.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout ust = new LinearLayout(this);
        ust.setGravity(Gravity.CENTER_VERTICAL);
        ust.addView(dugme("‹ Kitaplar", false, this::kitaplik));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.setMarginStart(dp(12));
        ust.addView(ad, p);
        ekle(ust, 0, 0);

        liste = new ListView(this);
        liste.setDivider(null);
        liste.setSelector(android.R.color.transparent);
        liste.setFastScrollEnabled(!buyuk);
        int boy = Depo.ayar(this).getInt(buyuk ? "boyBuyuk" : "boy", buyuk ? 30 : 18);
        cumleler = new BaseAdapter() {
            @Override
            public int getCount() {
                return k.cumleler.length;
            }

            @Override
            public Object getItem(int i) {
                return k.cumleler[i];
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public View getView(int i, View eski, ViewGroup g) {
                TextView t = (TextView) eski;
                if (t == null) {
                    t = yazi("", boy, YAZI);
                    t.setLineSpacing(0, 1.2f);
                }
                t.setPadding(dp(8), dp(k.paragraf[i] ? 14 : 4), dp(8), dp(4));
                t.setText(k.cumleler[i]);
                t.setBackgroundColor(i == Depo.yer ? OKUNAN : Color.TRANSPARENT);
                return t;
            }
        };
        liste.setAdapter(cumleler);
        liste.setOnItemClickListener((a, v, i, no) -> {
            if (Okuyucu.o != null) Okuyucu.o.git(i);
            else {
                Depo.yer = i;
                Okuyucu.komut(this, Okuyucu.OKU);
            }
        });
        liste.setOnItemLongClickListener((a, v, i, no) -> {
            kelimeSec(k.cumleler[i]);
            return true;
        });
        ekle(liste, 8, 1);

        durum = yazi("", buyuk ? 16 : 13, SOLUK);
        ekle(durum, 8, 0);
        kok = sag;
        oynat = dugme("Oku", true, () -> Okuyucu.komut(this,
                Okuyucu.o != null && Okuyucu.o.okuyor ? Okuyucu.DURAKLAT : Okuyucu.OKU));
        Button geri = dugme("«", false, () -> atla(-1)), ileri = dugme("»", false, () -> atla(1));
        geri.setContentDescription("Önceki cümle");
        ileri.setContentDescription("Sonraki cümle");
        LinearLayout s = satir(8, geri, oynat, ileri);
        ((LinearLayout.LayoutParams) oynat.getLayoutParams()).weight = 2;
        hiz = dugme("", false, this::hizSec);
        uyku = dugme("", false, this::uykuSec);
        Button bolum = dugme("Bölümler", false, this::bolumSec), diger = dugme("Diğer", false, this::diger);
        if (yan) {
            // Yan duran telefonda düğmeler sağ yarıyı doldurur.
            s.removeAllViews();
            ekle(oynat, 0, 3);
            ekle(satir(8, geri, ileri), 8, 2);
            ekle(satir(8, bolum, uyku), 8, 1);
            ekle(satir(8, hiz, diger), 8, 1);
        } else {
            ekle(s, 8, 0);
            ekle(satir(8, bolum, hiz), 8, 0);
            ekle(satir(8, uyku, diger), 8, 0);
        }
        if (buyuk) for (Button x : new Button[]{oynat, geri, ileri, bolum, hiz, uyku, diger}) {
            boolean iri = x == oynat || x == geri || x == ileri;
            x.setTextSize(iri ? 28 : 18);
            x.setPadding(dp(4), 0, dp(4), 0);
            if (yan) {
                x.setMinHeight(0);
                x.setMinimumHeight(0);
                if (x != oynat) x.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
            } else x.setMinHeight(dp(iri ? 104 : 64));
        }
        tamEkran();
        degisti(null);
        yerineKaydir();
    }

    private void atla(int yon) {
        if (Okuyucu.o != null) {
            Okuyucu.komut(this, yon < 0 ? Okuyucu.GERI : Okuyucu.ILERI);
            return;
        }
        Depo.yer = Math.max(0, Math.min(Depo.yer + yon, Depo.kitap.cumleler.length - 1));
        Depo.yeriYaz(this, false);
        degisti(null);
    }

    private void yerineKaydir() {
        ListView l = liste;
        if (l != null) l.post(() -> l.setSelectionFromTop(Depo.yer, l.getHeight() / 4));
    }

    /** Servisten gelir, ana iş parçacığında. */
    @Override
    public void degisti(String yeni) {
        if (liste == null || Depo.kitap == null) return;
        boolean okuyor = Okuyucu.o != null && Okuyucu.o.okuyor;
        if (yeni != null) mesaj = yeni;
        else if (okuyor) mesaj = "";
        oynat.setText(okuyor ? "Duraklat" : "Oku");
        acikTut(okuyor && Depo.ayar(this).getBoolean("ekranAcik", false));
        hiz.setText("Hız " + hizYaz(Depo.ayar(this).getInt("hiz", 10)));
        uyku.setText(Okuyucu.uyku == Okuyucu.UYKU_YOK ? "Uyku: kapalı" : Okuyucu.uyku == Okuyucu.UYKU_BOLUM
                ? "Uyku: bölüm" : "Uyku: " + Okuyucu.uykuDakika() + " dk");
        durum.setText(!mesaj.isEmpty() ? mesaj : "Sayfa " + (Depo.kitap.sayfa[Depo.yer] + 1) + " / "
                + Depo.kitap.sayfaSayisi + " · %" + (100L * Depo.yer / Depo.kitap.cumleler.length)
                + " · " + Depo.kitap.bolumAd[Depo.kitap.bolum(Depo.yer)]);
        if (cizilen != Depo.yer) {
            // Kullanıcı başka yere bakıyorsa liste oynatılmaz.
            boolean gorunuyordu = cizilen >= liste.getFirstVisiblePosition() && cizilen <= liste.getLastVisiblePosition();
            cizilen = Depo.yer;
            for (int i = 0; i < liste.getChildCount(); i++)
                liste.getChildAt(i).setBackgroundColor(
                        liste.getFirstVisiblePosition() + i == cizilen ? OKUNAN : Color.TRANSPARENT);
            if (gorunuyordu && (cizilen < liste.getFirstVisiblePosition() + 1 || cizilen >= liste.getLastVisiblePosition()))
                liste.setSelectionFromTop(cizilen, liste.getHeight() / 4);
        }
    }

    private static String hizYaz(int h) {
        return h / 10 + "," + h % 10 + "×";
    }

    // ---- seçimler
    private void bolumSec() {
        Kitap k = Depo.kitap;
        AlertDialog d = kutu("Bölümler").setSingleChoiceItems(k.bolumAd, k.bolum(Depo.yer), (x, i) -> {
            x.dismiss();
            if (Okuyucu.o != null && Okuyucu.o.okuyor) Okuyucu.o.git(k.bolumIlk[i]);
            else {
                Depo.yer = k.bolumIlk[i];
                Depo.yeriYaz(this, false);
                degisti(null);
            }
            yerineKaydir();
        }).setNegativeButton("Kapat", null).show();
        d.getListView().setSelection(Math.max(0, k.bolum(Depo.yer) - 2));
    }

    private void hizSec() {
        int[] h = {7, 8, 9, 10, 11, 12, 13, 15, 17, 20};
        String[] ad = new String[h.length];
        int secili = -1;
        for (int i = 0; i < h.length; i++) {
            ad[i] = hizYaz(h[i]);
            if (h[i] == Depo.ayar(this).getInt("hiz", 10)) secili = i;
        }
        kutu("Okuma hızı").setSingleChoiceItems(ad, secili, (x, i) -> {
            x.dismiss();
            Depo.ayar(this).edit().putInt("hiz", h[i]).apply();
            if (Okuyucu.o != null) Okuyucu.o.ayarla();
            degisti(null);
        }).show();
    }

    private void uykuSec() {
        int[] dk = {Okuyucu.UYKU_YOK, 15, 30, 45, 60, 90, Okuyucu.UYKU_BOLUM};
        String[] ad = {"Kapalı", "15 dakika", "30 dakika", "45 dakika", "60 dakika", "90 dakika", "Bölüm bitince"};
        kutu("Uyku zamanlayıcısı").setItems(ad, (x, i) -> {
            Okuyucu.uykuSec(dk[i]);
            degisti(null);
        }).show();
    }

    private void diger() {
        boolean acik = Depo.ayar(this).getBoolean("ekranAcik", false);
        List<String> ad = new ArrayList<>();
        ad.add(buyuk ? "Normal ekrana dön" : "Okuyucu ekranı (iri yazı ve düğmeler)");
        ad.add("Yazı boyu");
        ad.add(acik ? "Okurken ekran açık kalsın: açık" : "Okurken ekran açık kalsın: kapalı");
        if (Depo.kitap.zaman == null) {         // hazır kayıtta ses ve okunuş bilgisayarda belirlenir
            ad.add("Ses seç");
            ad.add("Düzeltilen kelimeler");
            ad.add("Türkçe ses kur");
        }
        kutu("Diğer").setItems(ad.toArray(new String[0]), (x, i) -> {
            if (i == 0) {
                Depo.ayar(this).edit().putBoolean("buyuk", !buyuk).apply();
                okumaEkrani();
            } else if (i == 1) boySec();
            else if (i == 2) {
                Depo.ayar(this).edit().putBoolean("ekranAcik", !acik).apply();
                degisti(null);
            } else if (i == 3) sesSec();
            else if (i == 4) duzeltmeler();
            else sesKur();
        }).show();
    }

    private void boySec() {
        int[] b = {15, 18, 22, 26, 30, 36, 44};
        String[] ad = {"Küçük", "Normal", "Orta", "Büyük", "Daha büyük", "Çok büyük", "En büyük"};
        String anahtar = buyuk ? "boyBuyuk" : "boy";
        int simdi = Depo.ayar(this).getInt(anahtar, buyuk ? 30 : 18), secili = -1;
        for (int i = 0; i < b.length; i++) if (b[i] == simdi) secili = i;
        kutu("Yazı boyu").setSingleChoiceItems(ad, secili, (x, i) -> {
            x.dismiss();
            Depo.ayar(this).edit().putInt(anahtar, b[i]).apply();
            okumaEkrani();
        }).show();
    }

    // Piper sesi tek dosyada, internetsiz çalışır; adres belli bir kayda sabittir, sonradan değişmez.
    private static final String DOGAL = "https://huggingface.co/csukuangfj2/sherpa-onnx-apk/resolve/"
            + "8b5d8035eb9e58ca79477f146587e4768a4ec9fa/tts-engine-new/2.0.4/sherpa-onnx-2.0.4-%s-tur-tts-engine-vits-piper-tr_TR-dfki-medium.apk";
    private static final String HAFIF = "https://github.com/espeak-ng/espeak-ng/releases/download/1.52.0/espeak-1.52.0-signed.apk";
    private static final String KURULUM = "\n\n1. İnen dosyaya dokunun, Yükle'ye basın.\n2. Telefon izin isterse \"bilinmeyen "
            + "kaynaklar\" iznini verin.\n3. Buraya dönüp Oku düğmesine basın; ses kendiliğinden bulunur.";

    /** Varsayılan motorun kendi sayfası bazı telefonlarda (Samsung) boş açılıyor; oraya hiç gidilmez. */
    private void sesKur() {
        boolean google = Okuyucu.motorlar(this).contains(Okuyucu.GOOGLE), magaza = magazaVar();
        List<String> ad = new ArrayList<>();
        List<Runnable> is = new ArrayList<>();
        if (google) {
            ad.add("Google sesi (önerilen)\nTelefonda var, yalnız Türkçesi indirilir");
            is.add(() -> adim("Google sesi", "Açılan listede Türkçe'yi bulup indirin. Sonra buraya dönüp Oku düğmesine basın.",
                    new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(Okuyucu.GOOGLE)));
        } else if (magaza) {
            ad.add("Google sesi (önerilen)\nPlay Store'dan, ücretsiz");
            is.add(() -> adim("Google sesi", "Açılan sayfada Yükle (veya Etkinleştir) düğmesine basın. Sonra buraya dönüp "
                    + "Oku düğmesine basın.", new Intent(Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=" + Okuyucu.GOOGLE)).setPackage(MAGAZA)));
        }
        ad.add("Doğal ses: Piper\nPlay Store gerekmez, 90 MB; pili daha çok harcar, eski telefonda takılabilir");
        is.add(() -> adim("Doğal ses: Piper", "Ücretsiz uygulama huggingface.co sitesinden iner (90 MB, Wi-Fi önerilir). "
                + "Kurulduktan sonra internet istemez." + KURULUM, new Intent(Intent.ACTION_VIEW, Uri.parse(String.format(DOGAL,
                Build.SUPPORTED_64_BIT_ABIS.length > 0 ? "arm64-v8a" : "armeabi-v7a")))));
        ad.add("Hafif ses: eSpeak\nPlay Store gerekmez, 10 MB; az pil harcar, sesi robot gibidir");
        is.add(() -> adim("Hafif ses: eSpeak", "Ücretsiz uygulama github.com sitesinden iner (10 MB). Kurulduktan sonra internet "
                + "istemez. Site açılmazsa Doğal ses'i deneyin." + KURULUM, new Intent(Intent.ACTION_VIEW, Uri.parse(HAFIF))));
        kutu("Türkçe ses kur").setItems(ad.toArray(new String[0]), (x, i) -> is.get(i).run())
                .setNegativeButton("Vazgeç", null).show();
    }

    private static final String MAGAZA = "com.android.vending";

    private boolean magazaVar() {
        try {
            return getPackageManager().getApplicationInfo(MAGAZA, 0).enabled;
        } catch (android.content.pm.PackageManager.NameNotFoundException h) {
            return false;
        }
    }

    private void adim(String baslik, String yazi, Intent git) {
        kutu(baslik).setMessage(yazi).setNegativeButton("Vazgeç", null).setPositiveButton("Devam", (x, i) -> {
            try {
                startActivity(git);
            } catch (RuntimeException h) {
                kutu("Açılamadı").setMessage(git.getData() != null && "https".equals(git.getData().getScheme())
                        ? "Telefonda internet tarayıcısı bulunamadı." : "Bu sayfa telefonda açılamadı. Türkçe ses kur'dan başka bir seçenek deneyin.")
                        .setPositiveButton("Tamam", null).show();
            }
        }).show();
    }

    private void sesSec() {
        List<Voice> l = Okuyucu.o == null ? new ArrayList<>() : Okuyucu.o.sesler();
        if (l.isEmpty()) {
            kutu("Ses seç").setMessage("Sesleri görmek için önce Oku düğmesine basın; okuma başlayınca buradan "
                    + "değiştirebilirsiniz.").setPositiveButton("Tamam", null).show();
            return;
        }
        String simdi = Depo.ayar(this).getString("ses", "");
        String[] ad = new String[l.size()];
        int secili = -1;
        for (int i = 0; i < ad.length; i++) {
            ad[i] = "Ses " + (i + 1) + (l.get(i).isNetworkConnectionRequired() ? " (internet ister)" : "");
            if (l.get(i).getName().equals(simdi)) secili = i;
        }
        // Kapanmaz: dokundukça ses değişir, dinleyerek seçilir.
        kutu("Ses seç").setSingleChoiceItems(ad, secili, (x, i) -> {
            Depo.ayar(this).edit().putString("ses", l.get(i).getName()).apply();
            if (Okuyucu.o != null) Okuyucu.o.ayarla();
        }).setPositiveButton("Tamam", null).show();
    }

    // ---- kelime düzeltme
    private void kelimeSec(String cumle) {
        if (Depo.kitap.zaman != null) {
            kutu("Kelime düzeltme").setMessage("Bu kitap hazır ses kaydından okunuyor. Kelimeyi bilgisayardaki Sesli Kitap'ta "
                    + "düzeltip kitabı yeniden aktarın.").setPositiveButton("Tamam", null).show();
            return;
        }
        LinkedHashSet<String> k = new LinkedHashSet<>();
        for (String s : cumle.split("[^\\p{L}\\p{N}]+")) if (!s.isEmpty()) k.add(s);
        String[] l = k.toArray(new String[0]);
        if (l.length > 0) kutu("Hangi kelime yanlış okunuyor?").setItems(l, (x, i) -> duzelt(l[i])).show();
    }

    private void duzelt(String kelime) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setPadding(dp(22), dp(8), dp(22), 0);
        EditText e = new EditText(this);
        e.setHint("Okunacak hali");
        e.setText(kelime);
        e.setSingleLine(true);
        e.setSelectAllOnFocus(true);
        CheckBox ekli = new CheckBox(this), yalniz = new CheckBox(this);
        ekli.setText("Ekli hallerini de düzelt");
        yalniz.setText("Yalnızca bu kitapta");
        g.addView(e);
        g.addView(ekli);
        g.addView(yalniz);
        kutu("\"" + kelime + "\" nasıl okunsun?").setView(g).setNegativeButton("Vazgeç", null)
                .setPositiveButton("Kaydet", (x, n) -> {
                    String d = e.getText().toString().trim();
                    if (d.isEmpty() || d.equals(kelime)) return;
                    Duzeltici.Kural k = new Duzeltici.Kural();
                    k.yanlis = kelime;
                    k.dogru = d;
                    k.ekli = ekli.isChecked();
                    k.kitap = yalniz.isChecked() ? Depo.kitap.kimlik : "";
                    List<Duzeltici.Kural> l = Depo.kurallar(this);
                    for (int i = l.size() - 1; i >= 0; i--) {
                        Duzeltici.Kural y = l.get(i);
                        if (y.yanlis.equals(kelime) && (y.kitap.isEmpty() || y.kitap.equals(Depo.kitap.kimlik))) l.remove(i);
                    }
                    l.add(k);
                    kurallariYaz(l);
                }).show();
    }

    private void kurallariYaz(List<Duzeltici.Kural> l) {
        Depo.kurallariYaz(this, l);
        if (Okuyucu.o != null) Okuyucu.o.ayarla();
    }

    private void duzeltmeler() {
        List<Duzeltici.Kural> l = Depo.kurallar(this);
        if (l.isEmpty()) {
            kutu("Düzeltilen kelimeler").setMessage("Yanlış okunan bir kelime olursa o cümleye basılı tutun ve "
                    + "kelimeyi seçin.").setPositiveButton("Tamam", null).show();
            return;
        }
        String[] ad = new String[l.size()];
        for (int i = 0; i < ad.length; i++)
            ad[i] = l.get(i).yanlis + "  →  " + l.get(i).dogru + (l.get(i).kitap.isEmpty() ? "" : "  (tek kitapta)");
        kutu("Silmek için dokunun").setItems(ad, (x, i) -> kutu(ad[i]).setMessage("Bu düzeltme silinsin mi?")
                .setNegativeButton("Vazgeç", null).setPositiveButton("Sil", (y, n) -> {
                    l.remove(i);
                    kurallariYaz(l);
                }).show()).setNegativeButton("Kapat", null).show();
    }
}
