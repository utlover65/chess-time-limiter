# Puzzle Gate (Android)

Counts time spent in the apps you pick. When the total reaches your limit, a chess
puzzle appears over those apps. Solve it to unlock and the timer resets.

## Build and install

1. Install Android Studio.
2. File > Open, and select this `PuzzleGate` folder. Android Studio creates the Gradle wrapper on first sync.
3. Connect your phone with USB debugging on, then press Run. Or use Build > Build APK(s) and install the APK by hand.

## First run

1. Tap **Download 20,000 Lichess puzzles**. This downloads the official compressed puzzle export (roughly 300 MB) once, extracts 20,000 puzzles, and saves them locally. The chess.js rules library is cached locally at the same time. Use Wi-Fi and keep the app open until the download finishes.
2. Tap **Allow usage access** and turn on Puzzle Gate.
2. Tap **Allow display over other apps** and turn it on.
3. Set the minutes, pick board and piece styles, and tick the apps to lock.
4. Tap **Start lock**. A notification shows the service is running.

## Notes

- The time limit is total foreground time across all picked apps. The puzzle covers those apps once the limit is reached. It does not cover the rest of the phone.
- Puzzle Gate imports 20,000 entries from the official Lichess puzzle export. The first move in each Lichess row is the opponent's setup move; the app plays it automatically before presenting the solver's turn.
- The compressed Lichess export is large (roughly 300 MB). The app stores only the extracted 20,000-puzzle JSON collection and chess.js locally; the compressed archive is deleted after import.
- The Lichess puzzle export is released under CC0. Source and format: https://database.lichess.org/#puzzles. Chess.js 0.10.3 is cached locally from cdnjs during setup. Attribution: Lichess puzzle database (CC0); chess.js by Jeff Hlywa (BSD-2-Clause).
- Play Store rejects apps that use these permissions. Sideloading works.
- Some phones (Samsung, Xiaomi and others) block these permissions for sideloaded apps. Look under Settings > Apps > Puzzle Gate > "Restricted settings" and allow it.
- The app was not built or run on a device before delivery. If the build fails, send the error.
