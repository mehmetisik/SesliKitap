"""Sesli Kitap – PDF kitapları doğal sesle okur ve MP3'e çevirir."""
import hashlib
import json
import os
import re
import sys
import threading
import time
from collections import OrderedDict

from PySide6.QtCore import QBuffer, QByteArray, QIODevice, QPointF, QSize, QStandardPaths, Qt, QTimer, QUrl, Signal
from PySide6.QtGui import QColor, QDesktopServices, QIcon, QKeySequence, QPainter, QShortcut
from PySide6.QtMultimedia import QAudioOutput, QMediaPlayer
from PySide6.QtPdf import QPdfDocument
from PySide6.QtWidgets import (QApplication, QCheckBox, QComboBox, QDialog, QFileDialog, QFrame, QHBoxLayout, QLabel,
                               QListWidget, QListWidgetItem, QMainWindow, QMessageBox, QProgressBar, QPushButton,
                               QScrollArea, QSlider, QSplitter, QVBoxLayout, QWidget)

import metin
import ses
import sesli
from duzelt import Duzeltici, DuzeltPenceresi
from kitaplik import KitaplikPenceresi

SURUM = '1.4'
AD = 'Sesli Kitap'
VERI = os.environ.get('SESLIKITAP_VERI') or os.path.join(os.environ['APPDATA'], 'SesliKitap')
AYAR = os.path.join(VERI, 'ayarlar.json')
UYKU = [('Uyku: kapalı', 0), ('Uyku: 15 dk', 15), ('Uyku: 30 dk', 30), ('Uyku: 45 dk', 45), ('Uyku: 60 dk', 60),
        ('Uyku: 90 dk', 90), ('Uyku: bölüm bitince', -1)]
KISILMA = 20         # uykudan önce sesin kısıldığı son saniyeler
HARF_SANIYE = 14.5   # Emel sesinin yaklaşık hızı; yalnızca süre tahmini için

TEMA = """
* { font-family: 'Segoe UI'; font-size: 14px; color: #e8eaed; }
QMainWindow, QDialog, QWidget#govde { background: #1b1d21; }
QScrollArea, QScrollArea > QWidget > QWidget { background: #14161a; border: none; }
QLabel { background: transparent; }
QLabel#baslik { font-size: 16px; font-weight: 600; }
QLabel#soluk { color: #a3a8b0; }
QPushButton { background: #2d3138; border: 1px solid #3c4149; border-radius: 8px; padding: 8px 14px; }
QPushButton:hover { background: #383d46; }
QPushButton:focus { border-color: #ffb454; }
QPushButton:disabled { color: #6d727a; background: #23262b; }
QPushButton#ana { background: #ffb454; color: #1b1d21; border: none; font-weight: 600; }
QPushButton#ana:hover { background: #ffc478; }
QPushButton#ana:disabled { background: #5a4a33; color: #a3a8b0; }
QListWidget { background: #212429; border: none; border-radius: 8px; padding: 4px; outline: 0; }
QListWidget::item { padding: 8px; border-radius: 6px; }
QListWidget::item:selected { background: #4a3c26; color: #ffd9a0; }
QListWidget::item:hover:!selected { background: #2d3138; }
QComboBox { background: #2d3138; border: 1px solid #3c4149; border-radius: 8px; padding: 7px 10px; }
QComboBox QAbstractItemView { background: #2d3138; selection-background-color: #4a3c26; }
QFrame#serit { background: #2b2620; border-radius: 8px; }
QFrame#kart { background: #212429; border-radius: 8px; }
QLineEdit { background: #14161a; border: 1px solid #3c4149; border-radius: 8px; padding: 8px; }
QLineEdit:focus { border-color: #ffb454; }
QProgressBar { background: #14161a; border: none; border-radius: 4px; max-height: 8px; }
QProgressBar::chunk { background: #ffb454; border-radius: 4px; }
QSlider::groove:horizontal { height: 5px; background: #3c4149; border-radius: 2px; }
QSlider::sub-page:horizontal { background: #ffb454; border-radius: 2px; }
QSlider::handle:horizontal { width: 16px; margin: -6px 0; border-radius: 8px; background: #ffb454; }
QCheckBox::indicator { width: 16px; height: 16px; border: 1px solid #69707c; border-radius: 4px; background: #14161a; }
QCheckBox::indicator:checked { background: #ffb454; border-color: #ffb454; }
QScrollBar:vertical { background: transparent; width: 12px; margin: 0; }
QScrollBar::handle:vertical { background: #4a505a; border-radius: 4px; min-height: 36px; margin: 2px; }
QScrollBar::handle:vertical:hover { background: #69707c; }
QScrollBar::add-line, QScrollBar::sub-line { height: 0; }
QScrollBar::add-page, QScrollBar::sub-page { background: transparent; }
QSplitter::handle { background: #1b1d21; }
"""


def kaynak(ad):
    return os.path.join(getattr(sys, '_MEIPASS', os.path.dirname(os.path.abspath(__file__))), ad)


def sure_yaz(sn):
    dk = max(1, round(sn / 60))
    return f'{dk // 60} sa {dk % 60} dk' if dk >= 60 else f'{dk} dk'


def ayar_oku():
    try:
        with open(AYAR, encoding='utf-8') as f:
            d = json.load(f)
        return d if isinstance(d, dict) else {}
    except (OSError, ValueError):
        return {}


def ayar_yaz(d):
    try:
        os.makedirs(VERI, exist_ok=True)
        with open(AYAR + '.yeni', 'w', encoding='utf-8') as f:
            json.dump(d, f, ensure_ascii=False, indent=1)
        os.replace(AYAR + '.yeni', AYAR)
    except OSError:
        pass


def kitap_kimligi(yol):
    """Dosya taşınsa veya adı değişse de kalınan yer bulunsun."""
    with open(yol, 'rb') as f:
        ozet = hashlib.sha1(f.read(1 << 20))
    ozet.update(str(os.path.getsize(yol)).encode())
    return ozet.hexdigest()


