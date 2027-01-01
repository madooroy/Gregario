# Gregario changes

Release when "Next release" has 5–10 items: bump versionName/versionCode in app/build.gradle, copy the list into
docs/release-notes.md, then push the tag (vX.Y.Z-test, then vX.Y.Z once ridden).

## Next release

(nothing yet)

## 0.2.0 (Jan 1, 2027)

- Fix (data loss): the ride queue kept only the newest 30 by date and could delete a rider's oldest UNSENT rides (offline, or an upload destination that keeps failing). prune() now keeps every ride still waiting to upload and drops only the oldest finished ones past 30. +2 regression tests.
- A failed ride save can be retried: saveRide resets rideSaved on the async write-failure path, and the finish screen shows "Couldn't save" on the retry screen (was only in the saved state).
- Panel sizes add 80 and 90 (floor 80): PANEL_SIZES = 80/90/100/115/125/135/150, default still 125.
- Ride chart: power, heart rate and cadence lines share one weight (was power 1.5/2.5, HR+cadence 1/1.5); power stays first via full opacity and drawing last, HR/cadence eased to .70 alpha.
- The 3-2-1 countdown flash and the selected RPE button pick text colour by zone luminance, readable on the VO2/anaerobic/neuromuscular colours (were ~2.1-2.6:1).

## 0.1.23-test (Dec 9, 2026)

- The zone bars' marks take their line's colour: power blue (like Now and the power line), heart rate coral (like the HR line). The power bar's dashed target mark is gone (a distraction).

## 0.1.22-test (Dec 8, 2026)

- Fix: Download and install refused real updates on Android 9-12 (the Bike+ runs 10) as "not signed like this Gregario": Android leaves a downloaded APK's newer signing info empty there, so the check now also reads the older signatures, as Grupetto's updater does. 0.1.20 and 0.1.21 can't install updates on the Bike+: install 0.1.22 once from the browser or the laptop.

## 0.1.21-test (Dec 8, 2026)

- Power zone bar above the pills: Z1-Z6 as equal sections in intervals.icu colours, a white mark for the live watts, a dashed gold mark for the target, and "Z2 · 61%" beside it (above 150% FTP the mark sits at the right end and reads Z7).
- On the last step, the panel shows "Finish … in 0:51" (a countdown to the end of the workout) instead of "Last step", on the main page and under Coming up.

## 0.1.20-test (Dec 6, 2026)

- Download and install also checks the downloaded APK is Gregario, the release's version, newer than the installed one and signed with the same key (as Grupetto's updater does), so a bad release is refused with a clear reason before Android's installer opens.
- After Set FTP, today's workouts and workout files are read again, so ones planned in watts keep their planned watts at the new FTP.

## 0.1.19-test (Dec 6, 2026)

- intervals.icu workouts planned in watts ride: watt steps, ramps and ranges are read as % of your ride FTP, so each step asks for exactly the planned watts. Before, they were refused ("Only %FTP steps are supported").

## 0.1.18-test (Dec 6, 2026)

- Download and install opens Android's installer fresh each time, so Settings' app list no longer shows behind "App installed" after the first update.

## 0.1.17-test (Dec 6, 2026)

