# StageMic Web PWA (All Devices — Deploy on Vercel)

Standalone, zero-build Progressive Web App for **Android, iPhone/iPad, Windows, Mac, and Chromebook** browsers. Leaves the native Android/iOS mobile app completely untouched.

## Deploy on Vercel (1 Minute)
1. In Vercel, click **Add New → Project** and import **`OsimFaith/stagemic`**.
2. Set **Root Directory** to **`web-pwa`**.
3. Leave **Framework Preset** as **Other** (no Build Command, no Output Directory needed).
4. Click **Deploy** — Vercel gives you a live HTTPS URL (required for `getUserMedia` mic access & PWA install!).

## Local Preview
```powershell
python -m http.server 8080 --directory web-pwa
# Open http://localhost:8080
```

## Browser Notes
- **Best sound & lowest delay:** Plug in a **3.5 mm AUX cable** or headphones (Classic Bluetooth adds ~180–300 ms delay).
- **Lyrics on mobile:** Use the built-in **`Karaoke Video`** button to load a YouTube link on the same screen so your browser doesn't pause the microphone when switching apps.
- **AUX/TRRS mic picker:** Open **Fine Tune → Microphone Input** if a cable overrides your built-in mic.
- **iOS Safari:** Keep the screen open while singing (Safari suspends `AudioContext` when locked or backgrounded).
