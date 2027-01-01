package tr.seslikitap;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Kitabı telefonun kendi seslendirmesiyle veya kitapla gelen ses kaydından okur; ekran kapalıyken de sürer.
 * Zamanlayıcı veya döngü yoktur: iş, yalnız bir cümle başlayıp bitince yapılır.
 * Duraklatınca işlemci kilidi bırakılır (telefon uyuyabilir), BOS_BEKLE sonra her şey kapanır.
 */
public final class Okuyucu extends Service {
    static final String OKU = "oku", DURAKLAT = "duraklat", GERI = "geri", ILERI = "ileri", KAPAT = "kapat";
    static final int UYKU_YOK = 0, UYKU_BOLUM = -1;
    private static final int ONDEN = 3;                 // motora önceden verilen cümle sayısı
    private static final long BOS_BEKLE = 5 * 60_000, CEVAP_BEKLE = 5 * 60_000;
    private static final int BILDIRIM = 1;

    interface Dinleyici {
        void degisti(String mesaj);
    }

    /** Çalışan servis; yoksa null. Ekran görünürken {@link #ekran} dolu olur, kapalıyken boş: arayüz işi yapılmaz. */
    static Okuyucu o;
    static Dinleyici ekran;
    static int uyku = UYKU_YOK;                         // dakika, UYKU_BOLUM veya UYKU_YOK
    private static long uykuKalan;                      // ms; yalnız okurken azalır

