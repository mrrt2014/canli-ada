# Canlı Ada changelog

## 4.56

• New "Report a bug" page (Home > Other): pick a topic, describe what happened, optionally add device info and the last crash log, and edit the text in the preview. "Open on GitHub" opens a filled-in issue that you send yourself; Copy and Share are there too. Nothing is sent automatically.
• If the app crashed, the next launch asks once whether you want to report it.

## 4.55

• Long-pressing the island while charging now opens the charging card (the lasting charging activity had no ID, so it couldn't open).

## 4.54

• Camera support in Gemini Live: when Live turns the camera on, a small camera icon appears by the ring, the card says "Live on · camera", and the camera has its own button (mic, camera, end, screen share).
• While Gemini or Live is on, the separate mic and camera rings no longer show.

## 4.53

• The Gemini ring no longer replaces other activities: if music, navigation, a timer or similar is showing, it stays, and the Gemini ring sits on top of it around the camera. You can turn this off on the Gemini page.

## 4.52

• A maroon ring for screen sharing and recording: it draws itself clockwise from the top, then a tab opens on its right with the sharing app's logo for the time you set. Color and time are on the Screen sharing page.
• Every ring now opens by winding clockwise from the top and closes by winding back (to the left) to the top.
• Hey Google: the panel is also caught from the Gemini/Google app's window events and the microphone, so the ring should show even when the panel isn't in the window list.

## 4.51

• Gemini ring fixed: the Hey Google panel is now found by checking every window (before, only the foreground app was checked, so the panel was never caught).
• After an update the "updated" window shows reliably, the island notice is based on the version, and the app reopens by itself.
• Updating asks for notification permission, and the install window says the scan can take a few minutes.

## 4.50

• Wider 3D view for transit: the camera sits further back and higher.
• Transit vehicles are separate now: bus, metrobus, tram, metro, train and ferry. The vehicle is read from the notification or picked by hand, and each one has its own color.
• Rails and sleepers for metro and train, sea and wake for the ferry.
• Mode and vehicle clues work in Turkish, English, German, Spanish and French notifications.

## 4.49

• Travel mode in navigation is Auto by default again: no question at the start (you can still pick "Ask first" on the page).
• Transit is recognised better: clues like bus, metro, ferry, stop, line, platform, board and get off.

## 4.48

• In-app updates show a progress window with the download percentage and install status.
• When the install finishes, Canlı Ada reopens by itself, with an "updated" notification and a short notice on the island.
• On Android 12 and later, updates install without the confirmation window when the system allows it.

## 4.47

• When navigation starts, the island first asks "How are you getting there?": car, walking, bike or transit. It carries on once you pick, or with its guess after 20 seconds. You can turn this off or fix the mode on the Navigation page.

## 4.46

• Walking navigation is no longer mistaken for driving: if the notification has no clue word, speed is worked out from the arrival time and remaining distance, and walking speed picks walking.

## 4.45

• Travel modes in navigation: car, walking, bike and transit. The mode is read from the notification, or you can fix it.
• Auto scene: the scene changes with the travel mode. New Park scene.
• Each mode has its own settings (look, color, scene, road color) that fold open when you tap the heading.
• Walker, cyclist, bus and tram models.
• The scene stops when you stop: if the distance doesn't change for a while, the road and trees slow down and stop, and flow again when you move.

## 4.44

• Gemini's small view is now just the ring around the camera; the long empty black pill is gone.
• New options on the Gemini page: ring colors (Google, Gemini, accent), color flow speed, draw-in from the top, glow, "Sharing screen" text or a small dot, showing for Hey Google and Live separately, and opening Gemini or the card on a single tap.

## 4.43

• Gemini support: when Hey Google or Gemini opens and during Gemini Live, a ring in Google colors draws itself around the camera from the top and its colors flow in places.
• Tap to open Gemini; hold for microphone, end and screen sharing buttons.
• While the screen is shared, the island shows "Sharing screen".

## 4.42

• Navigation stays in front: notifications during directions no longer replace the island. They show as a small strip below the navigation or stack in a counter to the right of the island; pick on the Navigation page.
• Navigation shows in front of music and other activities (calls still come first).

## 4.41

• The navigation scene is now real 3D: the car, spinning wheels, road, trees, lamps and buildings are drawn with lighting and shading.
• The car now drives forward (road lines and scenery flow toward the car).
• If an update can't install, Android's installer opens; if the app crashes, the reason is saved.

## 4.40

• 3D view on the navigation card: car, road and the next turn. Pick the car shape and color, the scene and the road color.
• The navigation card stays open after a long press and closes when you swipe up.
• The Open button is gone from big cards: tap the card to open the app.
• Swiping in music slides the cover and song across (small and big card).
• An app's activity hides from the island while that app is open (e.g. music while Spotify is open).
• On incoming calls the ring spins and the island pulses; both are adjustable.

## 4.39

• In-app updates now install through Android's install session, so restricted settings and accessibility shouldn't reset with later updates.

## 4.38

• Long press is more reliable: the card opens even if your finger moves a little or the island grows meanwhile.
• The island doesn't move while your finger is on it.

## 4.37

• Each version now shows what changed: in the update prompt and the first time you open the new version.
• The Updates page shows this version's changes.

## 4.36

• Language choice on first launch: Türkçe, English, Deutsch, Español, Français. Change it on the General page.
• Navigation: while apps like Google Maps or Waze give directions, the island shows the next turn and distance.
