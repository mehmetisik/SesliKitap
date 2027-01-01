"""Taranmış (resim) sayfaları Windows'un kendi yazı tanımasıyla okur. İnternetsiz çalışır."""
import asyncio
import json
import os
import re

from PySide6.QtCore import QRectF, QSize, Qt
from PySide6.QtGui import QImage, QPainter

SURUM = 1   # tanıma biçimi değişirse artırın; saklanan eski sonuçlar kullanılmaz


class DilYok(ValueError):
    pass


class Taranmis:
    """Bir sayfanın tanınan yazısı; kutular PDF ölçüsündedir (punto)."""
    def __init__(self, metin, kutular, sag=None):
        self.metin, self.kutular = metin, kutular   # kutular: [[başlangıç, uzunluk, x, y, g, y]]
        self.sag = sag                              # yan yana iki sayfada sağ sayfanın başladığı yer

    def bolgeler(self, bas, uz):
        return [QRectF(*k[2:]) for k in self.kutular if k[0] < bas + uz and k[0] + k[1] > bas]


def _motor():
    from winrt.windows.globalization import Language
    from winrt.windows.media.ocr import OcrEngine
    m = OcrEngine.try_create_from_language(Language('tr'))
    if m is None:
        raise DilYok('Bu PDF taranmış resimlerden oluşuyor, ama bu bilgisayarda Türkçe yazı tanıma kurulu değil. '
                     'Windows Ayarlar > Zaman ve dil > Dil bölümünden Türkçeyi ekleyip yeniden deneyin.')
    return m


def _resim(belge, no):
    boy = belge.pagePointSize(no)
    uzun = max(boy.width(), boy.height(), 1)
    olcek = min(max(uzun * 300 / 72, 2200), 3600) / uzun
    g = max(4, round(boy.width() * olcek / 4) * 4)   # 4'ün katı: satırlar arasında dolgu olmaz
    r = belge.render(no, QSize(g, max(1, round(boy.height() * olcek))))
    im = QImage(r.size(), QImage.Format_RGB32)
    im.fill(Qt.white)
    p = QPainter(im)
    p.drawImage(0, 0, r)
    p.end()
    return im.convertToFormat(QImage.Format_Grayscale8), boy.width() / g


def _yan_yana(satirlar, genislik, yukseklik):
    """İki kitap sayfası tek resimdeyse satırları ortadan böler: (sol, sağ) veya None."""
    orta = genislik / 2
    kelimeler = [k for s in satirlar for k in s]
    if genislik < yukseklik * 1.1 or len(kelimeler) < 20:
        return None
    if sum(1 for _, x, _, g, _ in kelimeler if x < orta < x + g) > len(kelimeler) * .02:
        return None
    taraflar = ([], [])
    for s in satirlar:
        for t, parca in enumerate(([k for k in s if k[1] + k[3] / 2 < orta],
                                   [k for k in s if k[1] + k[3] / 2 >= orta])):
            if parca:
                taraflar[t].append(parca)
    return taraflar if all(taraflar) else None


def _numaralari_ekle(satirlar):
    """İçindekilerde sağdaki sayfa numarası ayrı satır gelir; aynı hizadaki yazının sonuna eklenir."""
    kalan, numaralar = [], []
    for s in satirlar:
        yazi = ''.join(k[0] for k in s)
        rakam = ''.join(h for h in yazi if h.isdigit())
        tek = 0 < len(rakam) < 5 and not any(h.isalpha() for h in yazi)
        (numaralar if tek else kalan).append((s, rakam))
    kalan = [s for s, _ in kalan]
    for s, rakam in numaralar:
        orta = s[0][2] + s[0][4] / 2
        hedef = [x for x in kalan if x[-1][1] + x[-1][3] <= s[0][1]
                 and abs(x[-1][2] + x[-1][4] / 2 - orta) < max(x[-1][4], s[0][4]) * .6]
        if hedef:
            max(hedef, key=lambda x: x[-1][1]).append((rakam, *s[-1][1:]))
        else:
            kalan.append(s)
    return kalan


def _sirala(satirlar):
    """Tanıma satırları bazen karışık verir. Çok sütunlu sayfada verilen sıra korunur."""
    kutu = []
    for s in satirlar:
        kutu.append((s[0][1], s[-1][1] + s[-1][3], sum(k[2] + k[4] / 2 for k in s) / len(s),
                     max(k[4] for k in s)))
    yan = sum(any(abs(a[2] - b[2]) < min(a[3], b[3]) * .5 and (a[1] <= b[0] or b[1] <= a[0]) for b in kutu)
              for a in kutu)
    if yan > len(kutu) * .3:
        return satirlar
    return [s for _, s in sorted(zip(kutu, satirlar), key=lambda x: x[0][2])]


async def _tani(motor, resim):
    from winrt.windows.graphics.imaging import BitmapPixelFormat, SoftwareBitmap
    b = SoftwareBitmap(BitmapPixelFormat.GRAY8, resim.width(), resim.height())
    b.copy_from_buffer(bytes(resim.constBits()))
    s = await motor.recognize_async(b)
    return [[(k.text, k.bounding_rect.x, k.bounding_rect.y, k.bounding_rect.width, k.bounding_rect.height)
             for k in satir.words] for satir in s.lines]


def sayfa_tani(motor, belge, no):
    resim, oran = _resim(belge, no)
    satirlar = asyncio.run(_tani(motor, resim))
    ikili = _yan_yana(satirlar, resim.width(), resim.height())
    metin, kutular, sag = '', [], None
    for taraf in ikili or (satirlar,):
        if ikili and taraf is ikili[1]:
            sag = len(metin)
        for s in _sirala(_numaralari_ekle(taraf)):
            # Resim ve lekelerden çıkan tek tük işaretler okunmasın.
            if sum(h.isalnum() for k in s for h in k[0]) < 2:
                continue
            for i, (yazi, x, y, g, yk) in enumerate(s):
                yazi = re.sub(r'^[.,·•]+(?=[^\W\d])', '', yazi)   # leke, kelime başında nokta gibi okunur
                metin += ' ' if i else ''
                kutular.append([len(metin), len(yazi)] + [round(v * oran, 1) for v in (x, y, g, yk)])
                metin += yazi
            metin += '\n'
    return Taranmis(metin, kutular, sag)


class Depo:
    """Tanınan sayfaları dosyada saklar; kitap ikinci kez beklemeden açılır, yarıda kesilirse sürer."""
    def __init__(self, yol):
        self.yol, self.sayfalar, self.yeni = yol, {}, 0
        try:
            with open(yol, encoding='utf-8') as f:
                d = json.load(f)
            if d['surum'] == SURUM:
                self.sayfalar = {int(n): Taranmis(*s) for n, s in d['sayfalar'].items()}
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            pass

    def ekle(self, no, t):
        self.sayfalar[no] = t
        self.yeni += 1
        if self.yeni >= 25:
            self.yaz()

    def yaz(self):
        if not self.yol or not self.yeni:
            return
        try:
            os.makedirs(os.path.dirname(self.yol), exist_ok=True)
            with open(self.yol + '.yeni', 'w', encoding='utf-8') as f:
                json.dump({'surum': SURUM, 'sayfalar': {n: (t.metin, t.kutular, t.sag)
                                                        for n, t in self.sayfalar.items()}}, f, ensure_ascii=False)
            os.replace(self.yol + '.yeni', self.yol)
            self.yeni = 0
        except OSError:
            pass
