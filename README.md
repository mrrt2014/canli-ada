# Canlı Ada

An animated island for Android that lives around the front camera: notifications, music, charging, timers, calls, downloads, navigation, microphone and camera indicators, and more. The app is available in Turkish, English, German, Spanish and French.

## Install

Latest APK: [apk/CanliAda.apk](apk/CanliAda.apk). Download and install it. When the app opens, grant the permissions on the Permissions screen (accessibility, notification access, no battery restriction).

The app checks `update.json` on launch and once a day. If its `versionCode` is higher than the installed one, it shows what changed and offers to download and install the new APK. Each new version updates `apk/CanliAda.apk`, `update.json` and [CHANGELOG.md](CHANGELOG.md) together.

## Build

On Ubuntu: `apt install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23`, then `bash build.sh`.

The signing key is not in this repository. Every version must be signed with the same key so updates install over the previous version.

## License

Copyright (C) 2026 mrrt2014

Canlı Ada is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. It is distributed without any warranty. See [LICENSE](LICENSE) for the full text.
