# Kullanılan açık kaynak parçalar

İndirilen `SesliKitap-X.Y.exe` ve `SesliKitap-Android-X.Y.apk` bu parçaları içerir. LGPL parçaların kaynağı bağlantılardadır; programı değiştirilmiş sürümleriyle `DERLE.bat` ile yeniden derleyebilirsiniz.

| Parça | Nerede | Lisans |
|---|---|---|
| [PdfiumAndroidKt](https://github.com/johngray1965/PdfiumAndroidKt) 1.0.32 | `android/lib`, `android/jni` | Apache 2.0 |
| [PDFium](https://pdfium.googlesource.com/pdfium/) | `android/jni/*/libpdfium.so` | BSD 3-Clause / Apache 2.0 |
| [Kotlin stdlib](https://github.com/JetBrains/kotlin) 2.0.21, [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) 1.8.1 | `android/lib` | Apache 2.0 |
| [edge-tts](https://github.com/rany2/edge-tts) | derlerken indirilir | LGPLv3 (`srt.py`: MIT) |
| [PySide6 / Qt](https://www.qt.io/qt-for-python) | derlerken indirilir | LGPLv3 |
| [FFmpeg](https://ffmpeg.org) | PySide6 ile gelir | LGPLv2.1 |
| [PyInstaller](https://pyinstaller.org) | derlerken indirilir | GPLv2, çıkan program için istisnalı |
| [PyWinRT](https://github.com/pywinrt/pywinrt) | derlerken indirilir | MIT |

`android/lib/pdfiumandroid-1.0.32-yalin.jar` **değiştirilmiş** bir kopyadır: boyut küçülsün diye kullanılmayan sınıflar özgün paketten çıkarıldı, kalanlar aynıdır. Özgün telif bildirimi:

```
Original work Copyright 2015 Bekket McClane
Modified work Copyright 2016 Bartosz Schiller
Modified work Copyright 2023 John Gray
Licensed under the Apache License, Version 2.0
http://www.apache.org/licenses/LICENSE-2.0
```