class Sayfa(QWidget):
    """Tek PDF sayfasını çizer, okunan cümleyi boyar; tıklanan cümleyi bildirir."""
    tiklandi = Signal(int)
    kelime_secildi = Signal(str)

    def __init__(self):
        super().__init__()
        self.belge = self.kitap = None
        self.no, self.vurgu, self.resim, self.cokgen = 0, -1, None, {}
        self.setCursor(Qt.PointingHandCursor)

    def ayarla(self, belge, kitap):
        self.belge, self.kitap, self.no, self.vurgu = belge, kitap, -1, -1

    def goster(self, no, genislik):
        boy = self.belge.pagePointSize(no)
        g = max(300, min(genislik, 900))
        boyut = QSize(g, round(g * boy.height() / max(1, boy.width())))
        if no == self.no and boyut == self.size() and self.resim:
            return
        if no != self.no:
            self.cokgen = {}
        self.no = no
        self.setFixedSize(boyut)
        oran = self.devicePixelRatioF()
        self.resim = self.belge.render(no, boyut * oran)
        self.resim.setDevicePixelRatio(oran)
        self.update()

    def _cokgenler(self, i):
        if i not in self.cokgen:
            satirlar = []   # kelime kutuları satır satır birleştirilir
            for s, bas, uz in self.kitap.cumleler[i].yerler:
                if s != self.no:
                    continue
                t = self.kitap.taranmis.get(s)
                for k in t.bolgeler(bas, uz) if t else [
                        p.boundingRect() for p in self.belge.getSelectionAtIndex(s, bas, uz).bounds()]:
                    o = satirlar[-1] if satirlar else None
                    if o and o.top() < k.center().y() < o.bottom() and k.left() >= o.left():
                        satirlar[-1] = o.united(k)
                    else:
                        satirlar.append(k)
            self.cokgen[i] = satirlar
        return self.cokgen[i]

    def _olcek(self):
        return self.width() / max(1, self.belge.pagePointSize(self.no).width())

    def vurgula(self, i):
        if i != self.vurgu:
            self.vurgu = i
            self.update()

    def vurgu_y(self):
        p = self._cokgenler(self.vurgu) if self.vurgu >= 0 else []
        return min(x.top() for x in p) * self._olcek() if p else None

    def paintEvent(self, _):
        if not self.resim:
            return
        r = QPainter(self)
        r.fillRect(self.rect(), Qt.white)
        r.drawImage(QPointF(0, 0), self.resim)
        if self.vurgu >= 0:
            r.setCompositionMode(QPainter.CompositionMode_Multiply)
            r.scale(self._olcek(), self._olcek())
            r.setPen(Qt.NoPen)
            r.setBrush(QColor('#ffd48a'))
            for p in self._cokgenler(self.vurgu):
                r.drawRect(p.adjusted(-1, 0, 1, 0))

    def _kelime(self, i, nokta):
        """Noktanın altındaki kelime."""
        t = self.kitap.taranmis.get(self.no)
        ham = t.metin if t else self.belge.getAllText(self.no).text()
        for s, bas, uz in self.kitap.cumleler[i].yerler:
            if s != self.no:
                continue
            for m in re.finditer(r'\w+', ham[bas:bas + uz]):
                yer = bas + m.start(), len(m.group())
                kutular = t.bolgeler(*yer) if t else [
                    p.boundingRect() for p in self.belge.getSelectionAtIndex(s, *yer).bounds()]
                if any(k.adjusted(-1, -2, 1, 2).contains(nokta) for k in kutular):
                    return m.group()
        return ''

    def mousePressEvent(self, e):
        if not self.kitap or e.button() not in (Qt.LeftButton, Qt.RightButton):
            return
        nokta = e.position() / self._olcek()
        for i in range(self.kitap.sayfadaki_ilk(self.no), len(self.kitap.cumleler)):
            if self.kitap.cumleler[i].sayfa > self.no:
                break
            if any(p.adjusted(-2, -2, 2, 2).contains(nokta) for p in self._cokgenler(i)):
                if e.button() == Qt.LeftButton:
                    self.tiklandi.emit(i)
                else:
                    self.kelime_secildi.emit(self._kelime(i, nokta))
                return


class Mp3Penceresi(QDialog):
    def __init__(self, ust, kitap, klasor, hiz):
        super().__init__(ust)
        self.setWindowTitle("MP3'e çevir")
        self.resize(620, 620)
        self.kitap, self.hiz, self.klasor = kitap, hiz, klasor
        d = QVBoxLayout(self)
        d.setContentsMargins(18, 18, 18, 18)
        d.setSpacing(12)
        b = QLabel('Hangi bölümler çevrilsin?')
        b.setObjectName('baslik')
        d.addWidget(b)
        a = QLabel('Her bölüm ayrı bir MP3 olur. Ses ve hız, ana pencerede seçili olanlardır.')
        a.setObjectName('soluk')
        a.setWordWrap(True)
        d.addWidget(a)
        self.aciklama = a
        self.liste = QListWidget()
        for n, x in enumerate(kitap.bolumler):
            o = QListWidgetItem(f'{x.ad}   ·   {sure_yaz(self._sn(x))}')
            o.setFlags(Qt.ItemIsEnabled | Qt.ItemIsUserCheckable)
            o.setCheckState(Qt.Checked)
            self.liste.addItem(o)
        self.liste.itemChanged.connect(self._ozet)
        d.addWidget(self.liste, 1)
        s = QHBoxLayout()
        for yazi, durum in (('Hepsini seç', Qt.Checked), ('Hiçbirini seçme', Qt.Unchecked)):
            t = QPushButton(yazi)
            t.clicked.connect(lambda _=0, x=durum: self._hepsi(x))
            s.addWidget(t)
        s.addStretch()
        self.ozet = QLabel()
        s.addWidget(self.ozet)
        d.addLayout(s)
        s = QHBoxLayout()
        self.yer = QLabel()
        self.yer.setObjectName('soluk')
        self.yer.setWordWrap(True)
        s.addWidget(self.yer, 1)
        self.klasor_dugme = t = QPushButton('Klasörü değiştir')
        t.clicked.connect(self._klasor)
        s.addWidget(t)
        d.addLayout(s)
        s = QHBoxLayout()
        s.addStretch()
        t = QPushButton('Vazgeç')
        t.clicked.connect(self.reject)
        s.addWidget(t)
        self.basla = QPushButton('Çevirmeye başla')
        self.basla.setObjectName('ana')
        self.basla.clicked.connect(self.accept)
        s.addWidget(self.basla)
        d.addLayout(s)
        self._ozet()

    def _sn(self, b):
        harf = sum(len(c.metin) for c in self.kitap.cumleler[b.ilk:b.son])
        return harf / HARF_SANIYE / (1 + self.hiz / 100)

    def _hepsi(self, durum):
        self.liste.blockSignals(True)
        for i in range(self.liste.count()):
            self.liste.item(i).setCheckState(durum)
        self.liste.blockSignals(False)
        self._ozet()

    def _klasor(self):
        k = QFileDialog.getExistingDirectory(self, 'MP3 klasörü', os.path.dirname(self.klasor))
        if k:
            self.klasor = os.path.join(os.path.normpath(k), os.path.basename(self.klasor))
            self._ozet()

    def secilen(self):
        return [i for i in range(self.liste.count()) if self.liste.item(i).checkState() == Qt.Checked]

    def _ozet(self, *_):
        s = self.secilen()
        sn = sum(self._sn(self.kitap.bolumler[i]) for i in s)
        self.ozet.setText(f'{len(s)} bölüm · yaklaşık {sure_yaz(sn)} · {max(1, round(sn * 6000 / 1e6))} MB'
                          if s else 'Bölüm seçilmedi')
        self.basla.setEnabled(bool(s))
        self.yer.setText(f'Kaydedilecek yer: {self.klasor}')


