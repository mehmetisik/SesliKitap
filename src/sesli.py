"""Telefon için sesli kitap dosyası: yazı, cümle zamanları ve doğal sesle okunmuş kayıt tek dosyada."""
import hashlib
import json
import os
import threading
from concurrent.futures import ThreadPoolExecutor

import metin
import ses

BAYT_MS = 6             # ses 48 kbit/sn sabit hızlı MP3: 1 ms = 6 bayt, bir çerçeve 144 bayt
CERCEVE = 144
CERCEVE_BASI = b'\xff\xf3\x64'
ON_PAY = 120            # cümle, ilk kelimesinden bu kadar ms önce başlar; ilk hece kesilmesin
DENEME_HARF = 2600      # kısa deneme: yaklaşık 3 dakika


class Birikim:
    """Alınan sesler. İş yarım kalırsa sonraki sefer kaldığı yerden sürer; kitap bitince silinir."""
    def __init__(self, kok):
        self.ses_yolu, self.liste_yolu = kok + '.mp3', kok + '.txt'
        self.kilit = threading.Lock()
        self.kayit = {}
        son = 0
        try:
            boy = os.path.getsize(self.ses_yolu)
            with open(self.liste_yolu, encoding='utf-8') as f:
                for s in f:
                    a, yer, uz, z = json.loads(s)
                    if yer != son or yer + uz > boy:
                        break
                    self.kayit[a] = yer, uz, z
                    son = yer + uz
        except (OSError, ValueError, TypeError):
            pass        # son satır yarım kalmış olabilir
        os.makedirs(os.path.dirname(kok), exist_ok=True)
        # Yarım yazılmış ses ve satır atılır.
        with open(self.ses_yolu, 'ab') as f:
            f.truncate(son)
        with open(self.liste_yolu, 'w', encoding='utf-8') as f:
            for a, (yer, uz, z) in self.kayit.items():
                f.write(json.dumps([a, yer, uz, z]) + '\n')
        self.son = son

    def ekle(self, a, mp3, zamanlar):
        with self.kilit:
            with open(self.ses_yolu, 'ab') as f:
                f.write(mp3)
            with open(self.liste_yolu, 'a', encoding='utf-8') as f:
                f.write(json.dumps([a, self.son, len(mp3), zamanlar]) + '\n')
            self.kayit[a] = self.son, len(mp3), zamanlar
            self.son += len(mp3)

    def sil(self):
        sil(self.ses_yolu[:-4])


def sil(kok):
    for u in ('.mp3', '.txt'):
        try:
            os.remove(kok + u)
        except OSError:
            pass


def anahtar(parca, kod):
    return hashlib.sha1(f'{kod}\n{parca.metin}'.encode('utf-8', 'replace')).hexdigest()[:20]


def _denetle(mp3):
    """Telefon yeri bayttan hesaplar; servis ses biçimini değiştirirse cümleler kayar, sessizce geçilmesin."""
    if len(mp3) % CERCEVE or any(mp3[i:i + 3] != CERCEVE_BASI for i in range(0, len(mp3), CERCEVE)):
        raise ValueError('ses biçimi değişmiş')


def hazirla(parcalar, kod, birikim, iptal, ilerleme):
    """Eksik parçaları seslendirir. İki istek birlikte gider: iş çoğunlukla servisi beklemektir."""
    dur = threading.Event()

    def birak():
        return iptal() or dur.is_set()

    def al(p):
        a = anahtar(p, kod)
        if a not in birikim.kayit:
            mp3, kelimeler = ses.seslendir(p.metin, kod, 0, birak, deneme=5)
            _denetle(mp3)
            birikim.ekle(a, mp3, ses.cumle_zamanlari(p.metin, p.baslar, kelimeler))
        ilerleme(len(p.metin))
    with ThreadPoolExecutor(2) as h:
        isler = [h.submit(al, p) for p in parcalar]
        try:
            for i in isler:
                i.result()
        except BaseException:
            dur.set()
            h.shutdown(cancel_futures=True)
            raise


def kisalt(parcalar):
    """Kısa deneme için baştaki parçalar."""
    n = harf = 0
    while n < len(parcalar) and harf < DENEME_HARF:
        harf += len(parcalar[n].metin)
        n += 1
    return parcalar[:n]


def yaz(yol, kitap, ad, parcalar, kod, birikim):
    """Verilen parçaların cümlelerinden dosyayı yazar. Biçim: android/.../Aktarici.java."""
    cumleler, zaman, bolumler, konum = [], [], [], 0
    bolum_no, dilim = -1, []
    for p in parcalar:
        yer, uz, z = birikim.kayit[anahtar(p, kod)]
        b = max(i for i, x in enumerate(kitap.bolumler) if i == 0 or x.ilk <= p.ilk)
        if b != bolum_no:
            bolum_no = b
            bolumler.append((len(cumleler), kitap.bolumler[b].ad))
        for i, ms in enumerate(z):
            t = konum // BAYT_MS + max(0, ms - ON_PAY if i else 0)
            zaman.append(max(t, zaman[-1] if zaman else 0))
            cumleler.append(kitap.cumleler[p.ilk + i])
        dilim.append((yer, uz))
        konum += uz
    yazi = metin.telefon_metni(ad, kitap.sayfa_sayisi, bolumler, cumleler, zaman).encode('utf-8', 'replace')
    gecici = yol + '.yarim'
    try:
        with open(gecici, 'wb') as f, open(birikim.ses_yolu, 'rb') as k:
            f.write(b'SESLIKITAP2\n%d %d\n' % (len(yazi), konum) + yazi)
            for yer, uz in dilim:
                k.seek(yer)
                f.write(k.read(uz))
        os.replace(gecici, yol)
    finally:
        if os.path.exists(gecici):
            os.remove(gecici)
