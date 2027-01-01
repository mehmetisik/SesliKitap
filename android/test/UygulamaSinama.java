package tr.seslikitap;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
import android.view.*;
import android.widget.*;
import java.time.Duration;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 34, 26, 24, 23}, shadows = UygulamaSinama.Motor.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class UygulamaSinama {
    /** Elle yönetilen ses motoru. */
    @Implements(TextToSpeech.class)
    public static class Motor {
        static List<String[]> kuyruk = new ArrayList<>();
        static List<String> hepsi = new ArrayList<>();
        static UtteranceProgressListener d;
        static TextToSpeech.OnInitListener ilk;
        static String ad; static Set<String> turkce = new HashSet<>();
        static int dil, sonuc, kapanan; static float hiz;

        @Implementation(maxSdk = 33) protected void __constructor__(Context c, TextToSpeech.OnInitListener l, String m, String p, boolean y) { ilk = l; ad = m; }
        @Implementation(minSdk = 34) protected void __constructor__(Context c, java.util.concurrent.Executor x, TextToSpeech.OnInitListener l, String m, String p, boolean y, boolean z) { ilk = l; ad = m; }
        @Implementation protected int setOnUtteranceProgressListener(UtteranceProgressListener l) { d = l; return 0; }
        @Implementation protected int setLanguage(Locale l) { return ad != null && turkce.contains(ad) ? 0 : dil; }
        @Implementation protected String getDefaultEngine() { return "com.samsung.SMT"; }
        @Implementation protected int setAudioAttributes(AudioAttributes a) { return 0; }
        @Implementation protected int setSpeechRate(float h) { hiz = h; return 0; }
        @Implementation protected Set<Voice> getVoices() {
            Set<Voice> s = new HashSet<>();
            s.add(new Voice("tr-b", new Locale("tr", "TR"), 400, 200, true, new HashSet<>()));
            s.add(new Voice("tr-a", new Locale("tr", "TR"), 400, 200, false, null));
            s.add(new Voice("en-a", Locale.US, 400, 200, false, new HashSet<>()));
            return s;
        }
        @Implementation protected int setVoice(Voice v) { return 0; }
        @Implementation protected int playSilentUtterance(long ms, int k, String no) { return 0; }
        @Implementation protected int speak(CharSequence s, int k, Bundle b, String no) {
            if (sonuc == 0) { kuyruk.add(new String[]{no, s.toString()}); hepsi.add(s.toString()); }
            return sonuc;
        }
        @Implementation protected int stop() { kuyruk.clear(); return 0; }
        @Implementation protected void shutdown() { kapanan++; kuyruk.clear(); }
    }

    Application c;
    ActivityController<AnaEkran> e;

    static void bos() { shadowOf(Looper.getMainLooper()).idle(); }
    static void gecir(long sn) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(sn)); }
    static void hazir() { bos(); Motor.ilk.onInit(0); bos(); }
    /** Sıradaki cümleyi baştan sona "okur". */
    static String cumle(long sn) {
        String[] x = Motor.kuyruk.get(0);
        Motor.d.onStart(x[0]); bos(); gecir(sn);
        if (!Motor.kuyruk.isEmpty() && Motor.kuyruk.get(0) == x) Motor.kuyruk.remove(0);
        Motor.d.onDone(x[0]); bos();
        return x[1];
    }
    PowerManager.WakeLock kilit() { return ShadowPowerManager.getLatestWakeLock(); }

    @Before public void kur() throws Exception {
        c = RuntimeEnvironment.getApplication();
        Motor.kuyruk.clear(); Motor.hepsi.clear(); Motor.dil = 0; Motor.sonuc = 0; Motor.kapanan = 0; Motor.ilk = null; Motor.ad = null; Motor.turkce.clear();
        Okuyucu.uykuSec(0); Depo.kitap = null; Depo.yer = 0; Okuyucu.ekran = null;
        Kitap k = new Kitap(); k.kimlik = "k1"; k.ad = "Deneme Kitabı"; k.sayfaSayisi = 4;
        k.cumleler = new String[12]; k.sayfa = new int[12]; k.paragraf = new boolean[12];
        for (int i = 0; i < 12; i++) { k.cumleler[i] = "Cümle " + i + " Carnegie burada."; k.sayfa[i] = i / 3; k.paragraf[i] = i % 4 == 0; }
        k.bolumAd = new String[]{"Birinci", "İkinci"}; k.bolumIlk = new int[]{0, 6};
        Depo.ekle(c, k); k.kimlik = "k2"; k.ad = "Başka"; Depo.ekle(c, k);
    }

    @After public void bitir() {
        if (e != null) try { e.pause().stop().destroy(); } catch (RuntimeException h) { }
        if (servis != null && Okuyucu.o != null) servis.destroy();
        Okuyucu.o = null;
    }

    ServiceController<Okuyucu> servis;

    /** Robolectric servis başlatmaz; gönderilen komutları servise iletir. */
    void ilet() {
        for (Intent i; (i = shadowOf(c).getNextStartedService()) != null; ) {
            if (Okuyucu.o == null) servis = Robolectric.buildService(Okuyucu.class).create();
            servis.get().onStartCommand(i, 0, 1);
        }
        bos();
        if (servis != null && Okuyucu.o != null && shadowOf(servis.get()).isStoppedBySelf()) servis.destroy();
        bos();
    }

    void ekran() { e = Robolectric.buildActivity(AnaEkran.class).setup(); bos(); }
    static View bul(View v, String yazi) {
        if (v instanceof TextView && ((TextView) v).getText().toString().startsWith(yazi)) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View x = bul(((ViewGroup) v).getChildAt(i), yazi); if (x != null) return x;
        }
        return null;
    }
    View bul(String y) { return bul(e.get().getWindow().getDecorView(), y); }
    void bas(String y) { View v = bul(y); assertNotNull(y + " yok", v); v.performClick(); bos(); ilet(); }

    void kitapAcOku() {
        ekran(); assertNotNull(bul("Kitap ekle"));
        ListView l = liste(e.get().getWindow().getDecorView());
        for (int i = 0; i < l.getCount(); i++) if (((Depo.Kayit) l.getItemAtPosition(i)).kimlik.equals("k1")) { l.performItemClick(null, i, i); break; }
        bos(); assertNotNull(bul("Cümle 0")); assertFalse("kendiliğinden başlamamalı", Okuyucu.o != null);
        bas("Oku"); hazir();
    }
    static ListView liste(View v) {
        if (v instanceof ListView) return (ListView) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { ListView x = liste(((ViewGroup) v).getChildAt(i)); if (x != null) return x; }
        return null;
    }

    @Test public void ekranKapaliOkur() {
        kitapAcOku();
        assertTrue(Okuyucu.o.okuyor); assertTrue(kilit().isHeld()); assertEquals(3, Motor.kuyruk.size());
        assertNotNull(shadowOf(servis.get()).getLastForegroundNotification()); assertNotNull(bul("Duraklat"));
        for (int i = 0; i < 4; i++) assertEquals("Cümle " + i + " Carnegie burada.", cumle(3));
        assertEquals(3, Depo.yer);
        e.pause().stop(); bos(); assertNull(Okuyucu.ekran);                     // ekran kapandı
        for (int i = 4; i < 9; i++) cumle(3);
        assertTrue(Okuyucu.o.okuyor && kilit().isHeld()); assertEquals(8, Depo.yer);
        e.start().resume(); bos(); assertTrue(((TextView) bul("Sayfa")).getText().toString().contains("İkinci"));
        // kitap biter: durur, başa döner, "Bitti"
        for (int i = 9; i < 12; i++) cumle(3);
        assertFalse(Okuyucu.o.okuyor); assertFalse(kilit().isHeld()); assertNotNull(bul("Kitap bitti")); assertNotNull(bul("Oku"));
        assertTrue(Depo.liste(c).get(0).bitti); assertEquals(12, Motor.hepsi.size());
        gecir(301); assertTrue(shadowOf(servis.get()).isStoppedBySelf());       // boşta kapanır
    }

    @Test public void duraklatSurdurVeKomutlar() {
        kitapAcOku(); cumle(2); Motor.d.onStart(Motor.kuyruk.get(0)[0]); bos(); assertEquals(1, Depo.yer);
        String eski = Motor.kuyruk.get(0)[0];
        bas("Duraklat"); assertFalse(kilit().isHeld()); assertTrue(Motor.kuyruk.isEmpty()); assertEquals(1, c.getSharedPreferences("ayar", 0).getInt("yer_k1", -1));
        Motor.d.onDone(eski); Motor.d.onStart(eski); bos(); assertEquals(1, Depo.yer);   // geciken haber
        gecir(200); bas("Oku"); assertTrue(Okuyucu.o.okuyor); assertTrue(Motor.kuyruk.get(0)[1].startsWith("Cümle 1 "));
        gecir(200); assertFalse(shadowOf(servis.get()).isStoppedBySelf());               // eski kapanma saati iptal
        bas("»"); assertTrue(Motor.kuyruk.get(0)[1].startsWith("Cümle 2 ")); bas("«"); bas("«"); bas("«"); assertEquals(0, Depo.yer);
        ListView l = liste(e.get().getWindow().getDecorView()); l.performItemClick(null, 7, 7); bos(); assertEquals(7, Depo.yer);
        // düzeltme ve hız anında uygulanır
        Duzeltici.Kural k = new Duzeltici.Kural(); k.yanlis = "Carnegie"; k.dogru = "Karnegi"; k.kitap = "k1";
        Depo.kurallariYaz(c, new ArrayList<>(List.of(k))); Depo.ayar(c).edit().putInt("hiz", 15).apply(); Okuyucu.o.ayarla(); bos();
        assertEquals("Cümle 7 Karnegi burada.", Motor.kuyruk.get(0)[1]); assertEquals(1.5f, Motor.hiz, .001);
        List<Voice> v = Okuyucu.o.sesler(); assertEquals(2, v.size()); assertEquals("tr-a", v.get(0).getName());
        // bildirimdeki kapat
        Okuyucu.komut(c, Okuyucu.KAPAT); ilet(); assertNull(Okuyucu.o); assertEquals(1, Motor.kapanan); assertNotNull(bul("Oku"));
        assertEquals(7, c.getSharedPreferences("ayar", 0).getInt("yer_k1", -1));
        bas("Oku"); hazir(); assertTrue(Motor.kuyruk.get(0)[1].startsWith("Cümle 7 "));
    }

    @Test public void uyku() {
        kitapAcOku(); Okuyucu.uykuSec(15); assertEquals(15, Okuyucu.uykuDakika());
        cumle(200); cumle(200); bas("Duraklat"); gecir(100); bas("Oku"); assertEquals(9, Okuyucu.uykuDakika());   // duraklarken azalmaz
        cumle(10); cumle(10);
        String[] x = Motor.kuyruk.get(0); Motor.d.onStart(x[0]); bos(); gecir(290); Motor.d.onDone(x[0]); Motor.kuyruk.remove(0); bos();
        int n = 0; while (Okuyucu.o.okuyor && n++ < 9) cumle(250);
        assertFalse(Okuyucu.o.okuyor); assertTrue("en çok 3 cümle taşar: " + n, n <= 3); assertFalse(kilit().isHeld());
        assertNotNull(bul("Uyku zamanlayıcısı")); assertEquals(0, Okuyucu.uyku); assertTrue(Motor.kuyruk.isEmpty());
        // bölüm bitince
        Okuyucu.uykuSec(Okuyucu.UYKU_BOLUM); Okuyucu.o.git(4); bos(); assertEquals(2, Motor.kuyruk.size());
        cumle(2); cumle(2); assertFalse(Okuyucu.o.okuyor); assertEquals(6, Depo.yer); assertEquals(0, Okuyucu.uyku);
    }

    @Test public void aramaVeKulaklik() {
        kitapAcOku(); cumle(2);
        ShadowAudioManager.AudioFocusRequest istek = shadowOf(c.getSystemService(AudioManager.class)).getLastAudioFocusRequest();
        AudioManager.OnAudioFocusChangeListener f = Build.VERSION.SDK_INT < 26 ? istek.listener : org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                shadowOf(c.getSystemService(AudioManager.class)).getLastAudioFocusRequest().audioFocusRequest, "getOnAudioFocusChangeListener");
        f.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT); bos(); assertFalse(Okuyucu.o.okuyor); assertFalse(kilit().isHeld());
        gecir(600); f.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN); bos(); assertTrue(Okuyucu.o.okuyor);      // arama bitti
        f.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT); bos(); Okuyucu.komut(c, Okuyucu.DURAKLAT); ilet();
        f.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN); bos(); assertFalse(Okuyucu.o.okuyor);                 // elle duraklatıldı
        bas("Oku"); f.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS); bos(); f.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN); bos();
        assertFalse(Okuyucu.o.okuyor);
        bas("Oku"); assertTrue(Okuyucu.o.okuyor); c.sendBroadcast(new Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY)); bos();
        assertFalse(Okuyucu.o.okuyor);
    }

    @Test public void motorSorunlari() {
        Motor.dil = TextToSpeech.LANG_MISSING_DATA; kitapAcOku(); ilet();
        assertNull(Okuyucu.o); assertNotNull(bul("Telefonda Türkçe ses kurulu değil")); assertFalse(kilit().isHeld());
        Motor.dil = 0; bas("Oku"); hazir(); assertTrue(Okuyucu.o.okuyor); assertNull(bul("Telefonda Türkçe"));
        Motor.d.onError(Motor.kuyruk.get(0)[0], TextToSpeech.ERROR_NETWORK); bos(); assertNotNull(bul("Seçili ses internet")); assertFalse(Okuyucu.o.okuyor);
        Motor.sonuc = -1; bas("Oku"); ilet(); assertNull(Okuyucu.o); assertNotNull(bul("Telefonun seslendirmesi durmuş"));
        Motor.sonuc = 0; bas("Oku"); hazir(); assertTrue(kilit().isHeld()); gecir(301); ilet();                   // motor sustu
        assertNull(Okuyucu.o); assertFalse(kilit().isHeld()); assertNotNull(bul("Telefonun seslendirmesi cevap"));
    }

    void motorKurulu(String p, long zaman) {
        android.content.pm.ResolveInfo r = new android.content.pm.ResolveInfo(); r.serviceInfo = new android.content.pm.ServiceInfo();
        r.serviceInfo.packageName = p; r.serviceInfo.name = p + ".S"; paket(p, zaman);
        shadowOf(c.getPackageManager()).addResolveInfoForIntent(new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), r);
    }
    void paket(String p, long zaman) {
        android.content.pm.PackageInfo b = new android.content.pm.PackageInfo(); b.packageName = p; b.firstInstallTime = zaman;
        b.applicationInfo = new android.content.pm.ApplicationInfo(); b.applicationInfo.packageName = p; b.applicationInfo.enabled = true;
        shadowOf(c.getPackageManager()).installPackage(b);
    }
    ShadowAlertDialog sesKur() {
        bas("Diğer"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(5); bos();
        return shadowOf(ShadowAlertDialog.getLatestAlertDialog());
    }
    Intent sec(int i) {
        sesKur().clickOnItem(i); bos();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick(); bos();
        return shadowOf(c).getNextStartedActivity();
    }

    @Test public void sesSecenekleri() {
        kitapAcOku(); while (shadowOf(c).getNextStartedActivity() != null) { }
        assertEquals("Play Store yok", 2, sesKur().getItems().length);
        String u = sec(0).getDataString(); assertTrue(u, u.startsWith("https://huggingface.co/") && u.endsWith("dfki-medium.apk") && !u.contains("%"));
        assertTrue(sec(1).getDataString().startsWith("https://github.com/espeak-ng/"));
        paket("com.android.vending", 1); assertEquals(3, sesKur().getItems().length);
        Intent i = sec(0); assertEquals("market://details?id=com.google.android.tts", i.getDataString()); assertEquals("com.android.vending", i.getPackage());
        motorKurulu(Okuyucu.GOOGLE, 1); assertEquals(3, sesKur().getItems().length); i = sec(0);
        assertEquals(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA, i.getAction()); assertEquals(Okuyucu.GOOGLE, i.getPackage());
    }

    @Test public void baskaMotor() {
        Motor.dil = TextToSpeech.LANG_NOT_SUPPORTED; motorKurulu("com.samsung.SMT", 1); kitapAcOku(); ilet();   // yalnız Samsung, Türkçesi yok
        assertNull(Okuyucu.o); assertNotNull(bul("Telefonda Türkçe ses kurulu değil"));
        motorKurulu("eski.motor", 2); motorKurulu("yeni.motor", 3);
        assertEquals(Arrays.asList("yeni.motor", "eski.motor", "com.samsung.SMT"), Okuyucu.motorlar(c));
        Motor.turkce.add("eski.motor"); bas("Oku"); assertNull(Motor.ad); TextToSpeech.OnInitListener eski = Motor.ilk;
        hazir(); assertEquals("yeni.motor", Motor.ad); eski.onInit(0); bos(); assertEquals("geç haber", "yeni.motor", Motor.ad);
        hazir(); assertEquals("eski.motor", Motor.ad); assertTrue(Motor.kuyruk.isEmpty());
        hazir(); assertTrue(Okuyucu.o.okuyor); assertEquals(3, Motor.kuyruk.size()); assertNull(bul("Telefonda Türkçe"));
        bas("Duraklat"); gecir(301); ilet(); assertNull(Okuyucu.o);
        bas("Oku"); assertEquals("hatırlanmalı", "eski.motor", Motor.ad); hazir(); assertTrue(Okuyucu.o.okuyor);
        bas("Duraklat"); gecir(301); ilet();
        motorKurulu("dogal.motor", 4); Motor.turkce.add("dogal.motor"); bas("Oku"); assertNull(Motor.ad); hazir();
        assertEquals("yeni kurulan seçilmeli", "dogal.motor", Motor.ad); hazir(); assertTrue(Okuyucu.o.okuyor);
        bas("Duraklat"); gecir(301); ilet();
        android.provider.Settings.Secure.putString(c.getContentResolver(), "tts_default_synth", "yeni"); bas("Oku"); assertNull("varsayılan değişti", Motor.ad);
    }

    @Test public void ekranlar() {
        kitapAcOku(); ListView l = liste(e.get().getWindow().getDecorView());
        bas("Bölümler"); AlertDialog d = ShadowAlertDialog.getLatestAlertDialog(); shadowOf(d).clickOnItem(1); bos(); assertEquals(6, Depo.yer);
        bas("Hız"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(9); bos(); assertNotNull(bul("Hız 2,0×"));
        bas("Uyku"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2); bos(); assertNotNull(bul("Uyku: 30 dk"));
        bas("Diğer"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(3); bos(); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1); bos();
        assertEquals("tr-b", Depo.ayar(c).getString("ses", ""));
        l.getOnItemLongClickListener().onItemLongClick(l, null, 6, 6); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2); bos();
        d = ShadowAlertDialog.getLatestAlertDialog(); EditText y = duzenle(d.getWindow().getDecorView()); assertEquals("Carnegie", y.getText().toString());
        y.setText("Karnegi"); d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); bos(); assertEquals("Karnegi", Depo.kurallar(c).get(0).dogru);
        bas("Diğer"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(4); bos(); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0); bos();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick(); bos(); assertTrue(Depo.kurallar(c).isEmpty());
        // başka kitap açılınca eskisi durur, yeri kalır
        e.get().onBackPressed(); bos(); assertTrue(Okuyucu.o.okuyor); l = liste(e.get().getWindow().getDecorView());
        for (int i = 0; i < l.getCount(); i++) if (((Depo.Kayit) l.getItemAtPosition(i)).kimlik.equals("k2")) l.performItemClick(null, i, i);
        bos(); assertFalse(Okuyucu.o.okuyor); assertEquals("k2", Depo.kitap.kimlik); assertEquals(0, Depo.yer); assertEquals(6, Depo.ayar(c).getInt("yer_k1", -1));
        // ekran yeniden kurulunca okuma ekranı gelir
        Bundle b = new Bundle(); e.saveInstanceState(b).pause().stop().destroy(); Depo.kitap = null;
        e = Robolectric.buildActivity(AnaEkran.class).setup(b); bos(); assertNotNull(bul("Cümle 0"));
        e.get().onBackPressed(); bos(); l = liste(e.get().getWindow().getDecorView()); l.getOnItemLongClickListener().onItemLongClick(l, null, 0, 0);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick(); bos(); assertEquals(1, Depo.liste(c).size());
    }
    /** Ekran görüntüsü: -Dresim=klasör verilirse yazar. */
    @Test @Config(sdk = 34, qualifiers = "w360dp-h760dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void resim() throws Exception {
        String k = System.getProperty("resim"); if (k == null) return;
        String g = System.getProperty("skitap");
        if (g != null) {        // tanıtım resmi: gerçek bir sesli kitapla okuyucu ekranı
            Depo.ayar(c).edit().putBoolean("buyuk", true).putInt("boyBuyuk", 26).apply(); ekran(); sec(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(g)));
            Depo.yer = 3; e.get().degisti(null); bos(); ciz(k + "/tanitim.png"); return;
        }
        ekran(); ciz(k + "/kitaplik.png"); e.pause().stop().destroy(); kitapAcOku(); cumle(2); cumle(2); Motor.d.onStart(Motor.kuyruk.get(0)[0]); bos(); ciz(k + "/okuma.png");
        bas("Diğer"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0); bos(); ciz(k + "/buyuk.png");
        RuntimeEnvironment.setQualifiers("+land"); e.get().onConfigurationChanged(c.getResources().getConfiguration()); bos(); ciz(k + "/yan.png", 1520, 720);
    }
    void ciz(String yol) throws Exception { ciz(yol, 720, 1520); }
    void ciz(String yol, int en, int boy) throws Exception {
        View v = e.get().getWindow().getDecorView();
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(en, boy, android.graphics.Bitmap.Config.ARGB_8888);
        v.measure(View.MeasureSpec.makeMeasureSpec(en, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(boy, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, en, boy); v.draw(new android.graphics.Canvas(b));
        try (java.io.FileOutputStream y = new java.io.FileOutputStream(yol)) { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, y); }
    }
    @Test public void bilgisayardanAktarma() throws Exception {
        String iyi = "SESLIKITAP1\nTaranmış Öykü\n3\n2\n0\tBir\n2\tİki\n3\n+0\tİlk cümle.\n1\tİkinci.\n+2\tÜçüncü.\n";
        String[] kotu = {iyi.substring(0, 70), iyi.replace("\n3\n+0", "\n999999999\n+0"), iyi.replace("2\tİki", "9\tİki"), "SESLIKITAP1\n", "merhaba", ""};
        ekran(); int once = Depo.liste(c).size();
        for (String s : kotu) {
            ShadowAlertDialog.reset(); sec(s); assertNotNull(s, ShadowAlertDialog.getLatestAlertDialog());
            assertEquals(once, Depo.liste(c).size()); assertNotNull(bul("Kitap ekle"));
        }
        sec(iyi); assertNotNull(bul("İlk cümle.")); assertNotNull(bul("Taranmış Öykü")); assertNull(Okuyucu.o);
        assertEquals(once + 1, Depo.liste(c).size()); bas("Oku"); hazir(); assertEquals("İlk cümle.", cumle(1));
        bas("Duraklat"); int yer = Depo.yer; sec(iyi); assertEquals(once + 1, Depo.liste(c).size()); assertEquals(yer, Depo.yer);
        assertEquals(0, c.getCacheDir().listFiles((d, n) -> n.endsWith(".pdf")).length);
    }
    void sec(String icerik) throws Exception { sec(icerik.getBytes("UTF-8")); }
    void sec(byte[] icerik) throws Exception {
        android.net.Uri u = android.net.Uri.parse("content://deneme/kitap.skitap");
        shadowOf(c.getContentResolver()).registerInputStreamSupplier(u, () -> new java.io.ByteArrayInputStream(icerik));
        e.get().onActivityResult(1, Activity.RESULT_OK, new Intent().setData(u));
        for (int i = 0; i < 300 && bul("Vazgeç") != null; i++) { Thread.sleep(20); bos(); }
    }

    /** Adı verilen testleri koşar: YALNIZ=sesliOkuma,resim */
    public static void main(String[] a) {
        List<String> l = Arrays.asList(a[0].split(","));
        org.junit.runner.Request r = org.junit.runner.Request.aClass(UygulamaSinama.class).filterWith(new org.junit.runner.manipulation.Filter() {
            public boolean shouldRun(org.junit.runner.Description d) { return !d.isTest() || l.contains(d.getMethodName().replaceAll("\\[.*", "")); }
            public String describe() { return a[0]; }
        });
        org.junit.runner.JUnitCore j = new org.junit.runner.JUnitCore(); j.addListener(new org.junit.internal.TextListener(System.out));
        System.exit(j.run(r).wasSuccessful() ? 0 : 1);
    }

    // ---- hazır ses kaydı
    static final int N = 40;
    /** 40 cümle, her biri 5 sn; ikinci bölüm 20. cümlede. */
    static byte[] sesli(String ad, int kirp) throws Exception {
        StringBuilder s = new StringBuilder("SESLIKITAP1\n" + ad + "\n9\n2\n0\tBir\n20\tİki\n" + N + "\n");
        for (int i = 0; i < N; i++) s.append(i / 5).append("\tSöz ").append(i).append(".\n");
        s.append("SES\n"); for (int i = 0; i < N; i++) s.append(i * 5000).append("\n");
        byte[] y = s.toString().getBytes("UTF-8"), m = new byte[N * 5000 * 6]; for (int i = 0; i < m.length; i++) m[i] = (byte) (i % 251);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        o.write(("SESLIKITAP2\n" + y.length + " " + m.length + "\n").getBytes()); o.write(y); o.write(m);
        return Arrays.copyOf(o.toByteArray(), o.size() - kirp);
    }
    static java.io.File[] sesler(Context c) { java.io.File[] l = new java.io.File(c.getNoBackupFilesDir(), "ses").listFiles(); return l == null ? new java.io.File[0] : l; }
    static ShadowMediaPlayer calar;
    void sesliAc() throws Exception {
        ShadowMediaPlayer.setMediaInfoProvider(x -> new ShadowMediaPlayer.MediaInfo(N * 5000, 0));
        ShadowMediaPlayer.setCreateListener((m, g) -> calar = g);
        ekran(); sec(sesli("Emel Kitabı", 0)); assertNotNull(bul("Söz 0.")); assertNull(Okuyucu.o);
    }

    @Test public void sesliAktarma() throws Exception {
        ekran(); int once = Depo.liste(c).size();
        for (byte[] b : new byte[][]{sesli("x", 1), sesli("x", N * 30000 + 5), "SESLIKITAP2\n".getBytes(), "SESLIKITAP2\n5 a\n".getBytes(),
                new String(sesli("x", N * 30000), "UTF-8").replace("\n195000\n", "\n5\n").concat("aa").getBytes("UTF-8")}) {
            ShadowAlertDialog.reset(); sec(b); assertNotNull(ShadowAlertDialog.getLatestAlertDialog());
            assertEquals(once, Depo.liste(c).size()); assertEquals(0, sesler(c).length); assertNotNull(bul("Kitap ekle"));
        }
        sesliAc(); assertEquals(once + 1, Depo.liste(c).size()); assertEquals(1, sesler(c).length);
        byte[] m = java.nio.file.Files.readAllBytes(sesler(c)[0].toPath()); assertEquals(N * 30000, m.length); assertEquals((byte) (777777 % 251), m[777777]);
        sec(sesli("Emel Kitabı", 0)); assertEquals(once + 1, Depo.liste(c).size());
        // yazılıp yeniden okununca zamanlar korunur
        java.io.File f = new java.io.File(c.getCacheDir(), "k"); Depo.kitap.yaz(f); assertArrayEquals(Depo.kitap.zaman, Kitap.oku(f, "x").zaman);
        e.get().onBackPressed(); bos(); ListView l = liste(e.get().getWindow().getDecorView()); assertNotNull(bul("%0 dinlendi · doğal ses"));
        l.getOnItemLongClickListener().onItemLongClick(l, null, 0, 0); ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick(); bos();
        assertEquals(once, Depo.liste(c).size()); assertEquals(0, sesler(c).length);
        // bilgisayardaki programın gerçek dosyası
        String g = System.getProperty("skitap"); if (g == null) return;
        byte[] b = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(g)); sec(b); assertNotNull(Depo.kitap);
        assertEquals("Son.", Depo.kitap.cumleler[Depo.kitap.cumleler.length - 1]); assertEquals(3, Depo.kitap.bolumAd.length);
        assertEquals((byte) 0xff, java.nio.file.Files.readAllBytes(sesler(c)[0].toPath())[144]); System.out.println("GERCEK DOSYA OKUNDU " + Depo.kitap.zaman.length);
    }

    @Test public void sesliOkuma() throws Exception {
        sesliAc(); bas("Oku"); assertNull("telefonun sesi açılmamalı", Motor.ilk); assertTrue(calar.isReallyPlaying()); assertTrue(kilit().isHeld()); assertNotNull(bul("Duraklat"));
        gecir(12); assertEquals(2, Depo.yer); assertNotNull(bul("Sayfa 1 / 9 · %5")); assertNull(bul("Ses hazırlanıyor"));
        bas("»"); assertEquals(3, Depo.yer); assertEquals(15000, calar.getCurrentPositionRaw(), 400); bas("«"); bas("«"); assertEquals(1, Depo.yer); gecir(1);
        // duraklatınca cümlenin başından sürer
        gecir(5); bas("Duraklat"); assertFalse(calar.isReallyPlaying()); assertFalse(kilit().isHeld()); assertEquals(2, Depo.yer); assertEquals(2, Depo.ayar(c).getInt("yer_" + Depo.kitap.kimlik, -1));
        gecir(60); assertEquals(2, Depo.yer); bas("Oku"); assertEquals(10000, calar.getCurrentPositionRaw(), 400);
        // ekran kapalı: okuma sürer, yer seyrek yazılır, açılınca doğru cümle görünür
        e.pause().stop(); gecir(33); assertTrue(calar.isReallyPlaying()); e.restart().start().resume(); bos(); assertEquals(8, Depo.yer); gecir(5); assertEquals(9, Depo.yer);
        e.pause().stop(); gecir(60); Okuyucu.komut(c, Okuyucu.ILERI); ilet(); assertEquals("kilit ekranından ileri", 22, Depo.yer);
        assertEquals("İki", c.getSystemService(NotificationManager.class) == null ? "" : shadowOf(shadowOf(c.getSystemService(NotificationManager.class)).getAllNotifications().get(0)).getContentTitle().toString());
        // sona gelince durur
        gecir(200); assertFalse(Okuyucu.o.okuyor); assertFalse(kilit().isHeld()); assertEquals(0, Depo.yer); assertTrue(Depo.ayar(c).getBoolean("bitti_" + Depo.kitap.kimlik, false));
        gecir(301); ilet(); assertNull(Okuyucu.o); assertEquals(ShadowMediaPlayer.State.END, calar.getState());
    }

    @Test public void sesliUyku() throws Exception {
        sesliAc(); bas("Oku"); e.pause().stop();
        Okuyucu.uykuSec(1); gecir(59); assertTrue(Okuyucu.o.okuyor); gecir(7); assertFalse(Okuyucu.o.okuyor); assertEquals("cümle bitince", 12, Depo.yer, 1); assertEquals(0, Okuyucu.uyku);
        Okuyucu.o.git(15); bos(); Okuyucu.uykuSec(Okuyucu.UYKU_BOLUM); gecir(24); assertTrue(Okuyucu.o.okuyor); gecir(3); assertFalse(Okuyucu.o.okuyor); assertEquals(20, Depo.yer);
        Okuyucu.o.git(3); bos();
        // telefonun sesiyle okunan kitaba geçiş ve dönüş
        e.restart().start().resume(); e.get().onBackPressed(); bos(); ac("k1"); assertFalse(Okuyucu.o.okuyor); assertFalse(calar.isReallyPlaying());
        bas("Oku"); hazir(); assertEquals(3, Motor.kuyruk.size()); assertFalse(calar.isReallyPlaying());
        e.get().onBackPressed(); bos(); ac(sesli); assertTrue(Motor.kuyruk.isEmpty()); bas("Oku"); assertTrue(calar.isReallyPlaying()); assertTrue(Motor.kuyruk.isEmpty());
        // hız değişince aynı cümleden sürer; kayıt silinmişse anlaşılır mesaj
        bas("Hız"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(7); bos(); assertTrue(calar.isReallyPlaying()); assertNotNull(bul("Hız 1,5×"));
        calar.invokeErrorListener(1, 1); bos(); ilet(); assertNull(Okuyucu.o); assertNotNull(bul("Ses kaydı çalınamadı")); assertFalse(kilit().isHeld());
        for (java.io.File f : sesler(c)) f.delete(); bas("Oku"); ilet(); assertNull(Okuyucu.o); assertNotNull(bul("Ses kaydı bulunamadı"));
        bas("Diğer"); assertEquals(3, shadowOf(ShadowAlertDialog.getLatestAlertDialog()).getItems().length);
    }
    String sesli;
    void ac(String kimlik) {
        ListView l = liste(e.get().getWindow().getDecorView());
        for (int i = 0; i < l.getCount(); i++) {
            Depo.Kayit k = (Depo.Kayit) l.getItemAtPosition(i); if (k.sesli) sesli = k.kimlik;
        }
        for (int i = 0; i < l.getCount(); i++) if (((Depo.Kayit) l.getItemAtPosition(i)).kimlik.equals(kimlik)) { l.performItemClick(null, i, i); bos(); return; }
        fail(kimlik);
    }

    @Test public void okuyucuEkrani() {
        kitapAcOku(); bas("Diğer"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0); bos(); assertTrue("okuma sürmeli", Okuyucu.o.okuyor);
        View s = liste(e.get().getWindow().getDecorView()).getAdapter().getView(0, null, null); float yo = c.getResources().getDisplayMetrics().scaledDensity;
        assertEquals(30, ((TextView) s).getTextSize() / yo, .5); assertNotEquals(0, e.get().getWindow().getDecorView().getSystemUiVisibility());
        bas("Diğer"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1); bos(); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(6); bos();
        assertEquals(44, ((TextView) liste(e.get().getWindow().getDecorView()).getAdapter().getView(0, null, null)).getTextSize() / yo, .5);
        // ekranı açık tutma yalnız okurken
        int F = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON; assertEquals(0, e.get().getWindow().getAttributes().flags & F);
        bas("Diğer"); shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2); bos(); assertEquals(F, e.get().getWindow().getAttributes().flags & F);
        bas("Duraklat"); assertEquals(0, e.get().getWindow().getAttributes().flags & F);
        RuntimeEnvironment.setQualifiers("+land"); e.get().onConfigurationChanged(c.getResources().getConfiguration()); bos();
        for (String y : new String[]{"Oku", "«", "»", "Bölümler", "Hız", "Uyku", "Diğer", "‹ Kitaplar", "Cümle 0"}) assertNotNull(y, bul(y));
        // yeniden açılınca son kitap gelir ama okumaz
        gecir(301); ilet(); e.pause().stop().destroy(); Depo.kitap = null; ekran(); assertNotNull(bul("Cümle 0")); assertNull(Okuyucu.o);
        e.get().onBackPressed(); bos(); assertNotNull(bul("Kitap ekle")); assertEquals(0, e.get().getWindow().getDecorView().getSystemUiVisibility());
    }

    static EditText duzenle(View v) {
        if (v instanceof EditText) return (EditText) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { EditText x = duzenle(((ViewGroup) v).getChildAt(i)); if (x != null) return x; }
        return null;
    }
}
