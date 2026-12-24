# Canlı Ada

Android için kameranın etrafında yaşayan hareketli ada: bildirimler, müzik, şarj, zamanlayıcı, arama, indirme, mikrofon ve daha fazlası.

## Kurulum

Son APK: [apk/CanliAda.apk](apk/CanliAda.apk). İndirip kur. Uygulama açılınca İzinler ekranındaki izinleri ver (erişilebilirlik, bildirim erişimi, pil kısıtlaması yok).

Uygulama açılışta ve günde bir kez `update.json` dosyasına bakar; `versionCode` yüklü olandan büyükse APK'yı indirip kurulum ekranını açar. Her yeni sürümde `apk/CanliAda.apk` ve `update.json` birlikte güncellenir.

## Derleme

Ubuntu üzerinde: `apt install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23`, sonra `bash build.sh`.

İmza anahtarı bu depoda değil. Güncellemelerin eski sürümün üstüne kurulabilmesi için her sürüm aynı anahtarla imzalanmalı.