    boolean okuyor;
    private boolean hazir, odakBekliyor, gurultuKayitli, onde;
    private int nesil, siradaki, dur;                   // dur: okunmayacak ilk cümle
    private long basladi;
    private String bildirilen = "";
    static final String GOOGLE = "com.google.android.tts";
    private TextToSpeech motor;
    private String motorAd;                             // null: telefonun varsayılan motoru
    private List<String> adaylar;                       // varsayılan Türkçe bilmiyorsa denenecekler
    private AudioAttributes nitelik;
    private Duzeltici duzeltici;
    private MediaPlayer calar;                          // hazır ses kaydı
    private String calarKimlik;
    private boolean calarHizli, ariyor;                 // ariyor: istenen cümleye gidiliyor, konum henüz eski
    private final Runnable adim = this::kayitAdim;
    private MediaSession oturum;
    private PowerManager.WakeLock kilit;
    private AudioManager ses;
    private static final boolean YENI = Build.VERSION.SDK_INT >= 26;     // Android 8
    private AudioFocusRequest odak;                     // yalnız Android 8 ve üstü
    private final AudioManager.OnAudioFocusChangeListener odakDinle = this::odakDegisti;
    private final Handler ana = new Handler(Looper.getMainLooper());
    private final Runnable kapan = this::kapat;
    /** Motor çökerse hiç haber gelmez; işlemci boşuna uyanık kalmasın. */
    private final Runnable cevapYok = () -> motorBozuk("Telefonun seslendirmesi cevap vermedi. Yeniden deneyin.");
    private final BroadcastReceiver gurultu = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            duraklat(null);                             // kulaklık çıktı
        }
    };

    static void komut(Context c, String is) {
        Intent i = new Intent(c, Okuyucu.class).setAction(is);
        if (o == null && !is.equals(OKU)) return;
        c.startService(i);
    }

    // ---- uyku
    static void uykuSec(int dk) {
        uyku = dk;
        uykuKalan = Math.max(0, dk) * 60_000L;
        if (o != null && o.okuyor) {
            o.yeriBul();
            o.basladi = SystemClock.elapsedRealtime();
            o.dur = o.sinir();
            o.doldur();
        }
    }

    static int uykuDakika() {
        long k = uykuKalan - (o != null && o.okuyor ? SystemClock.elapsedRealtime() - o.basladi : 0);
        return (int) Math.max(1, (k + 59_999) / 60_000);
    }

    private boolean uykuDoldu() {
        return uyku > 0 && SystemClock.elapsedRealtime() - basladi >= uykuKalan;
    }

    private int sinir() {
        return uyku == UYKU_BOLUM ? Depo.kitap.bolumSonu(Depo.yer) : Depo.kitap.cumleler.length;
    }

    // ---- servis
    @Override
    public void onCreate() {
        o = this;
        ses = getSystemService(AudioManager.class);
        kilit = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SesliKitap:oku");
        kilit.setReferenceCounted(false);
        nitelik = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        if (YENI) {
            odak = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(nitelik)
                    .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(odakDinle, ana).build();
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel("okuma", "Okuma", NotificationManager.IMPORTANCE_LOW));
        }

        oturum = new MediaSession(this, "SesliKitap");
        oturum.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                oku();
            }

            @Override
            public void onPause() {
                elleDuraklat();
            }

            @Override
            public void onStop() {
                elleDuraklat();
                kapat();
            }

            @Override
            public void onSkipToNext() {
                atla(1);
            }

            @Override
            public void onSkipToPrevious() {
                atla(-1);
            }
        }, ana);

    }

    /** Türkçe ses telefondaki bir uygulamada varsa ama varsayılan o değilse bulunur ve hatırlanır. */
    private String durumu() {
        return Settings.Secure.getString(getContentResolver(), Settings.Secure.TTS_DEFAULT_SYNTH) + " " + motorlar(this);
    }

    private String kayitliMotor() {
        String m = Depo.ayar(this).getString("motor", "");
        // Varsayılan değiştiyse veya ses uygulaması kurulup silindiyse baştan aranır.
        return !m.isEmpty() && durumu().equals(Depo.ayar(this).getString("motorVarsayilan", ""))
                ? m : null;
    }

    /** Kurulu ve açık seslendirme uygulamaları; en son kurulan başta (kullanıcı onu Türkçe için kurmuştur). */
    static List<String> motorlar(Context c) {
        List<String> l = new ArrayList<>();
        for (ResolveInfo r : c.getPackageManager().queryIntentServices(
                new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)) {
            String p = r.serviceInfo.packageName;
            if (!l.contains(p)) l.add(p);
        }
        Collections.sort(l, (a, b) -> Long.compare(kuruldu(c, b), kuruldu(c, a)));
        return l;
    }

    private static long kuruldu(Context c, String p) {
        try {
            return c.getPackageManager().getPackageInfo(p, 0).firstInstallTime;
        } catch (android.content.pm.PackageManager.NameNotFoundException h) {
            return 0;
        }
    }

    private void motorKur(String ad) {
        motorAd = ad;
        TextToSpeech[] bu = new TextToSpeech[1];
        // Bırakılmış motorun geç gelen haberi yenisini etkilemesin.
        bu[0] = new TextToSpeech(this, durum -> ana.post(() -> {
            if (motor != null && motor == bu[0]) motorHazir(durum);
        }), ad);
        motor = bu[0];
        motor.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String no) {
                ana.post(() -> basladi(no));
            }

            @Override
            public void onDone(String no) {
                ana.post(() -> bitti(no));
            }

            @Override
            public void onError(String no) {
                onError(no, TextToSpeech.ERROR);
            }

            @Override
            public void onError(String no, int hata) {
                ana.post(() -> {
                    if (gecerli(no) >= 0)
                        duraklat(hata == TextToSpeech.ERROR_NETWORK || hata == TextToSpeech.ERROR_NETWORK_TIMEOUT
                                ? "Seçili ses internet istiyor, bağlantı yok. Başka bir ses seçin."
                                : "Telefonun seslendirmesi hata verdi. Yeniden Oku düğmesine basın.");
                });
            }
        });
    }

    @Override
    public int onStartCommand(Intent i, int bayrak, int no) {
        String is = i == null || i.getAction() == null ? "" : i.getAction();
        switch (is) {
            case OKU: oku(); break;
            case DURAKLAT: elleDuraklat(); break;
            case GERI: atla(-1); break;
            case ILERI: atla(1); break;
            case KAPAT: elleDuraklat(); kapat(); break;
            default: if (!okuyor) kapat();
        }
        return START_NOT_STICKY;
    }

    private void motorHazir(int durum) {
        if (kayitli()) {            // bu arada ses kayıtlı kitaba geçildi
            motor.shutdown();
            motor = null;
            return;
        }
        int dil = durum == TextToSpeech.SUCCESS ? motor.setLanguage(new Locale("tr", "TR")) : TextToSpeech.LANG_NOT_SUPPORTED;
        if (dil == TextToSpeech.LANG_MISSING_DATA || dil == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (adaylar == null) {
                adaylar = motorlar(this);
                adaylar.remove(motorAd == null ? motor.getDefaultEngine() : motorAd);
            }
            if (adaylar.isEmpty()) {
                motorBozuk("Telefonda Türkçe ses kurulu değil. Diğer > Türkçe ses kur'a dokunun.");
                return;
            }
            motor.shutdown();
            motorKur(adaylar.remove(0));
            return;
        }
        Depo.ayar(this).edit().putString("motor", motorAd == null ? "" : motorAd)
                .putString("motorVarsayilan", durumu()).apply();
        motor.setAudioAttributes(nitelik);
        hazir = true;
        ayarla();       // okunacaksa başlatır da
    }

    /** Hız, ses veya düzeltme değişince. */
    void ayarla() {
        if (kayitli()) {
            if (okuyor) {
                yeriBul();
                bastan();
            }
            return;
        }
        if (!hazir) return;
        motor.setSpeechRate(Depo.ayar(this).getInt("hiz", 10) / 10f);
        String ad = Depo.ayar(this).getString("ses", "");
        for (Voice v : sesler()) if (v.getName().equals(ad)) motor.setVoice(v);
        duzeltici = null;
        if (okuyor) bastan();
    }

    /** Kurulu Türkçe sesler. */
    List<Voice> sesler() {
        List<Voice> l = new ArrayList<>();
        if (!hazir) return l;
        try {
            Set<Voice> hepsi = motor.getVoices();
            if (hepsi != null) for (Voice v : hepsi)
                if (v.getLocale().getLanguage().equals("tr")
                        && (v.getFeatures() == null || !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))) l.add(v);
        } catch (RuntimeException h) {
            l.clear();      // bazı motorlar ses listesi vermez
        }
        Collections.sort(l, (a, b) -> a.getName().compareTo(b.getName()));
        return l;
    }

    // ---- okuma
    void oku() {
        ana.removeCallbacks(kapan);
        if (Depo.kitap == null) {
            String k = Depo.ayar(this).getString("acik", "");
            if (k.isEmpty() || !Depo.ac(this, k)) {
                kapat();
                return;
            }
        }
        if (okuyor) return;
        if (kayitli()) {
            if (!kayitHazirla()) return;
        } else if (motor == null) motorKur(kayitliMotor());
        if (odakIste() != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            bildir("Başka bir uygulama sesi kullanıyor.");
            beklemeyeGec();
            return;
        }
        okuyor = true;
        odakBekliyor = false;
        basladi = SystemClock.elapsedRealtime();
        if (!oneAl()) return;
        kilit.acquire();
        if (!kayitli()) cevapBekle();
        registerReceiver(gurultu, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        gurultuKayitli = true;
        oturum.setActive(true);
        if (!kayitli()) sessizCal();
        if (hazir || kayitli()) bastan();
        if (okuyor) bildir(hazir || kayitli() ? null : "Ses hazırlanıyor…");
    }

    private boolean oneAl() {
        try {
            bildirimYenile(true);
            startForeground(BILDIRIM, bildirim());
            onde = true;
            return true;
        } catch (IllegalStateException h) {     // Android 12+: arka plandan başlatmaya izin vermedi
            okuyor = false;
            odakBirak();
            beklemeyeGec();
            return false;
        }
    }

    void duraklat(String mesaj) {
        if (okuyor) {
            yeriBul();
            okuyor = false;
            uykuKalan = Math.max(1000, uykuKalan - (SystemClock.elapsedRealtime() - basladi));
            nesil++;
            if (hazir) motor.stop();
            ana.removeCallbacks(adim);
            if (calar != null && calar.isPlaying()) calar.pause();
            Depo.yeriYaz(this, false);
            if (!odakBekliyor) odakBirak();
            if (gurultuKayitli) unregisterReceiver(gurultu);
            gurultuKayitli = false;
            kilit.release();
            ana.removeCallbacks(cevapYok);
            // Bildirim BOS_BEKLE boyunca durur: kilit ekranından sürdürülebilsin.
            bildirimYenile(true);
            beklemeyeGec();
        }
        bildir(mesaj);
    }

    private void elleDuraklat() {
        boolean bekliyordu = odakBekliyor;
        odakBekliyor = false;       // arama bitince kendiliğinden başlamasın
        duraklat(null);
        if (bekliyordu) odakBirak();
    }

    private void motorBozuk(String mesaj) {
        duraklat(mesaj);
        kapat();                    // sonraki denemede motor yeniden kurulur
    }

    private void beklemeyeGec() {
        ana.removeCallbacks(kapan);
        // Arama sürerken kapanıp yarım bırakmasın.
        ana.postDelayed(kapan, odakBekliyor ? 12 * BOS_BEKLE : BOS_BEKLE);
    }

    private void kapat() {
        if (okuyor) return;
        if (onde) stopForeground(true);
        onde = false;
        stopSelf();
    }

    /** Verilen cümleden okur. */
    void git(int cumle) {
        Depo.yer = cumle;
        if (okuyor) {
            bastan();
            bildir(null);
        } else oku();
    }

    private void atla(int yon) {
        if (Depo.kitap == null) return;
        yeriBul();
        int y = Math.max(0, Math.min(Depo.yer + yon, Depo.kitap.cumleler.length - 1));
        if (okuyor) git(y);
        else {
            Depo.yer = y;
            Depo.yeriYaz(this, false);
            bildir(null);
        }
    }

    private void cevapBekle() {
        ana.removeCallbacks(cevapYok);
        ana.postDelayed(cevapYok, CEVAP_BEKLE);
    }

    private void bastan() {
        nesil++;
        if (kayitli()) {
            dur = sinir();
            ariyor = true;
            ana.removeCallbacks(adim);
            calar.seekTo(Depo.kitap.zaman[Depo.yer]);
            return;                 // çalma, yer bulununca başlar
        }
        motor.stop();
        siradaki = Depo.yer;
        dur = sinir();
        doldur();
    }

    private void doldur() {
        if (kayitli()) {
            kayitAdim();
            return;
        }
        if (!okuyor || !hazir) return;
        if (duzeltici == null) duzeltici = new Duzeltici(Depo.kurallar(this), Depo.kitap.kimlik);
        // Uyku süresi dolunca yeni cümle verilmez; verilmiş olanlar biter, söz yarım kalmaz.
        while (siradaki < dur && siradaki < Depo.yer + ONDEN && !(uykuDoldu() && siradaki > Depo.yer)) {
            int i = siradaki++;
            if (Depo.kitap.paragraf[i] && i > Depo.yer) motor.playSilentUtterance(350, TextToSpeech.QUEUE_ADD, "");
            int sonuc = motor.speak(duzeltici.metin(Depo.kitap.cumleler[i]), TextToSpeech.QUEUE_ADD, (Bundle) null, nesil + ":" + i);
            if (sonuc != TextToSpeech.SUCCESS) {
                motorBozuk("Telefonun seslendirmesi durmuş. Yeniden Oku düğmesine basın.");
                return;
            }
        }
    }

    /** Olay şu anki okumaya aitse cümle sırası, eskiyse -1. */
    private int gecerli(String no) {
        int k = no == null ? -1 : no.indexOf(':');
        if (k < 0 || !okuyor || Integer.parseInt(no.substring(0, k)) != nesil) return -1;
        return Integer.parseInt(no.substring(k + 1));
    }

    private void basladi(String no) {
        int i = gecerli(no);
        if (i < 0) return;
        Depo.yer = i;
        cevapBekle();
        doldur();
        if (!okuyor) return;
        if (i % 10 == 0) Depo.yeriYaz(this, false);
        bildirimYenile(false);
        bildir(null);
    }

    private void bitti(String no) {
        int i = gecerli(no);
        if (i < 0 || i + 1 < siradaki) return;          // sırada verilmiş cümle var
        int n = Depo.kitap.cumleler.length;
        if (i + 1 >= n) kitapBitti();
        else {
            Depo.yer = i + 1;
            if (uyku != UYKU_YOK && (uykuDoldu() || i + 1 >= dur)) {
                duraklat(null);
                uyku = UYKU_YOK;
                bildir("Uyku zamanlayıcısı okumayı durdurdu.");
            } else doldur();
        }
    }

    private void kitapBitti() {
        duraklat(null);
        Depo.yer = 0;
        Depo.yeriYaz(this, true);
        uyku = UYKU_YOK;
        bildir("Kitap bitti.");
    }

    // ---- hazır ses kaydı
    private static boolean kayitli() {
        return Depo.kitap != null && Depo.kitap.zaman != null;
    }

    private boolean kayitHazirla() {
        String k = Depo.kitap.kimlik;
        if (calar != null && k.equals(calarKimlik)) return true;
        calarBirak();
        File f = Depo.ses(this, k);
        if (f == null || !f.exists()) {
            bildir("Ses kaydı bulunamadı. Hafıza kartı çıkarıldıysa takın veya kitabı yeniden ekleyin.");
            kapat();
            return false;
        }
        calar = new MediaPlayer();
        calar.setAudioAttributes(nitelik);
        calar.setOnSeekCompleteListener(m -> {
            if (m != calar || !okuyor || !kayitli()) return;
            ariyor = false;
            int h = Depo.ayar(this).getInt("hiz", 10);
            // Hız hiç değişmediyse dokunulmaz: ses, işlemciyi uyandırmadan donanımda çözülebilir.
            if (h != 10 || calarHizli) try {
                calar.setPlaybackParams(new PlaybackParams().setSpeed(h / 10f));
                calarHizli = true;
            } catch (RuntimeException e) {
                // bazı telefonlar her hızı kabul etmez; normal hızda sürer
            }
            calar.start();
            kayitAdim();
        });
        calar.setOnCompletionListener(m -> {
            if (m == calar && okuyor && !ariyor && kayitli()) kitapBitti();
        });
        calar.setOnErrorListener((m, a, b) -> {
            if (m == calar) kayitBozuk();
            return true;
        });
        try {
            calar.setDataSource(f.getPath());
            calar.prepare();
        } catch (IOException | IllegalStateException h) {
            kayitBozuk();
            return false;
        }
        calarKimlik = k;
        return true;
    }

    private void kayitBozuk() {
        calarBirak();
        duraklat("Ses kaydı çalınamadı. Yeniden Oku düğmesine basın.");
        kapat();
    }

    private void calarBirak() {
        ana.removeCallbacks(adim);
        if (calar != null) calar.release();
        calar = null;
        calarKimlik = null;
        calarHizli = ariyor = false;
    }

    /** Ekran kapalıyken yer seyrek güncellenir; gerektiğinde kaydın gerçek konumundan bulunur. */
    void yeriBul() {
        if (!okuyor || !kayitli() || calar == null || ariyor) return;
        int i = Depo.kitap.andaki(calar.getCurrentPosition() + 40);
        if (i > Depo.yer) Depo.yer = i;
    }

    /** Ekran yeniden açılınca. */
    void esitle() {
        if (kayitli()) kayitAdim();
    }

    /** Yeri ilerletir ve yalnız sonraki gereken ana kadar bekler: ekran açıkken sonraki cümle, kapalıyken ~1 dakika. */
    private void kayitAdim() {
        ana.removeCallbacks(adim);
        if (!okuyor || calar == null || ariyor) return;
        int once = Depo.yer;
        yeriBul();
        Kitap k = Depo.kitap;
        if (Depo.yer > once) {
            // Süre cümle ortasında dolduysa o cümle biter, söz yarım kalmaz.
            boolean basinda = calar.getCurrentPosition() - k.zaman[Depo.yer] < 1000;
            if (uyku != UYKU_YOK && (uykuDoldu() && basinda || Depo.yer >= dur)) {
                duraklat(null);
                uyku = UYKU_YOK;
                bildir("Uyku zamanlayıcısı okumayı durdurdu.");
                return;
            }
            if (ekran == null || Depo.yer % 10 == 0) Depo.yeriYaz(this, false);
            bildirimYenile(false);
            bildir(null);
        }
        int h = ekran != null || uykuDoldu() ? Depo.yer + 1 : Math.min(Depo.yer + 15, k.bolumSonu(Depo.yer));
        long bekle = h < k.cumleler.length
                ? (long) ((k.zaman[h] - calar.getCurrentPosition()) * 10f / Depo.ayar(this).getInt("hiz", 10)) : Long.MAX_VALUE;
        if (uyku > 0 && !uykuDoldu()) bekle = Math.min(bekle, uykuKalan - (SystemClock.elapsedRealtime() - basladi));
        if (bekle != Long.MAX_VALUE) ana.postDelayed(adim, Math.max(50, bekle));
    }

    @SuppressWarnings("deprecation")
    private int odakIste() {
        return YENI ? ses.requestAudioFocus(odak)
                : ses.requestAudioFocus(odakDinle, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    }

    @SuppressWarnings("deprecation")
    private void odakBirak() {
        if (YENI) ses.abandonAudioFocusRequest(odak);
        else ses.abandonAudioFocus(odakDinle);
    }

    private void odakDegisti(int d) {
        if (d == AudioManager.AUDIOFOCUS_GAIN) {
            if (odakBekliyor) oku();
        } else {
            // Kısa kesintide (arama, yol tarifi) bitince sürer; başka uygulama çalmaya başladıysa sürmez.
            odakBekliyor = okuyor && d != AudioManager.AUDIOFOCUS_LOSS;
            duraklat(null);
        }
    }

    /** Ses başka uygulamanın (motorun) içinden çıkar; kulaklık düğmesi bize gelsin diye bir an sessizlik çalınır. */
    private void sessizCal() {
        try {
            byte[] bos = new byte[8000];
            AudioTrack t = new AudioTrack.Builder().setTransferMode(AudioTrack.MODE_STATIC)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(16000)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(bos.length).build();
            t.write(bos, 0, bos.length);
            t.play();
            ana.postDelayed(t::release, 1000);
        } catch (RuntimeException h) {
            // yalnız kulaklık düğmesini etkiler
        }
    }

    private void bildir(String mesaj) {
        if (ekran != null) ekran.degisti(mesaj);
    }

    // ---- bildirim ve kilit ekranı; cümle cümle değil, yalnız bölüm veya durum değişince yenilenir
    private void bildirimYenile(boolean zorla) {
        if (Depo.kitap == null) return;
        String bolum = Depo.kitap.bolumAd[Depo.kitap.bolum(Depo.yer)];
        if (!zorla && bolum.equals(bildirilen)) return;
        bildirilen = bolum;
        oturum.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, bolum)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, Depo.kitap.ad).build());
        oturum.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(okuyor ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, okuyor ? 1 : 0).build());
        if (onde) getSystemService(NotificationManager.class).notify(BILDIRIM, bildirim());
    }

    private Notification.Action dugme(int simge, String ad, String is) {
        PendingIntent p = PendingIntent.getService(this, is.hashCode(),
                new Intent(this, Okuyucu.class).setAction(is), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this, simge), ad, p).build();
    }

    @SuppressWarnings("deprecation")
    private Notification.Builder eskiBildirim() {
        return new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
    }

    private Notification bildirim() {
        return (YENI ? new Notification.Builder(this, "okuma") : eskiBildirim())
                .setSmallIcon(R.drawable.kucuk)
                .setContentTitle(bildirilen)
                .setContentText(Depo.kitap.ad)
                .setOngoing(okuyor)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, AnaEkran.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .setDeleteIntent(PendingIntent.getService(this, 1, new Intent(this, Okuyucu.class).setAction(KAPAT),
                        PendingIntent.FLAG_IMMUTABLE))
                .addAction(dugme(android.R.drawable.ic_media_previous, "Önceki cümle", GERI))
                .addAction(okuyor ? dugme(android.R.drawable.ic_media_pause, "Duraklat", DURAKLAT)
                        : dugme(android.R.drawable.ic_media_play, "Oku", OKU))
                .addAction(dugme(android.R.drawable.ic_media_next, "Sonraki cümle", ILERI))
                .setStyle(new Notification.MediaStyle().setMediaSession(oturum.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    @Override
    public void onTaskRemoved(Intent i) {
        if (!okuyor) kapat();       // okurken son uygulamalardan silinse de okuma sürer
    }

    @Override
    public void onDestroy() {
        ana.removeCallbacksAndMessages(null);
        if (okuyor) duraklat(null);
        ana.removeCallbacksAndMessages(null);
        TextToSpeech m = motor;
        motor = null;
        hazir = false;
        if (m != null) m.shutdown();
        calarBirak();
        odakBirak();
        oturum.release();
        getSystemService(NotificationManager.class).cancel(BILDIRIM);
        o = null;
        bildir(null);
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