- Heart rate zones use the same colours as the power zones (intervals.icu's), so the panel has one palette.

## 0.1.16-test (Dec 6, 2026)

- A step with a cadence target ("95 rpm") keeps its note on the panel for the whole step, since the cadence is held throughout. Other notes still show for 10 s at the step's start and each minute.
- A workout with notes keeps the note line on the panel all ride (empty between notes, one line), so the panel no longer grows and shrinks, and jumps, as notes come and go.

## 0.1.15-test (Dec 5, 2026)

- New versions show when you open Gregario's screen (checked at most every 15 minutes), not only after tapping About & updates: Gregario runs all day, and it checked only every 6 hours.

## 0.1.14-test (Dec 5, 2026)

- Heart rate zones from intervals.icu: the heart rate pill shows pulse and zone ("130 bpm · Z2") in the zone's colour, and a new row under the pills shows your zones as a bar with a marker at your heart rate and a percentage on the right. Tap the row to switch between % of max, % of heart rate reserve and % of LTHR (only those your intervals.icu settings allow); Gregario remembers the choice. Without intervals.icu zones or a heart rate strap, the panel is as before.

## 0.1.13-test (Dec 4, 2026)

- Ride chart: the zoomed chart's scale is set once per workout from its hardest step, so blocks no longer shrink each minute as a ramp test climbs.
- Ramp tests: only a ramp that starts easy (120% FTP or less) may go past 200%; a hard ladder keeps the 200% limit.

## 0.1.12-test (Dec 4, 2026)

- Update from the tablet in two taps: About's Download and install button downloads the new Gregario and opens Android's installer (no computer, no browser). The first time, Android asks you to allow Gregario to install apps. Not during a ride.
- About shows what's new in the update: the first lines of the release's list.
- Docs: on a regular Android tablet the SmartSpin2K is found over Bluetooth by default (release page and First ride said Wi-Fi).

## 0.1.11-test (Dec 3, 2026)

- Ramp tests: steps may go past 200% FTP (up to 300%), so TrainerRoad's ramp, which ends at 202%, rides as it is. Other workouts keep the 200% limit.
- Ride chart: steps above 130% FTP show their real height in the zoomed chart (a ramp test's last steps all looked flat at the top).

## 0.1.10-test (Dec 3, 2026)

- Panel size: text now grows with the rest of the panel. Above 100% it grew twice as fast, so at 150% labels ran into their values, buttons were cut off and the size buttons fell off the bottom of the screen. At 100% nothing changes; at larger sizes text is a little smaller than before and always fits.

## 0.1.9-test (Dec 2, 2026)

- SmartSpin2K: a new setup connects over Bluetooth on a regular Android tablet (no address, no Wi-Fi needed), and over Wi-Fi on a Peloton tablet, where Bluetooth needs SmartSpin2K firmware that isn't released yet. A rider's own choice is kept.
- Ride description on intervals.icu and Strava names just the bike: "Ridden on a Peloton Bike+." (or the Peloton model the tablet reports), whether through Grupetto or a SmartSpin2K. Off a Peloton it still says "Ridden with a SmartSpin2K."
- Calories: every ride file now carries calories (1 kcal per kJ of work), so intervals.icu shows them even for rides that don't go to Strava, and Strava shows the same number.
- Panel: size (A− / A+) and opacity (◐− / ◐+) right on the panel, on its home screen and at the bottom of the ride's Details page (swipe the charts left); opacity now goes down to 40%.

## 0.1.8-test (Dec 1, 2026)

- Bluetooth: fixed 0.1.7 never finishing its connection to the SmartSpin2K (it went on before the tablet had answered its first request, and the tablet dropped what came next).

## 0.1.7-test (Dec 1, 2026)

- Bluetooth: when the SmartSpin2K sends no data, Gregario first switches its data on again over the same connection before reconnecting (reconnecting could cut the SmartSpin2K's own link to the tablet).
- Bluetooth: says "waiting for bike data" until data arrives, instead of "ready"; a stuck setup reconnects in seconds instead of 15 s; the no-data message clears when Bluetooth goes off or the SmartSpin2K is out of range.

## 0.1.6-test (Dec 1, 2026)

- SmartSpin2K over Bluetooth on a Bike+: works with SmartSpin2K firmware that sends to an app on the tablet it reads its power from (until then Gregario says it gets no data and suggests Wi-Fi).
- Bluetooth: one connection to the SmartSpin2K at a time, set up once, and a clear message when it sends no data.

## 0.1.5-test (Nov 30, 2026)

- Fixed a crash over Bluetooth: Gregario stopped at the first ERG command (or the hand-back at the end) with a SmartSpin2K over Bluetooth.
- Bluetooth to a SmartSpin2K recovers by itself from more problems: Bluetooth switched off and on, the SmartSpin2K not answering, or its setup only half done.
- Riders already on a SmartSpin2K over Wi-Fi stay on Wi-Fi after updating; Bluetooth is the default for a new setup.
- Over Bluetooth the help cards no longer ask for a Wi-Fi address, and Allow Bluetooth opens Gregario's app settings once Android has stopped asking.

## 0.1.4-test (Nov 30, 2026)

- SmartSpin2K over Bluetooth: the connection no longer flickers between "Connected" and "Looking for" while the bike sits idle.

## 0.1.3-test (Nov 30, 2026)

- Shifters: the big number is now the target you hold (for example 185 W), with "Shift +20 W" above it and "plan 165 W" below, instead of "Shifters" and "165 · +20".
- A SmartSpin2K over Bluetooth: Gregario finds it by itself, with no address and no Wi-Fi, so a Wi-Fi drop can't touch the ride (main screen › Bike connection › SmartSpin2K › Connect over Bluetooth or Wi-Fi). Android asks once for Bluetooth (on older tablets, location).

## 0.1.2-test (Nov 28, 2026)

- Update notice reads "New version 0.1.2 available (test build)", not "0.1.2-test … (test build)".
- The intervals.icu sign-in page clears its web files when it closes (about 40 MB on the Bike+).
- Normalized power, TSS and IF stay right when the bike data comes in late (a late reading counted as one second).
- A long free ride is no longer labelled an FTP test (only a 20-minute free-ride effort after a warm-up is).
- Sharing the ride file twice in a row no longer removes the first copy before the receiving app has read it.
- A ramp test no longer ends when the bike data drops out for a few seconds (a real drop in cadence ends it, and so does data gone for over 10 seconds).
- During a workout the screen stays on, so the tablet can't fall asleep mid-ride away from a Peloton class (paused, for 10 minutes).
- After a crash or a forced close, a SmartSpin2K is told to let go if Gregario held it within the last 10 minutes, however long the ride was.
- A ride intervals.icu refuses still goes to Strava.
- When a workout ends, Gregario lets go of Grupetto completely, so Zwift or another app can take the bike with the panel still open.
- A false start no longer marks today's workout as done: a ride under half the workout uploads on its own, and the workout stays in the list.
- Grupetto losing its own bike data is no longer taken for a turn of the resistance knob: the workout pauses instead.
- The ride draft saved every minute is built in the background, so the panel no longer stalls for a moment.

## 0.1.1-test (Nov 27, 2026)

- About & updates opens in Gregario: version, update status, Check now. It did nothing on a tablet with no browser.

## 0.1.0-test (Nov 27, 2026)

- First signed release: Peloton (Grupetto) and SmartSpin2K, intervals.icu and Strava, update check.
