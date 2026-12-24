# Canlı Ada

Android için kameranın etrafında yaşayan hareketli ada: bildirimler, müzik, şarj, zamanlayıcı, arama, indirme, mikrofon ve daha fazlası.

## Kurulum

[Sürümler](https://github.com/mrrt2014/canli-ada/releases) sayfasından son APK'yı indirip kur. Uygulama açılınca İzinler ekranındaki izinleri ver (erişilebilirlik, bildirim erişimi, pil kısıtlaması yok).

Uygulama açılışta ve günde bir kez bu sayfadaki son sürümü denetler, yenisi varsa indirip kurulum ekranını açar.

## Derleme

Ubuntu üzerinde: `apt install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23`, sonra `bash build.sh`.

İmza anahtarı bu depoda değil. Güncellemelerin eski sürümün üstüne kurulabilmesi için her sürüm aynı anahtarla imzalanmalı.
