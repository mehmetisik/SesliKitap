-dontobfuscate
# Buraya genel "-dontwarn **" koymayın: eksik sınıf derlemede değil telefonda patlar (1.0-1.2'de PDF hiç açılmadı).
# Yerel PDF kütüphanesi sınıflara ve alanlara adlarıyla ulaşır
-keep class io.legere.pdfiumandroid.** { *; }
-keep class tr.seslikitap.AnaEkran
-keep class tr.seslikitap.Okuyucu
# Yalnız derleme notları (annotation); çalışırken gerekmez
-dontwarn androidx.annotation.**
-dontwarn org.jetbrains.annotations.**
