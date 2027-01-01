"""Kitaplığım: daha önce açılan kitaplar ve ne kadarının dinlendiği."""
import os
import time

from PySide6.QtCore import Qt
from PySide6.QtWidgets import (QDialog, QFrame, QHBoxLayout, QLabel, QMessageBox, QProgressBar, QPushButton,
                               QScrollArea, QVBoxLayout, QWidget)


def durum_yaz(k):
    yazi = ('Bitti' if k.get('bitti') else f'%{k["yuzde"]} dinlendi' if isinstance(k.get('yuzde'), int)
            else 'Ne kadar dinlendiği, kitap açılınca görünür')
    try:
        yazi += time.strftime(' · son açılış %d.%m.%Y', time.localtime(k['son']))
    except (KeyError, TypeError, ValueError, OSError):
        pass
    if k.get('yol') and not os.path.isfile(k['yol']):
        yazi += ' · dosya yerinde yok'
    return yazi


class KitaplikPenceresi(QDialog):
    def __init__(self, ust, kitaplar, acik):
        super().__init__(ust)
        self.setWindowTitle('Kitaplığım')
        self.resize(680, 560)
        self.kitaplar, self.acik = kitaplar, acik
        self.secilen, self.cikarilan = None, []
        d = QVBoxLayout(self)
        d.setContentsMargins(18, 18, 18, 18)
        d.setSpacing(12)
        d.addWidget(QLabel('Kitaplığım', objectName='baslik'))
        self.alan = QScrollArea(widgetResizable=True)
        self.alan.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        d.addWidget(self.alan, 1)
        t = QPushButton('Kapat')
        t.setAutoDefault(False)
        t.clicked.connect(self.reject)
        d.addWidget(t, 0, Qt.AlignRight)
        self._doldur()

    def _doldur(self):
        ic = QWidget()
        d = QVBoxLayout(ic)
        d.setSpacing(8)
        self.satirlar = {}
        sirali = sorted(self.kitaplar.items(), key=lambda x: -(x[1].get('son') or 0))
        for kimlik, k in sirali:
            f = QFrame(objectName='kart')
            s = QHBoxLayout(f)
            s.setContentsMargins(12, 10, 12, 10)
            y = QVBoxLayout()
            ad = QLabel(os.path.splitext(str(k.get('ad', 'Adsız')))[0])
            ad.setTextFormat(Qt.PlainText)
            ad.setWordWrap(True)
            y.addWidget(ad)
            y.addWidget(QLabel(durum_yaz(k), objectName='soluk'))
            c = QProgressBar(textVisible=False)
            c.setValue(100 if k.get('bitti') else k['yuzde'] if isinstance(k.get('yuzde'), int) else 0)
            y.addWidget(c)
            s.addLayout(y, 1)
            dinle = QPushButton('Dinle', objectName='ana')
            dinle.setAutoDefault(False)
            dinle.setToolTip('Kaldığınız yerden okumaya başlar')
            dinle.clicked.connect(lambda _=0, x=kimlik: self._sec(x))
            s.addWidget(dinle)
            cikar = QPushButton('Çıkar')
            cikar.setAutoDefault(False)
            cikar.setEnabled(kimlik != self.acik)
            cikar.setToolTip('Şu an açık olan kitap çıkarılamaz' if kimlik == self.acik else 'Listeden çıkar')
            cikar.clicked.connect(lambda _=0, x=kimlik: self._cikar(x))
            s.addWidget(cikar)
            self.satirlar[kimlik] = dinle, cikar
            d.addWidget(f)
        if not sirali:
            d.addWidget(QLabel('Henüz kitap yok. Açtığınız her PDF burada görünür.', objectName='soluk'))
        d.addStretch()
        self.alan.setWidget(ic)

    def _sec(self, kimlik):
        self.secilen = kimlik
        self.accept()

    def _cikar(self, kimlik):
        if QMessageBox.question(
                self, 'Kitaplığım', f'"{self.kitaplar[kimlik].get("ad", "")}" listeden çıkarılsın mı?\n\nKaldığınız yer '
                'silinir. PDF dosyanıza ve MP3\'lere dokunulmaz.') == QMessageBox.Yes:
            del self.kitaplar[kimlik]
            self.cikarilan.append(kimlik)
            self._doldur()
