#!/bin/sh
# Checks the app's plain Java on the PC, with a throwaway key. Needs a JDK and adb (or ADB=path/to/adb).
cd "$(dirname "$0")/.." && mkdir -p build/check && rm -f build/check/key*
"${ADB:-adb}" keygen build/check/key 2>/dev/null
javac -d build/check app/src/main/java/io/github/aazad01/tvtasks/AdbShell.java app/src/main/java/io/github/aazad01/tvtasks/RestartRule.java app/src/main/java/io/github/aazad01/tvtasks/QuietHours.java test/Check.java && java -cp build/check io.github.aazad01.tvtasks.Check build/check/key