class SesliPenceresi(Mp3Penceresi):
    """Telefona doğal sesle aktarılacak bölümler."""
    def __init__(self, ust, kitap, ses_adi):
        self.deneme = QCheckBox('Önce kısa bir deneme hazırla (seçili bölümlerin başından yaklaşık 3 dakika)')
        super().__init__(ust, kitap, '', 0)
        self.setWindowTitle('Telefona doğal sesle aktar')
        self.aciklama.setText(f'Kitap {ses_adi} sesiyle okunup tek dosyaya kaydedilir; telefonda internet ve ses uygulaması '
                              'gerekmez. Hız telefonda ayarlanır. Sesi ana pencereden değiştirebilirsiniz.')
        self.klasor_dugme.hide()
        self.deneme.toggled.connect(self._ozet)
        self.layout().insertWidget(self.layout().count() - 1, self.deneme)
        self.basla.setText('Hazırla')

    def _ozet(self, *_):
        super()._ozet()
        sn = sum(self._sn(self.kitap.bolumler[i]) for i in self.secilen())
        if self.deneme.isChecked():
            sn = min(sn, sesli.DENEME_HARF / HARF_SANIYE)
            self.ozet.setText(f'Deneme · yaklaşık {sure_yaz(sn)}' if sn else 'Bölüm seçilmedi')
        self.yer.setText(f'Hazırlanması yaklaşık {sure_yaz(max(60, sn / 6))} sürer, internet ister. Yarıda kalırsa '
                         'sonra kaldığı yerden devam eder.' if sn else '')


