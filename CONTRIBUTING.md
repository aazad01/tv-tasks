# Contributing to TV Tasks

Thank you for helping. TV Tasks signs in to a TV with the same access as `adb shell` and restarts it at night, so the
bar is small, predictable and safe. A restart at the wrong moment matters more than a missing feature.

## What fits

Small tasks that help a TV device look after itself, reports from other Android TV devices, and fixes. For a new task,
open an issue first and say which commands it would run.

Not a fit: ads, tracking, account sign-ins, content feeds, or anything that contacts another device or the internet.

## Rules for the code

- **Only the device itself.** The app connects to `127.0.0.1` and nowhere else, and listens for nothing.
- **Fixed commands only.** Every command is written out in `Tasks.java`. None is typed in, downloaded or taken from
  another app, and no component that runs a task is exported.
- **Never in someone's way.** A scheduled task that can interrupt the TV runs only when nobody is using it, and never
  late. If the app can't tell, it counts the TV as in use.
- **Off until turned on.** Each scheduled task has its own switch, starts switched off, and can be tried without
  changing anything.
- **Nothing fails silently.** A problem is noted on the app's screen; it doesn't close the app or pop up at night.
- **Plain and small.** Java and Android Views, no libraries. Use an alarm, not a service that stays running.
- **Works with a remote.** Everything can be reached with the arrows, OK and Back, and what is focused is easy to see.
- **What the app notes stays on the device.** It keeps no more than a task needs.

## Pull requests

- One topic per PR. Small is fine.
- `./gradlew :app:assembleDebug` builds with no new warnings, and `sh test/run.sh` passes. A new rule about when a task
  may run comes with checks for it.
- Test on a real device and name it, with its Android version. Run `sh test/run-on-device.sh` too if you change the
  sign-in: Android's Java differs from a PC's. If you change how the TV restarts, do a real restart.
- Add a screenshot if the screen changed.
- If you change what the app can access or which commands it runs, say so in the PR and update the README.
- **No personal data or keys.** Check files, screenshots and logs for Wi-Fi names, IP addresses, serial numbers and
  signing keys before you push.
- Be kind in reviews.

aazad01 decides what gets merged. By contributing you agree that your work is released under the repo's license.
