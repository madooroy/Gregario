# Gregario changes

Release when "Next release" has 5–10 items: bump versionName/versionCode in app/build.gradle, copy the list into
docs/release-notes.md, then push the tag (vX.Y.Z-test, then vX.Y.Z once ridden).

## Next release

1. Update notice reads "New version 0.1.2 available (test build)", not "0.1.2-test … (test build)".
2. The intervals.icu sign-in page clears its web files when it closes (about 40 MB on the Bike+).
3. Normalized power, TSS and IF stay right when the bike data comes in late (a late reading counted as one second).
4. A long free ride is no longer labelled an FTP test (only a 20-minute free-ride effort after a warm-up is).
5. Sharing the ride file twice in a row no longer removes the first copy before the receiving app has read it.
6. A ramp test no longer ends when the bike data drops out for a few seconds (a real drop in cadence ends it, and so does data gone for over 10 seconds).
7. During a workout the screen stays on, so the tablet can't fall asleep mid-ride away from a Peloton class (paused, for 10 minutes).
8. After a crash or a forced close, a SmartSpin2K is told to let go if Gregario held it within the last 10 minutes, however long the ride was.
9. A ride intervals.icu refuses still goes to Strava.
10. When a workout ends, Gregario lets go of Grupetto completely, so Zwift or another app can take the bike with the panel still open.
11. A false start no longer marks today's workout as done: a ride under half the workout uploads on its own, and the workout stays in the list.
12. Grupetto losing its own bike data is no longer taken for a turn of the resistance knob: the workout pauses instead.
13. The ride draft saved every minute is built in the background, so the panel no longer stalls for a moment.

## 0.1.1-test (Nov 27, 2026)

- About & updates opens in Gregario: version, update status, Check now. It did nothing on a tablet with no browser.

## 0.1.0-test (Nov 27, 2026)

- First signed release: Peloton (Grupetto) and SmartSpin2K, intervals.icu and Strava, update check.
