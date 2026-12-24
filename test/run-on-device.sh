#!/bin/sh
# The same checks on a connected Android device, off screen: its Java differs from a PC's. Needs d8 (or D8=path) and adb.
set -e
cd "$(dirname "$0")/.."
sh test/run.sh
a="${ADB:-adb}"; dir=/data/local/tmp/tvtasks-check
jar cf build/check.jar -C build/check io
"${D8:-d8}" --min-api 26 --output build build/check.jar
"$a" shell mkdir -p $dir
"$a" push build/classes.dex build/check/key build/check/key.pub $dir/ >/dev/null
"$a" shell "CLASSPATH=$dir/classes.dex app_process / io.github.aazad01.tvtasks.Check $dir/key 5555 \$(getprop persist.sys.timezone)"
"$a" shell rm -r $dir
