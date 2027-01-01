@echo off
rem Ilk seferde .venv kurulur ve gereken parcalar indirilir (internet ister). Gereken: Python 3.10 veya ustu
cd /d "%~dp0"
if exist .venv\Scripts\python.exe goto hazir
where python >nul 2>nul
if errorlevel 1 (
  echo Python bulunamadi. https://www.python.org/downloads/ adresinden kurun,
  echo kurulumda "Add python.exe to PATH" kutusunu isaretleyin ve bu dosyayi yeniden calistirin.
  if "%~1"=="" pause
  exit /b 1
)
python -m venv --system-site-packages .venv
if errorlevel 1 exit /b 1
:hazir
.venv\Scripts\python -c "import PySide6.QtPdf, PySide6.QtMultimedia, PyInstaller, edge_tts, winrt.windows.media.ocr" 2>nul || .venv\Scripts\python -m pip install PySide6 pyinstaller edge-tts winrt-runtime winrt-Windows.Media.Ocr winrt-Windows.Graphics.Imaging winrt-Windows.Storage.Streams winrt-Windows.Globalization winrt-Windows.Foundation winrt-Windows.Foundation.Collections
if errorlevel 1 goto hata
.venv\Scripts\python -m PyInstaller --noconfirm --onefile --windowed --name SesliKitap ^
  --icon "%~dp0src\ikon.ico" --add-data "%~dp0src\ikon.ico;." --collect-data certifi --collect-submodules winrt ^
  --exclude-module numpy --exclude-module PIL --exclude-module tkinter ^
  --exclude-module PySide6.QtQml --exclude-module PySide6.QtQuick --exclude-module PySide6.QtWebEngineCore ^
  --distpath Program --workpath "%TEMP%\SesliKitap-derleme" --specpath "%TEMP%\SesliKitap-derleme" src\uygulama.py
if errorlevel 1 goto hata
echo Tamam: Program\SesliKitap.exe
exit /b 0
:hata
echo Derleme tamamlanamadi. Internet baglantisini kontrol edip yeniden deneyin.
if "%~1"=="" pause
exit /b 1
