# TV Tasks

A very small Android TV app that runs scheduled tasks on the device itself: no root, no PC, no
libraries. It has one task so far, a **monthly restart when nobody is using the TV**.

![The app's screen](screen.png)

## The monthly restart

- On the first Tuesday of the month, in the first ten minutes of the hour you choose (3 AM to begin with). If the TV is
  in use, it tries again the next Tuesday.
- The time list suggests the hours when your TV is usually off or on its screensaver. It learns them on the device.
- Only when the screensaver is on or the TV is asleep, and nothing is playing.
- Never late: an alarm that comes more than 15 minutes past the hour is skipped.
- It doesn't know about prayer times. If an app on your TV plays the call to prayer, choose an hour that stays clear of
  Fajr all year.
- A month only counts as done once the TV has started again. If the restart didn't happen, the app says so and tries again
  the next Tuesday.
- Afterwards it checks that Home and the accessibility services came back, and notes the result on its screen.

## Status

New. Tested on a SHIELD with Android 11, including a real restart with "Restart now": Home and the accessibility
services came back by themselves. The scheduled restart hasn't come round yet. Other Android TV devices haven't been
tried, so use "Restart now" once before you turn the monthly one on; the check for playing media also reads Android 14's
format, tested without an Android 14 device.

## Set up

1. On the TV device, turn on Developer options → Network debugging. It has to stay on.
2. Download the APK from the [latest release](https://github.com/aazad01/tv-tasks/releases/latest) and install it, for
   example with `adb install tv-tasks-1.2.apk`. To build it yourself instead: `./gradlew :app:assembleDebug`, then
   `adb install app/build/outputs/apk/debug/app-debug.apk`. The two have different signatures, so uninstall one before
   you install the other.
3. Open TV Tasks, choose **Try it without restarting**, and accept the TV's question with **Always allow**.
4. Choose **Restart now** once, and check the note on the screen when the TV is back.
5. Turn on **Monthly restart**.

## What it can access

Android doesn't let ordinary apps restart a device, so the app signs in to the device's own network debugging (ADB)
with its own key. That is powerful access: anything `adb shell` can do. The app only connects to `127.0.0.1`, runs only
the fixed commands in [`Tasks.java`](app/src/main/java/io/github/aazad01/tvtasks/Tasks.java), and takes no commands from other apps.
The INTERNET permission is there because Android requires it even for that.

It signs in every night, because Android forgets an approval that goes about a week unused.

Network debugging also lets computers on your network ask to connect. Accept only the ones you know.

## Tests

`sh test/run.sh` checks the ADB sign-in and the restart rules on a PC; `sh test/run-on-device.sh` does the same
on a connected device, off screen. GitHub builds the app and runs the first one for every pull
request.

## Signing

`./gradlew :app:assembleRelease` makes an unsigned APK. aazad01 signs releases with a key that is kept outside this
repository.

## Support this project

TV Tasks is free, with no ads and nothing held back. If it's useful to you, you can support it through
[GitHub Sponsors](https://github.com/sponsors/aazad01), once or monthly. Reports from other TV devices help just as much.

## License

[MIT](LICENSE)