class Pencere(QMainWindow):
    okundu = Signal(int, object, object)      # iş no, kitap, hata
    okunuyor = Signal(int, int, int, bool)
    ses_geldi = Signal(tuple, object, object)  # anahtar, (mp3, zamanlar), hata
    mp3_ilerledi = Signal(int, str)
    mp3_bitti = Signal(int, int, str)          # yazılan, atlanan, hata
    sesli_bitti = Signal(str, str)             # dosya, hata

    def __init__(self):
        super().__init__()
        self.setWindowTitle(f'{AD} {SURUM}')
        self.resize(1180, 820)
        self.setAcceptDrops(True)
        self.ayar = ayar_oku()
        for ad, tur in (('kitaplar', dict), ('duzeltmeler', list)):
            if not isinstance(self.ayar.get(ad), tur):
                self.ayar[ad] = tur()
        self.duzeltici = Duzeltici([])
        self.duzeltme_no = 0            # değişince eski sesler kullanılmaz
        self.acinca_oku = False
        self.bitti = False
        self.belge = QPdfDocument(self)
        self.kitap = self.yol = self.kimlik = None
        self.is_no = 0
        self.cumle = 0
        self.caliyor = False            # kullanıcı okumayı başlattı mı
        self.yuklu = None               # oynatıcıdaki sesin anahtarı
        self.zamanlar = []
        self.sesler = OrderedDict()     # anahtar -> (mp3, zamanlar); yalnız bellekte
        self.istenen = set()
        self.kuyruk = []
        self.kosul = threading.Condition()
        self.mp3_iptal = None           # süren MP3 veya telefona sesli aktarma işi
        self.mp3_klasor = ''

        self.cikis = QAudioOutput(self)
        self.oynatici = QMediaPlayer(self)
        self.oynatici.setAudioOutput(self.cikis)
        self.oynatici.positionChanged.connect(self._konum)
        self.oynatici.mediaStatusChanged.connect(self._ortam)
        self.oynatici.errorOccurred.connect(lambda _, s: self._durdur_hata(f'Ses çalınamadı: {s}'))
        self.tampon = None

        self.uyku_kalan = 0             # saniye; yalnız okurken azalır
        self.uyku_ses = None            # kısılmadan önceki ses düzeyi
        self.uyku_sayac = QTimer(self, interval=1000, timeout=self._uyku_tik)
        self._arayuz()
        self.okundu.connect(self._okundu)
        self.okunuyor.connect(self._okunuyor)
        self.ses_geldi.connect(self._ses_geldi)
        self.mp3_ilerledi.connect(self._mp3_ilerledi)
        self.mp3_bitti.connect(self._mp3_bitti)
        self.sesli_bitti.connect(self._sesli_bitti)
        threading.Thread(target=self._ses_isci, daemon=True).start()
        self.yer_kaydi = QTimer(self, interval=15000, timeout=self._kaydet)
        self.boyut_bekle = QTimer(self, singleShot=True, interval=150, timeout=self._sayfayi_ciz)
        self._etkinlestir()

    # ---- arayüz
    def _dugme(self, yazi, is_, ipucu='', ana=False):
        t = QPushButton(yazi)
        t.clicked.connect(lambda: is_())
        t.setToolTip(ipucu)
        t.setAccessibleName(ipucu or yazi)
        t.setFocusPolicy(Qt.TabFocus)
        if ana:
            t.setObjectName('ana')
        return t

    def _arayuz(self):
        govde = QWidget(objectName='govde')
        self.setCentralWidget(govde)
        d = QVBoxLayout(govde)
        d.setContentsMargins(14, 14, 14, 14)
        d.setSpacing(10)

        s = QHBoxLayout()
        s.addWidget(self._dugme('PDF aç', self.dosya_sec, 'PDF kitap aç (Ctrl+O)'))
        s.addWidget(self._dugme('Kitaplığım', self.kitaplik_ac, 'Açtığınız kitaplar ve kaldığınız yerler'))
        self.baslik = QLabel('Kitap açılmadı', objectName='baslik')
        self.baslik.setMinimumWidth(50)
        s.addWidget(self.baslik, 1)
        self.duzelt_dugme = self._dugme('Kelime düzelt', self.duzelt_ac, 'Yanlış okunan kelimenin okunuşunu değiştir')
        s.addWidget(self.duzelt_dugme)
        self.telefon_dugme = self._dugme('Telefona aktar', self.telefona_aktar,
                                         'Kitabı telefondaki Sesli Kitap için dosya olarak kaydet: doğal sesle veya yalnız yazı')
        s.addWidget(self.telefon_dugme)
        self.mp3_dugme = self._dugme("MP3'e çevir", self.mp3_ac, 'Bölümleri MP3 dosyası olarak kaydet')
        s.addWidget(self.mp3_dugme)
        d.addLayout(s)

        self.serit = QFrame(objectName='serit')
        s = QHBoxLayout(self.serit)
        self.serit_yazi = QLabel()
        s.addWidget(self.serit_yazi)
        self.serit_cubuk = QProgressBar(textVisible=False)
        s.addWidget(self.serit_cubuk, 1)
        self.serit_klasor = self._dugme('Klasörü aç', lambda: QDesktopServices.openUrl(
            QUrl.fromLocalFile(self.mp3_klasor)))
        s.addWidget(self.serit_klasor)
        self.serit_dur = self._dugme('Durdur', self._serit_kapat)
        s.addWidget(self.serit_dur)
        self.serit.hide()
        d.addWidget(self.serit)

        self.tarama_serit = QFrame(objectName='serit')
        s = QHBoxLayout(self.tarama_serit)
        self.tarama_yazi = QLabel()
        s.addWidget(self.tarama_yazi)
        self.tarama_cubuk = QProgressBar(textVisible=False)
        s.addWidget(self.tarama_cubuk, 1)
        s.addWidget(self._dugme('Durdur', self._tarama_durdur, 'Yazıya çevirmeyi durdur'))
        self.tarama_serit.hide()
        d.addWidget(self.tarama_serit)

        bol = QSplitter()
        bol.setHandleWidth(10)
        self.liste = QListWidget()
        self.liste.setWordWrap(True)
        self.liste.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self.liste.setFocusPolicy(Qt.TabFocus)
        self.liste.itemClicked.connect(lambda o: self.git(self.kitap.bolumler[self.liste.row(o)].ilk))
        bol.addWidget(self.liste)
        self.kaydir = QScrollArea()
        self.kaydir.setAlignment(Qt.AlignHCenter | Qt.AlignTop)
        self.kaydir.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self.kaydir.setFocusPolicy(Qt.NoFocus)
        self.sayfa = Sayfa()
        self.sayfa.tiklandi.connect(self.git)
        self.sayfa.kelime_secildi.connect(self.duzelt_ac)
        self.kaydir.setWidget(self.sayfa)
        bol.addWidget(self.kaydir)
        bol.setStretchFactor(1, 1)
        bol.setSizes([300, 850])
        d.addWidget(bol, 1)

        s = QHBoxLayout()
        s.setSpacing(8)
        self.sayfa_geri = self._dugme('‹ Sayfa', lambda: self.sayfa_degis(-1), 'Önceki sayfa (Page Up)')
        self.sayfa_ileri = self._dugme('Sayfa ›', lambda: self.sayfa_degis(1), 'Sonraki sayfa (Page Down)')
        self.geri = self._dugme('« Cümle', lambda: self.cumle_degis(-1), 'Önceki cümle (sol ok)')
        self.ileri = self._dugme('Cümle »', lambda: self.cumle_degis(1), 'Sonraki cümle (sağ ok)')
        self.oynat = self._dugme('Oku', self.oku_durdur, 'Oku veya duraklat (boşluk tuşu)', ana=True)
        self.oynat.setMinimumWidth(120)
        for t in (self.sayfa_geri, self.geri, self.oynat, self.ileri, self.sayfa_ileri):
            s.addWidget(t)
        s.addSpacing(12)
        self.ses_sec = QComboBox()
        for ad, kod in ses.SESLER:
            self.ses_sec.addItem(ad, kod)
        self.ses_sec.setCurrentIndex(max(0, self.ses_sec.findData(self.ayar.get('ses'))))
        self.ses_sec.setFocusPolicy(Qt.TabFocus)
        self.ses_sec.currentIndexChanged.connect(self._ses_degisti)
        s.addWidget(self.ses_sec)
        self.hiz = QSlider(Qt.Horizontal)
        self.hiz.setRange(-5, 10)
        try:
            self.hiz.setValue(int(self.ayar.get('hiz', 0)) // 10)
        except (TypeError, ValueError):
            pass
        self.hiz.setPageStep(1)
        self.hiz.setFixedWidth(130)
        self.hiz.setFocusPolicy(Qt.TabFocus)
        self.hiz.setAccessibleName('Okuma hızı')
        self.hiz_yazi = QLabel()
        self.hiz_yazi.setFixedWidth(62)
        self.hiz_bekle = QTimer(self, singleShot=True, interval=500, timeout=self._ses_degisti)
        self.hiz.valueChanged.connect(lambda: (self._hiz_yaz(), self.hiz_bekle.start()))
        self._hiz_yaz()
        s.addWidget(QLabel('Hız'))
        s.addWidget(self.hiz)
        s.addWidget(self.hiz_yazi)
        self.uyku_sec = QComboBox()
        for ad, dk in UYKU:
            self.uyku_sec.addItem(ad, dk)
        self.uyku_sec.setFocusPolicy(Qt.TabFocus)
        self.uyku_sec.setAccessibleName('Uyku zamanlayıcısı')
        self.uyku_sec.setToolTip('Uyku zamanlayıcısı: seçilen süre dolunca okuma kendiliğinden durur')
        self.uyku_sec.currentIndexChanged.connect(self._uyku_degisti)
        s.addWidget(self.uyku_sec)
        s.addStretch()
        d.addLayout(s)
        self.durum = QLabel('Bir PDF açın veya dosyayı pencereye sürükleyin.', objectName='soluk')
        self.durum.setWordWrap(True)
        d.addWidget(self.durum)

        for tus, is_ in ((Qt.Key_Space, self.oku_durdur), (Qt.Key_Left, lambda: self.cumle_degis(-1)),
                         (Qt.Key_Right, lambda: self.cumle_degis(1)), (Qt.Key_PageUp, lambda: self.sayfa_degis(-1)),
                         (Qt.Key_PageDown, lambda: self.sayfa_degis(1)), (QKeySequence.Open, self.dosya_sec)):
            QShortcut(QKeySequence(tus), self, is_)

    def _hiz_yaz(self):
        self.hiz_yazi.setText(f'{1 + self.hiz.value() / 10:.1f}×'.replace('.', ','))

    def _etkinlestir(self):
        var = self.kitap is not None
        for t in (self.sayfa_geri, self.geri, self.oynat, self.ileri, self.sayfa_ileri):
            t.setEnabled(var)
        self.duzelt_dugme.setEnabled(var)
        self.telefon_dugme.setEnabled(var and self.mp3_iptal is None)
        self.mp3_dugme.setEnabled(var and self.mp3_iptal is None)
        self.oynat.setText('Duraklat' if self.caliyor else 'Oku')

    # ---- kitap açma
    def dragEnterEvent(self, e):
        if any(u.toLocalFile().lower().endswith('.pdf') for u in e.mimeData().urls()):
            e.acceptProposedAction()

    def dropEvent(self, e):
        self.ac(next(u.toLocalFile() for u in e.mimeData().urls() if u.toLocalFile().lower().endswith('.pdf')))

    def dosya_sec(self):
        bas = os.path.dirname(self.yol) if self.yol else QStandardPaths.writableLocation(
            QStandardPaths.DesktopLocation)
        yol, _ = QFileDialog.getOpenFileName(self, 'PDF kitap seç', bas, 'PDF (*.pdf)')
        if yol:
            self.ac(yol)

    def ac(self, yol, oku=False):
        self.duraklat()
        self.acinca_oku = oku
        self._kaydet()
        self.is_no += 1
        no = self.is_no
        self.acilan = os.path.normpath(yol)
        self.durum.setText('Kitap hazırlanıyor…')
        self.tarama_serit.hide()
        self.tarama_bas = None

        def is_():
            try:
                kimlik = kitap_kimligi(yol)
                k = metin.kitap_oku(yol, lambda i, n, t: (t or i % 10 == 0) and self.okunuyor.emit(no, i, n, t),
                                    lambda: self.is_no != no, self._tarama_dosyasi(kimlik))
                if k:
                    self.okundu.emit(no, (k, kimlik), None)
            except Exception as h:
                self.okundu.emit(no, None, h)
        threading.Thread(target=is_, daemon=True).start()

    def _okunuyor(self, no, i, n, taranmis):
        if no != self.is_no:
            return
        if not taranmis:
            self.durum.setText(f'Kitap hazırlanıyor… {i} / {n} sayfa')
            return
        if self.tarama_bas is None:
            self.tarama_bas = i, time.monotonic()
            self.durum.setText('Bu kitap taranmış resimlerden oluşuyor; sayfalar bilgisayarınızda yazıya çevriliyor. '
                               'Bu bekleme yalnızca ilk açılışta olur.')
        ilk, an = self.tarama_bas
        kalan = (time.monotonic() - an) / (i - ilk) * (n - i) if i - ilk >= 5 else 0
        self.tarama_yazi.setText(f'Yazıya çevriliyor: {i} / {n} sayfa'
                                 + (f' · yaklaşık {sure_yaz(kalan)}' if kalan > 30 else ''))
        self.tarama_cubuk.setValue(i * 100 // n)
        self.tarama_serit.show()

    def _tarama_durdur(self):
        self.is_no += 1
        self.tarama_serit.hide()
        self.durum.setText('Durduruldu. Aynı kitabı yeniden açarsanız kaldığı sayfadan sürer.')

    def _okundu(self, no, sonuc, hata):
        if no != self.is_no:
            return
        self.tarama_serit.hide()
        if hata:
            self.durum.setText(str(hata) if isinstance(hata, ValueError) else f'Kitap açılamadı: {hata}')
            return
        self.duraklat()   # beklerken eski kitap yeniden başlatılmış olabilir
        self._kaydet()
        self._ses_sifirla()
        self.sayfa.ayarla(None, None)
        self.sayfa.resim = None
        self.belge.load(self.acilan)
        self.yol = self.acilan
        self.kitap, self.kimlik = sonuc
        self.sayfa.ayarla(self.belge, self.kitap)
        self.baslik.setText(os.path.splitext(os.path.basename(self.yol))[0])
        self.liste.clear()
        for b in self.kitap.bolumler:
            self.liste.addItem(b.ad)
        kayit = self.ayar['kitaplar'].get(self.kimlik) or {}
        self.bitti = bool(kayit.get('bitti'))
        self._duzeltmeleri_kur()
        self.cumle = min(max(0, int(kayit.get('cumle', 0))), len(self.kitap.cumleler) - 1)
        self.ayar['son'] = self.yol
        self._goster(True)
        self._kaydet()
        self._etkinlestir()
        self.durum.setText(('Kaldığınız yerden devam edebilirsiniz. ' if self.cumle else '')
                           + 'Oku düğmesine basın veya sayfada bir cümleye tıklayın.')
        if self.acinca_oku:
            self.oku_durdur()

    def _kaydet(self):
        if self.kimlik:
            harf = [len(c.metin) for c in self.kitap.cumleler]
            self.ayar['kitaplar'][self.kimlik] = {
                'ad': os.path.basename(self.yol), 'yol': self.yol, 'cumle': self.cumle, 'son': int(time.time()),
                'yuzde': sum(harf[:self.cumle]) * 100 // max(1, sum(harf)), 'bitti': self.bitti}
        self.ayar['ses'] = self.ses_sec.currentData()
        self.ayar['hiz'] = self.hiz.value() * 10
        ayar_yaz(self.ayar)

    # ---- sayfa gösterme
    def _sayfayi_ciz(self, no=None):
        if self.kitap:
            self.sayfa.goster(self.sayfa.no if no is None else no, self.kaydir.viewport().width() - 4)

    def resizeEvent(self, e):
        super().resizeEvent(e)
        if hasattr(self, 'boyut_bekle'):
            self.boyut_bekle.start()

    def _goster(self, sayfaya_git=False):
        """Okunan cümleyi boyar. Kullanıcı başka sayfaya bakıyorsa onu yalnız sayfa değişince geri getirir."""
        c = self.kitap.cumleler[self.cumle]
        if sayfaya_git or self.sayfa.vurgu < 0 or self.kitap.cumleler[self.sayfa.vurgu].sayfa != c.sayfa:
            self._sayfayi_ciz(c.sayfa)
        self.sayfa.vurgula(self.cumle)
        y = self.sayfa.vurgu_y()
        if y is not None:
            cubuk, boy = self.kaydir.verticalScrollBar(), self.kaydir.viewport().height()
            if sayfaya_git or not cubuk.value() + 20 <= y <= cubuk.value() + boy * .75:
                QTimer.singleShot(0, lambda: cubuk.setValue(int(y - boy * .25)))
        b = next((i for i, b in enumerate(self.kitap.bolumler) if b.ilk <= self.cumle < b.son), 0)
        if self.liste.currentRow() != b:
            self.liste.setCurrentRow(b)
        if self.caliyor and self.yuklu:
            self._okuma_durumu()

    def _okuma_durumu(self):
        kalan = sum(len(c.metin) for c in self.kitap.cumleler[self.cumle:]) / HARF_SANIYE / (1 + self.hiz.value() / 10)
        uyku = self.uyku_sec.currentData()
        self.durum.setText(f'Okunuyor · sayfa {self.kitap.cumleler[self.cumle].sayfa + 1} / '
                           f'{self.kitap.sayfa_sayisi} · kitabın bitmesine yaklaşık {sure_yaz(kalan)}'
                           + (' · uyku: bölüm bitince duracak' if uyku == -1 else
                              f' · uyku: {sure_yaz(self.uyku_kalan)} sonra duracak' if uyku else ''))

    def sayfa_degis(self, yon):
        if self.kitap:
            no = min(max(0, self.sayfa.no + yon), self.kitap.sayfa_sayisi - 1)
            self._sayfayi_ciz(no)
            self.kaydir.verticalScrollBar().setValue(0)
            if not self.caliyor:
                self.durum.setText(f'Sayfa {no + 1} / {self.kitap.sayfa_sayisi} · '
                                   'Buradan okutmak için bir cümleye tıklayın.')

    # ---- okuma
    def _anahtar(self, parca):
        return self.is_no, parca, self.ses_sec.currentData(), self.hiz.value() * 10, self.duzeltme_no

    def _iste(self, anahtarlar):
        """Kuyruğu verilen sırayla değiştirir; eskiden istenip artık gerekmeyenler düşer."""
        with self.kosul:
            self.kuyruk = [(a, self.duzeltici.parca(self.kitap.parcalar[a[1]])) for a in anahtarlar if a not in self.sesler]
            self.kosul.notify()

    def _ses_isci(self):
        while True:
            with self.kosul:
                while not self.kuyruk:
                    self.kosul.wait()
                a, p = self.kuyruk[0]

            def birak():
                return not any(x[0] == a for x in list(self.kuyruk))
            sonuc = hata = None
            try:
                mp3, kelimeler = ses.seslendir(p.metin, a[2], a[3], birak)
                sonuc = mp3, ses.cumle_zamanlari(p.metin, p.baslar, kelimeler)
            except ses.Iptal:
                continue
            except Exception as h:
                hata = h
            with self.kosul:
                self.kuyruk = [] if hata else [x for x in self.kuyruk if x[0] != a]
            self.ses_geldi.emit(a, sonuc, hata)

    def _ses_geldi(self, a, sonuc, hata):
        if a[0] != self.is_no:
            return
        if sonuc:
            self.sesler[a] = sonuc
            while len(self.sesler) > 8:
                self.sesler.popitem(last=False)
        if not self.caliyor:
            return
        gereken = self._anahtar(self.kitap.parca_no(self.cumle))
        if self.yuklu is None and gereken == a:
            if hata:
                self._durdur_hata('Ses alınamadı. İnternet bağlantınızı kontrol edip yeniden Oku düğmesine basın.')
            else:
                self._cal()

    def _cal(self):
        """Bulunulan cümleyi çalar; sesi hazır değilse ister, gelince _ses_geldi yeniden çağırır."""
        p = self.kitap.parca_no(self.cumle)
        a = self._anahtar(p)
        self._iste([self._anahtar(i) for i in range(p, min(p + 3, len(self.kitap.parcalar)))])
        if a not in self.sesler:
            self._ses_bosalt()
            self.durum.setText('Ses hazırlanıyor…')
            return
        self.sesler.move_to_end(a)
        mp3, zamanlar = self.sesler[a]
        if self.yuklu != a:
            self._ses_bosalt()
            self.zamanlar = zamanlar
            self.tampon = QBuffer(self)
            self.tampon.setData(QByteArray(mp3))
            self.tampon.open(QIODevice.ReadOnly)
            self.oynatici.setSourceDevice(self.tampon, QUrl('parca.mp3'))
            self.yuklu = a
        self.oynatici.setPosition(self.zamanlar[self.cumle - self.kitap.parcalar[p].ilk])
        self.oynatici.play()
        self._goster()

    def _ses_bosalt(self):
        self.yuklu = None
        self.oynatici.stop()
        self.oynatici.setSource(QUrl())
        if self.tampon:
            self.tampon.close()
            self.tampon.deleteLater()
            self.tampon = None

    def _ses_sifirla(self):
        self._iste([])
        self.sesler.clear()
        self._ses_bosalt()

    def _konum(self, ms):
        if not (self.caliyor and self.yuklu) or self.oynatici.playbackState() != QMediaPlayer.PlayingState:
            return
        i = max((n for n, z in enumerate(self.zamanlar) if z <= ms + 60), default=0)
        yeni = self.kitap.parcalar[self.yuklu[1]].ilk + i
        if yeni > self.cumle:   # aramadan hemen sonra gelen eski konum geri götürmesin
            self.cumle = yeni
            self._goster()

    def _ortam(self, durum):
        if durum != QMediaPlayer.EndOfMedia or not (self.caliyor and self.yuklu):
            return
        sonraki = self.yuklu[1] + 1
        if sonraki >= len(self.kitap.parcalar):
            self.bitti = True
            self.duraklat()
            self.cumle = 0
            self._goster(True)
            self._kaydet()
            self.durum.setText('Kitap bitti.')
            return
        self.cumle = self.kitap.parcalar[sonraki].ilk
        if self.uyku_sec.currentData() == -1 and any(b.ilk == self.cumle for b in self.kitap.bolumler):
            self._uyku_durdur()
            return
        # Oynatıcının kendi olayı içinde kaynağı değiştirmek takılmaya yol açabilir.
        QTimer.singleShot(0, lambda: self.caliyor and self._cal())

    def _basladi(self):
        self.caliyor = True
        self.bitti = False
        self.yer_kaydi.start()
        if self.uyku_sec.currentData() > 0:
            self.uyku_sayac.start()

    def oku_durdur(self):
        if not self.kitap:
            return
        if self.caliyor:
            self.duraklat()
            self.durum.setText('Duraklatıldı. Kaldığınız yer kaydedildi.')
        else:
            self._basladi()
            self._etkinlestir()
            if self.yuklu == self._anahtar(self.kitap.parca_no(self.cumle)):
                self.oynatici.play()
                self._goster(True)
            else:
                self._cal()

    def duraklat(self):
        if not self.caliyor:
            return
        self.caliyor = False
        self.yer_kaydi.stop()
        self.uyku_sayac.stop()
        self.oynatici.pause()
        self._ses_geri()
        self._iste([])
        self._kaydet()
        self._etkinlestir()

    def _durdur_hata(self, yazi):
        self.duraklat()
        self._ses_bosalt()
        self.durum.setText(yazi)

    def git(self, cumle):
        """Seçilen cümleden okumaya başlar."""
        self.cumle = cumle
        self._basladi()
        self._etkinlestir()
        self._goster(True)
        self._cal()

    def cumle_degis(self, yon):
        if self.kitap:
            yeni = min(max(0, self.cumle + yon), len(self.kitap.cumleler) - 1)
            if self.caliyor:
                self.git(yeni)
            else:
                self.cumle = yeni
                self._ses_bosalt()
                self._goster(True)

    def _ses_degisti(self):
        self._kaydet()
        if self.caliyor:
            self._cal()

    # ---- uyku zamanlayıcısı
    def _uyku_degisti(self):
        self.uyku_kalan = max(0, self.uyku_sec.currentData()) * 60
        self._ses_geri()
        if self.uyku_kalan and self.caliyor:
            self.uyku_sayac.start()
        else:
            self.uyku_sayac.stop()
        if self.caliyor and self.yuklu:
            self._okuma_durumu()

    def _ses_geri(self):
        if self.uyku_ses is not None:
            self.cikis.setVolume(self.uyku_ses)
            self.uyku_ses = None

    def _uyku_tik(self):
        if not self.yuklu:      # ses beklenirken süre işlemesin
            return
        self.uyku_kalan -= 1
        if self.uyku_kalan <= 0:
            self._uyku_durdur()
            return
        if self.uyku_kalan < KISILMA:
            if self.uyku_ses is None:
                self.uyku_ses = self.cikis.volume()
            self.cikis.setVolume(self.uyku_ses * self.uyku_kalan / KISILMA)
        self._okuma_durumu()

    def _uyku_durdur(self):
        self.duraklat()
        self.uyku_sec.setCurrentIndex(0)
        self._goster(True)
        self.durum.setText('Uyku zamanlayıcısı okumayı durdurdu. Kaldığınız yer kaydedildi.')

    # ---- kelime düzeltme
    def _duzeltmeleri_kur(self):
        self.duzeltici = Duzeltici([k for k in self.ayar['duzeltmeler'] if k.get('kitap') in (None, self.kimlik)])
        self.duzeltme_no += 1

    def duzelt_ac(self, kelime=''):
        if not self.kitap:
            return
        okuyordu = self.caliyor
        self.duraklat()
        w = DuzeltPenceresi(self, self.ayar['duzeltmeler'], self.kimlik, bool(self.kitap.taranmis),
                            self.ses_sec.currentData(), kelime)
        w.exec()
        if w.kurallar != self.ayar['duzeltmeler']:
            self.ayar['duzeltmeler'] = w.kurallar
            self._duzeltmeleri_kur()
            self._kaydet()
        w.deleteLater()
        if okuyordu:
            self.oku_durdur()

    # ---- kitaplık
    def kitaplik_ac(self):
        self._kaydet()
        w = KitaplikPenceresi(self, self.ayar['kitaplar'], self.kimlik)
        w.exec()
        for k in w.cikarilan:
            try:
                os.remove(self._tarama_dosyasi(k))
            except OSError:
                pass
            sesli.sil(self._birikim(k))
        if w.cikarilan:
            self._kaydet()
        secilen = w.secilen
        w.deleteLater()
        if secilen:
            self.kitaptan_oku(secilen)

    def _tarama_dosyasi(self, kimlik):
        return os.path.join(VERI, 'taranmis', kimlik + '.json')

    def kitaptan_oku(self, kimlik):
        if kimlik == self.kimlik:
            if not self.caliyor:
                self.oku_durdur()
            return
        k = self.ayar['kitaplar'][kimlik]
        yol = k.get('yol') or ''
        if not os.path.isfile(yol):
            yol, _ = QFileDialog.getOpenFileName(
                self, f'"{k.get("ad", "")}" yerinde bulunamadı, dosyayı gösterin',
                QStandardPaths.writableLocation(QStandardPaths.DesktopLocation), 'PDF (*.pdf)')
        if yol:
            self.ac(yol, True)

    # ---- telefona aktarma
    def _birikim(self, kimlik):
        return os.path.join(VERI, 'sesli', kimlik)

    def telefona_aktar(self):
        k = QMessageBox(self)
        k.setWindowTitle('Telefona aktar')
        k.setText('Kitap telefonda nasıl okunsun?')
        k.setInformativeText(
            f'Doğal sesle: {self.ses_sec.currentText()} sesi dosyaya kaydedilir. Telefona ses uygulaması gerekmez, '
            'pili az harcar. Hazırlanması zaman alır, dosya büyük olur.\n\n'
            'Yalnız yazı: Hemen hazır olur, dosya küçüktür. Telefon kendi sesiyle okur.')
        dogal = k.addButton('Doğal sesle', QMessageBox.AcceptRole)
        yazi = k.addButton('Yalnız yazı', QMessageBox.ActionRole)
        k.addButton('Vazgeç', QMessageBox.RejectRole)
        k.setDefaultButton(dogal)
        k.exec()
        secilen = k.clickedButton()
        k.deleteLater()
        if secilen is yazi:
            self.telefona_yazi()
        elif secilen is dogal:
            w = SesliPenceresi(self, self.kitap, self.ses_sec.currentText())
            if w.exec() == QDialog.Accepted:
                self.telefona_sesli(w.secilen(), w.deneme.isChecked())
            w.deleteLater()

    def _telefon_yolu(self, ad):
        yol, _ = QFileDialog.getSaveFileName(
            self, 'Telefon için kaydet', os.path.join(QStandardPaths.writableLocation(
                QStandardPaths.DesktopLocation), ses.dosya_adi(ad) + '.skitap'), 'Sesli Kitap dosyası (*.skitap)')
        return yol if not yol or yol.lower().endswith('.skitap') else yol + '.skitap'

    def telefona_sesli(self, secilen, deneme):
        """Seçili bölümleri ana pencerede seçili sesle kaydeder; ilerleme üst şeritte görünür."""
        kitap, ad, kod = self.kitap, self.baslik.text(), self.ses_sec.currentData()
        yol = self._telefon_yolu(ad + (' - deneme' if deneme else ' - sesli'))
        if not yol:
            return
        bolumler = [kitap.bolumler[n] for n in secilen]
        parcalar = [self.duzeltici.parca(p) for b in bolumler for p in kitap.parcalar if b.ilk <= p.ilk < b.son]
        butun = len(parcalar) == len(kitap.parcalar)
        if deneme:
            parcalar = sesli.kisalt(parcalar)
        toplam, biten, kok = sum(len(p.metin) for p in parcalar) or 1, [0], self._birikim(self.kimlik)
        iptal = self.mp3_iptal = threading.Event()
        self._serit_ac('Telefon için seslendiriliyor…', os.path.dirname(yol))
        basla = time.monotonic()
        yeni = [0]

        def ilerle(n):
            biten[0] += n
            yuzde = biten[0] * 100 // toplam
            gecen = time.monotonic() - basla
            # Önceden hazır olan parçalar bir anda geçer; kalan süre ancak yeni parçalardan anlaşılır.
            yeni[0] += n if gecen > 2 else 0
            kalan = (toplam - biten[0]) * gecen / yeni[0] if yeni[0] > 3000 else 0
            self.mp3_ilerledi.emit(yuzde, f'Telefon için: %{yuzde}' + (f' · kalan {sure_yaz(kalan)}' if kalan > 60 else ''))

        def is_():
            hata = ''
            try:
                b = sesli.Birikim(kok)
                sesli.hazirla(parcalar, kod, b, iptal.is_set, ilerle)
                sesli.yaz(yol, kitap, ad, parcalar, kod, b)
                if butun and not deneme:
                    b.sil()
            except ses.Iptal:
                hata = 'durduruldu'
            except OSError as h:
                hata = f'dosya yazılamadı ({h.strerror})' if h.filename or h.errno == 28 else 'internet bağlantısı koptu'
            except ValueError as h:
                hata = str(h)
            except Exception:
                hata = 'ses alınamadı, internet bağlantısını kontrol edin'
            self.sesli_bitti.emit(yol, hata)
        threading.Thread(target=is_, daemon=True).start()

    def _sesli_bitti(self, yol, hata):
        if hata:
            self._serit_bitir(f'Telefona aktarma yarım kaldı: {hata}. Yeniden başlatırsanız kaldığı yerden sürer.')
        else:
            self._serit_bitir(f'Hazır: {os.path.basename(yol)} ({max(1, round(os.path.getsize(yol) / 1e6))} MB). Telefona '
                              'gönderip Sesli Kitap\'ta "Kitap ekle" ile seçin.')

    def telefona_yazi(self):
        ad = self.baslik.text()
        yol = self._telefon_yolu(ad)
        if not yol:
            return
        try:
            metin.telefona_yaz(self.kitap, ad, yol)
        except OSError as h:
            QMessageBox.warning(self, AD, f'Dosya kaydedilemedi: {h.strerror}')
            return
        QMessageBox.information(self, AD, f'Kaydedildi:\n{os.path.normpath(yol)}\n\nBu dosyayı telefona gönderin '
                                've telefondaki Sesli Kitap\'ta "Kitap ekle" ile seçin.')

    # ---- MP3
    def mp3_ac(self):
        ad = ses.dosya_adi(self.baslik.text())
        kok = self.ayar.get('mp3_kok') or os.path.join(
            QStandardPaths.writableLocation(QStandardPaths.MusicLocation), AD)
        w = Mp3Penceresi(self, self.kitap, os.path.normpath(os.path.join(kok, ad)), self.hiz.value() * 10)
        if w.exec() == QDialog.Accepted:
            self.ayar['mp3_kok'] = os.path.dirname(w.klasor)
            self._kaydet()
            self.mp3_baslat(w.secilen(), w.klasor)

    def mp3_baslat(self, secilen, klasor):
        kitap, album = self.kitap, self.baslik.text()
        kod, hiz = self.ses_sec.currentData(), self.hiz.value() * 10
        isler = []
        for n in secilen:
            b = kitap.bolumler[n]
            isler.append((n + 1, b.ad, [self.duzeltici.parca(p) for p in kitap.parcalar if b.ilk <= p.ilk < b.son]))
        toplam = sum(len(p.metin) for _, _, ps in isler for p in ps) or 1
        self.mp3_iptal = threading.Event()
        iptal = self.mp3_iptal
        self._serit_ac("MP3'e çevriliyor…", klasor)

        def is_():
            yazilan = atlanan = biten = 0
            hata = ''
            try:
                os.makedirs(klasor, exist_ok=True)
                for sira, (no, ad, parcalar) in enumerate(isler, 1):
                    temiz = ses.re.sub(r'^\d+\s*\.\s*', '', ad)
                    yol = os.path.join(klasor, f'{no:02d} - {ses.dosya_adi(temiz)}.mp3')
                    etiket = f'MP3: {sira} / {len(isler)} · {temiz[:45]}'
                    self.mp3_ilerledi.emit(biten * 100 // toplam, etiket)
                    if os.path.exists(yol):
                        atlanan += 1
                        biten += sum(len(p.metin) for p in parcalar)
                        continue

                    def ilerle(n):
                        nonlocal biten
                        biten += n
                        self.mp3_ilerledi.emit(biten * 100 // toplam, etiket)
                    ses.mp3_yaz(yol, parcalar, temiz, album, no, kod, hiz, iptal.is_set, ilerle)
                    yazilan += 1
            except ses.Iptal:
                hata = 'durduruldu'
            except OSError as h:
                hata = (f'dosya yazılamadı ({h.strerror})' if h.filename else
                        'internet bağlantısı koptu')
            except Exception:
                hata = 'ses alınamadı, internet bağlantısını kontrol edin'
            self.mp3_bitti.emit(yazilan, atlanan, hata)
        threading.Thread(target=is_, daemon=True).start()

    def _serit_ac(self, yazi, klasor):
        self.mp3_klasor = klasor
        self.serit_yazi.setText(yazi)
        self.serit_cubuk.setValue(0)
        self.serit_cubuk.show()
        self.serit_dur.setText('Durdur')
        self.serit_dur.setEnabled(True)
        self.serit.show()
        self._etkinlestir()

    def _serit_bitir(self, yazi):
        self.mp3_iptal = None
        self.serit_yazi.setText(yazi)
        self.serit_cubuk.hide()
        self.serit_dur.setText('Kapat')
        self.serit_dur.setEnabled(True)
        self._etkinlestir()

    def _mp3_ilerledi(self, yuzde, yazi):
        self.serit_cubuk.setValue(yuzde)
        self.serit_yazi.setText(yazi)

    def _mp3_bitti(self, yazilan, atlanan, hata):
        yazi = f'{yazilan} MP3 kaydedildi' + (f', zaten olan {atlanan} dosya atlandı' if atlanan else '')
        if hata:
            yazi = f'MP3 yarım kaldı: {hata}. {yazi}. Yeniden başlatırsanız kalan bölümlerden sürer.'
        self._serit_bitir(yazi)

    def _serit_kapat(self):
        if self.mp3_iptal:
            self.mp3_iptal.set()
            self.serit_dur.setEnabled(False)
        else:
            self.serit.hide()

    def closeEvent(self, e):
        if self.mp3_iptal:
            c = QMessageBox.question(self, AD, "Seslendirme sürüyor. Kapatırsanız durur; biten kısımlar kalır.\n\n"
                                     'Program kapatılsın mı?')
            if c != QMessageBox.Yes:
                e.ignore()
                return
        if self.mp3_iptal:
            self.mp3_iptal.set()
        self.duraklat()
        self._ses_bosalt()
        self._kaydet()
        self.is_no += 1
        e.accept()


def kendini_dene(yol, sonuc):
    """Derlenmiş exe'yi sınar: PDF'i açar, sessizce okur, ikinci cümleye geçince sonucu yazar."""
    w = Pencere()
    w.cikis.setVolume(0)
    w.ac(yol)
    kalan = [600]

    def bak():
        kalan[0] -= 1
        if w.kitap and not w.caliyor and kalan[0] > 0 and w.cumle == 0 and 'alınamadı' not in w.durum.text():
            w.oku_durdur()
        tamam = w.cumle >= 1
        if tamam or kalan[0] <= 0 or 'alınamadı' in w.durum.text():
            with open(sonuc, 'w', encoding='utf-8') as f:
                f.write(('TAMAM ' if tamam else 'HATA ') + w.durum.text())
            w.close()
            QApplication.exit(0 if tamam else 1)
    w.deneme = QTimer(w, interval=100, timeout=bak)
    w.deneme.start()


def main():
    app = QApplication(sys.argv)
    app.setStyle('Fusion')
    app.setStyleSheet(TEMA)
    app.setWindowIcon(QIcon(kaynak('ikon.ico')))
    if len(sys.argv) == 4 and sys.argv[1] == '--dene':
        kendini_dene(*sys.argv[2:])
        return app.exec()
    w = Pencere()
    w.show()
    yol = next((a for a in sys.argv[1:] if a.lower().endswith('.pdf')), w.ayar.get('son'))
    if yol and os.path.isfile(yol):
        w.ac(yol)
    return app.exec()


if __name__ == '__main__':
    sys.exit(main())
