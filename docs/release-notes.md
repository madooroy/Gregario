**New in 0.2.0:**

- Fix: a ride still waiting to upload could be deleted once you had more than 30 saved. Unsent rides are now always kept until they upload.
- If a ride fails to save, you can try again — and the panel tells you it didn't save, instead of quietly returning to Save.
- Two smaller panel sizes, 80% and 90%, for a more compact overlay.
- On the ride chart, power, heart rate and cadence share one line weight now, with power still standing out.
- The step countdown and the effort (RPE) buttons read more clearly on the harder-zone colours.

**New in 0.1.23:**

- The zone bars' marks match the chart lines: blue for power, coral for heart rate. The power bar's target mark is gone.

**New in 0.1.22:**

- Fix: Download and install works again on the Peloton (0.1.20 and 0.1.21 refused updates there; install this one once from the browser).

**New in 0.1.21:**

- A power zone bar, like the heart rate bar: where your watts sit, and the target.
- On the last step, the panel counts down to the finish.

**New in 0.1.20:**

- Download and install checks that the new version is a genuine Gregario signed with the same key before installing it.
- After Set FTP, workouts planned in watts keep their planned watts.

**New in 0.1.19:**

- Workouts planned in watts on intervals.icu now ride, at exactly the planned watts.

**New in 0.1.18:**

- After an update, "App installed" no longer shows over Android's app list.

**New in 0.1.17:**

- Heart rate zones use the same colours as the power zones.

**New in 0.1.16:**

- Cadence targets stay on the panel for the whole step, not just the first 10 seconds.
- The panel keeps its size during workouts with notes, instead of jumping as notes come and go.

**New in 0.1.15:**

- A new version now shows as soon as you open Gregario's screen, without tapping About & updates.

**New in 0.1.14:**

- Heart rate zones on the panel: pulse and zone in the zone's colour, plus a zone bar with your heart rate marked and a percentage.
- Tap the zone bar to switch between % of max, % of reserve and % of LTHR.

**New in 0.1.13:**

- The ride chart keeps a steady scale: blocks no longer shrink each minute as a ramp test climbs.
- Only a real ramp test (one that starts easy) may go past 200% FTP.

**New in 0.1.12:**

- Update from the tablet in two taps: About's Download and install button downloads the new Gregario and opens Android's installer (no computer, no browser).
- About shows what's new in the update before you install it.
- On a regular Android tablet, Gregario finds the SmartSpin2K over Bluetooth by itself (the setup notes said Wi-Fi).

**New in 0.1.11:**

- Ramp tests: steps may go past 200% FTP (up to 300%), so TrainerRoad's ramp, which ends at 202%, rides as it is. Other workouts keep the 200% limit.
- Ride chart: steps above 130% FTP show their real height in the zoomed chart (a ramp test's last steps all looked flat at the top).

**New in 0.1.10:**

- Panel size: text now grows with the rest of the panel. Above 100% it grew twice as fast, so at 150% labels ran into their values, buttons were cut off and the size buttons fell off the bottom of the screen. At 100% nothing changes; at larger sizes text is a little smaller than before and always fits.

**New in 0.1.9:**

- SmartSpin2K: a new setup connects over Bluetooth on a regular Android tablet (no address, no Wi-Fi needed), and over Wi-Fi on a Peloton tablet, where Bluetooth needs SmartSpin2K firmware that isn't released yet. A rider's own choice is kept.
- Ride description on intervals.icu and Strava names just the bike: "Ridden on a Peloton Bike+." (or the Peloton model the tablet reports), whether through Grupetto or a SmartSpin2K. Off a Peloton it still says "Ridden with a SmartSpin2K."
- Calories: every ride file now carries calories (1 kcal per kJ of work), so intervals.icu shows them even for rides that don't go to Strava, and Strava shows the same number.
- Panel: size (A− / A+) and opacity (◐− / ◐+) right on the panel, on its home screen and at the bottom of the ride's Details page (swipe the charts left); opacity now goes down to 40%.

**New in 0.1.8:**

- Bluetooth: fixed 0.1.7 never finishing its connection to the SmartSpin2K (it went on before the tablet had answered its first request, and the tablet dropped what came next).

**New in 0.1.7:**

- Bluetooth: when the SmartSpin2K sends no data, Gregario first switches its data on again over the same connection before reconnecting (reconnecting could cut the SmartSpin2K's own link to the tablet).
- Bluetooth: says "waiting for bike data" until data arrives, instead of "ready"; a stuck setup reconnects in seconds instead of 15 s; the no-data message clears when Bluetooth goes off or the SmartSpin2K is out of range.

**New in 0.1.6:**

- SmartSpin2K over Bluetooth on a Bike+: works with SmartSpin2K firmware that sends to an app on the tablet it reads its power from (until then Gregario says it gets no data and suggests Wi-Fi).
- Bluetooth: one connection to the SmartSpin2K at a time, set up once, and a clear message when it sends no data.

**New in 0.1.5:**

- Fixed a crash over Bluetooth: Gregario stopped at the first ERG command (or the hand-back at the end) with a SmartSpin2K over Bluetooth.
- Bluetooth to a SmartSpin2K recovers by itself from more problems: Bluetooth switched off and on, the SmartSpin2K not answering, or its setup only half done.
- Riders already on a SmartSpin2K over Wi-Fi stay on Wi-Fi after updating; Bluetooth is the default for a new setup.
- Over Bluetooth the help cards no longer ask for a Wi-Fi address, and Allow Bluetooth opens Gregario's app settings once Android has stopped asking.

**New in 0.1.4:**

- SmartSpin2K over Bluetooth: the connection no longer flickers between "Connected" and "Looking for" while the bike sits idle.

**New in 0.1.3:**

- Shifters: the big number is now the target you hold (for example 185 W), with "Shift +20 W" above it and "plan 165 W" below, instead of "Shifters" and "165 · +20".
- A SmartSpin2K over Bluetooth: Gregario finds it by itself, with no address and no Wi-Fi, so a Wi-Fi drop can't touch the ride (main screen › Bike connection › SmartSpin2K › Connect over Bluetooth or Wi-Fi). Android asks once for Bluetooth (on older tablets, location).

**New in 0.1.2:**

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

**Install:** download `Gregario.apk` below and install it on the tablet (OpenPelo, `adb install -r Gregario.apk`, or
open this page in the tablet's browser). Updating: install the new APK over the old one; your settings stay.

**First ride:** see [First ride](https://github.com/madooroy/Gregario/blob/main/docs/FirstRide.md).
- Peloton Bike+: Grupetto with DirCon and Bike+ ERG on.
- Peloton Bike: Grupetto with DirCon on; Gregario shows the targets to follow with the knob (ERG with a SmartSpin2K).
- Any other Android tablet: a SmartSpin2K, found over Bluetooth by itself (or over Wi-Fi if you prefer).

Problems: [open an issue](https://github.com/madooroy/Gregario/issues).
