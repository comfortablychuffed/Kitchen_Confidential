#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Runs the app on an Android emulator in CI and goes through it the way a person would: fill the
# kitchen from a setup file, look a barcode up, open recipes, make one, shop, review the week.
# First the tests of core/ run on the phone too. It reports what it saw: notes on the run's page,
# and in the run's log the app's own log, Android's crash log, and screenshots (base64 JPEGs
# between "=====SHOT name=====" and "=====END=====").
# It never fails the run: an emulator isn't a phone, so it informs, it doesn't block a release.
#   bash scripts/ci/smoke.sh app.apk [online]
# With "online" it also searches for recipes, opens a recipe site and saves from it.
set +e
APK="$1"
ONLINE="$2"
PKG=org.kitchenconfidential.app
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="${RUNNER_TEMP:-/tmp}/smoke"
rm -rf "$OUT" && mkdir -p "$OUT"
: > "$OUT/shots.txt"

note() { echo "::notice title=Emulator::$*"; echo "NOTE: $*"; }
warn() { echo "::warning title=Emulator::$*"; echo "WARN: $*"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2> /dev/null && echo "$1" >> "$OUT/shots.txt"; }
dump() {
  rm -f "$OUT/ui.xml"; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" > /dev/null 2>&1
  if grep -q "isn't responding" "$OUT/ui.xml" 2> /dev/null; then
    local w; w=$(python3 "$HERE/ui.py" find "$OUT/ui.xml" "^(Wait|Close app)$" -1) && { read -r x y _ <<< "$w"; echo "closing: $(texts 3)"; adb shell input tap "$x" "$y"; sleep 4; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" > /dev/null 2>&1; }
  fi
}
texts() { python3 "$HERE/ui.py" texts "$OUT/ui.xml" | head -${1:-40} | tr '\n' '|' | cut -c1-900; }
sees() { python3 "$HERE/ui.py" texts "$OUT/ui.xml" | grep -qE "$1"; }
applog() { adb shell cat /data/data/$PKG/files/log.tsv 2> /dev/null | cut -f2-; }
# the app may have been left by a "back" too many
front() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" | grep -qiE "$PKG|documentsui|picker|camera"; }
# taps the Nth thing on the screen whose text or description fits; waits for it a few seconds
tap() {
  local hit
  front || { echo "bringing the app back"; adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 3; }
  for _ in 1 2 3; do
    dump
    hit=$(python3 "$HERE/ui.py" find "$OUT/ui.xml" "$1" "${2:-1}") && { read -r x y _ <<< "$hit"; adb shell input tap "$x" "$y"; sleep "${3:-2}"; return 0; }
    sleep 1
  done
  warn "Couldn't find \"$1\" to tap. On screen: $(texts 25)"
  return 1
}
field() { dump; local hit; hit=$(python3 "$HERE/ui.py" field "$OUT/ui.xml" "${2:-1}") || { warn "No text box for \"$1\""; return 1; }; read -r x y _ <<< "$hit"; adb shell input tap "$x" "$y"; sleep 1; adb shell input text "$(echo "$1" | sed 's/ /%s/g')"; sleep 1; }
back() { adb shell input keyevent KEYCODE_BACK; sleep "${1:-1}"; }
down() { adb shell input swipe 540 1700 540 700 300; sleep 1; }
alive() { adb shell pidof $PKG > /dev/null || { warn "The app stopped after: $1"; adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 6; }; }

echo "::group::Setting up"
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
# An emulator that just booted is slow, and "Pixel Launcher isn't responding" would cover the app.
adb shell settings put global hide_error_dialogs 1
sleep 20
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1
echo "::endgroup::"

# ---- the logic, on the phone's own runtime -----------------------------------------------------
if [ -f app/build/outputs/apk/debug/app-debug.apk ]; then
  adb install -r -t app/build/outputs/apk/debug/app-debug.apk > /dev/null && adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk > /dev/null
  adb shell am instrument -w $PKG.test/androidx.test.runner.AndroidJUnitRunner > "$OUT/tests.txt" 2>&1
  if grep -q "^OK" "$OUT/tests.txt"; then note "Logic on Android: $(grep '^OK' "$OUT/tests.txt")"; else warn "Logic on Android: $(grep -E 'Tests run|Error in|expected|Exception' "$OUT/tests.txt" | head -12 | tr '\n' '|' | cut -c1-900)"; fi
  adb uninstall $PKG.test > /dev/null; adb uninstall $PKG > /dev/null
fi

adb install -r -g "$APK" || { warn "The APK didn't install"; exit 0; }
adb push "$HERE/setup.csv" /sdcard/Download/setup.csv > /dev/null
adb logcat -c

# ---- first start, and a setup file ---------------------------------------------------------------
START=$(adb shell am start -W -n $PKG/.MainActivity | grep TotalTime)
sleep 12
shot 01-empty
dump
note "Started ($START). On screen: $(texts 14)"
sees "Kitchen" || { sleep 15; dump; }
sees "Kitchen" || { warn "The app never came up: $(texts 10)"; adb logcat -d | tail -200; exit 0; }
tap "Use a setup file" 1 3
shot 01b-setup-help
tap "^Open the file$" 1 5
dump
sees "^setup.csv$" || { tap "Show roots" 1 2; tap "^Downloads?$" 1 3; }
tap "^setup.csv$" 1 5
shot 02-setup-file
dump
note "Setup file: $(texts 8)"
tap "Add 4[0-9] to the kitchen" 1 4
shot 03-kitchen
dump
note "Kitchen: $(texts 24)"
alive "the setup file"
sees "Ground turkey|Leftovers|Produce" || { warn "The kitchen didn't fill"; GIVEUP=1; }

# ---- one item --------------------------------------------------------------------------------------
tap "^Not now$" 1 2
tap "^Search$" 1 1
field "turkey"
shot 03b-search
tap "^Ground turkey$" 1 3
shot 04-item
tap "^Freezer$" -1 2
shot 05-item-frozen
back 2
dump; sees "Close search" && tap "Close search" 1 1
tap "^Use soon" 1 2
shot 06-soon
tap "^Use soon" 1 2
tap "Add by hand" 1 2
field "bananas"
shot 06b-add-find
tap "Bananas" 1 2
shot 06c-add
tap "^Add$" -1 3

# ---- scanning: the camera is a test picture here, so the numbers are typed ---------------------------
tap "^Scan$" 1 6
shot 07-scan
tap "Type a barcode" 1 2
field "011213384306"
tap "Look it up" 1 4
shot 08-quick-menu
dump
note "Barcode: $(texts 24)"
tap "^Add$" -1 3
shot 09-scanned
back 2

# ---- recipes ------------------------------------------------------------------------------------------
tap "^Recipes$" -1 5
shot 10-recipes
dump
note "Recipes: $(texts 22)"
tap "With swaps" 1 2
tap "Any meal" 1 1
tap "^Dinner$" 1 3
shot 11-swaps
R=$(python3 "$HERE/ui.py" texts "$OUT/ui.xml" | head -5 | tr '\n' '|')
adb shell input tap 400 1100; sleep 4
shot 12-recipe
dump
note "A recipe: $(texts 30)"
tap "^Use .* instead$" 1 2
shot 12b-swap
back 2
down; shot 13-recipe-more; down; down; shot 14-recipe-steps
tap "^Made it$" -1 3
tap "Change the amount" 1 1
shot 15-made-it
dump
note "Made it: $(texts 30)"
tap "Take it out of the kitchen|^Done$" -1 3
shot 16-after
dump
note "After: $(python3 "$HERE/ui.py" texts "$OUT/ui.xml" | grep -E "Took out|Undo" | tr '\n' '|')"
alive "making a recipe"
tap "^Favorite$" 1 1
for _ in 1 2 3; do adb shell input swipe 540 700 540 1900 200; done; sleep 1
dump; if sees "missing on the grocery list|Put it on the grocery list"; then tap "missing on the grocery list|Put it on the grocery list" 1 2; shot 17-missing; fi
back 2

# ---- groceries ------------------------------------------------------------------------------------------
tap "^Groceries$" -1 3
field "2 lb ground beef"
shot 18-groceries-typing
adb shell input keyevent KEYCODE_ENTER; sleep 2
back 1
adb shell input tap 100 480; sleep 3
shot 19-groceries
dump
note "Groceries: $(texts 24)"
tap "^More$" -1 3
tap "^The basics$" 1 3
tap "^Allspice$|^Cardamom$|^Cayenne pepper$|^Cayenne$" 1 1
tap "^Cumin$" 1 1; tap "^Dried basil$" 1 1; tap "^Dried basil$" 1 1
shot 19b-basics
tap "^Add [0-9]+$" 1 3
tap "^Recipes$" -1 12
tap "Add a recipe" 1 2
shot 19c-add-recipe
back 1

# ---- the rest --------------------------------------------------------------------------------------------
tap "^More$" -1 3
shot 20-more
for p in "Swaps" "Avoid" "Reminders" "Backup" "Where recipes come from" "Error log" "About"; do
  dump; sees "^$p$" || { down; dump; }; sees "^$p$" || { down; dump; }
  tap "^$p$" 1 3
  shot "21-$(echo "$p" | tr 'A-Z ' 'a-z-')"
  [ "$p" = Reminders ] && { tap "Show today" 1 2; N=$(adb shell dumpsys notification --noredact | grep -E "android.(title|text)=" | tr '\n' '|' | cut -c1-300); note "Notification: $N"; }
  back 2
done
alive "the settings"
tap "^Kitchen$" -1 2
adb shell am start -n $PKG/.MainActivity --es open review > /dev/null; sleep 3
shot 22-review
back 1
adb shell am start -a android.intent.action.SEND -t text/plain -n $PKG/.MainActivity --es android.intent.extra.TEXT "'Weeknight Chili
Serves 6
Ingredients
1 lb ground beef
2 shallots, minced
1 (15 oz) can black beans
2 tsp chili powder
Directions
Brown the beef with the shallots.
Add the rest and simmer 30 minutes.'" > /dev/null
sleep 4
shot 23-pasted
dump
note "Shared text: $(texts 20)"
tap "^Save$" -1 4
shot 24-saved
dump
note "Saved: $(texts 24)"
dump; if sees "missing on the grocery list|Put it on the grocery list"; then tap "missing on the grocery list|Put it on the grocery list" 1 2; shot 25-missing; fi
back 1

# ---- a backup file, written and read back --------------------------------------------------------------
tap "^More$" -1 2
dump; sees "^Backup$" || down
tap "^Backup$" 1 2
tap "Choose where" 1 5
dump
note "Where to save: $(texts 30)"
tap "^(SAVE|Save)$" -1 6
shot 26-backup-on
F=$(adb shell "ls -l '/sdcard/Download/Kitchen Confidential backup.zip'" 2>&1 | tail -1)
note "Backup file: $F"
tap "Open a backup" 1 5
dump
sees "Kitchen Confidential backup.zip" || { tap "Show roots" 1 2; tap "^Downloads?$" 1 3; }
tap "^Kitchen Confidential backup.zip$" 1 5
shot 27-restore
dump
note "Restore: $(texts 40 | grep -oE "The backup has[^|]*")"
tap "^Restore$" -1 4
shot 28-restored
dump
note "Restored: $(texts 12)"
alive "the backup"

# ---- a photo for the review ------------------------------------------------------------------------------
tap "Photo for the weekly review" 1 8
dump
note "Camera: $(texts 20)"
shot 29-camera
tap "Shutter|shutter|Take photo" 1 4
tap "^Done$|^OK$|Accept|Confirm" 1 5
shot 29b-after-photo
note "Photos kept: $(adb shell ls /data/data/$PKG/files/photos 2> /dev/null | wc -l)"
adb shell am start -n $PKG/.MainActivity --es open review > /dev/null; sleep 4
shot 29c-review-photo
back 1

# ---- on its side --------------------------------------------------------------------------------------------
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4
shot 29d-sideways
adb shell settings put system user_rotation 0; sleep 3
alive "turning the phone"

if [ -n "$ONLINE" ]; then
  tap "^Recipes$" -1 3
  tap "Look online" 1 3
  field "chicken soup"
  adb shell input keyevent KEYCODE_ENTER; sleep 20
  shot 30-online
  dump
  note "Cooklang index: $(texts 40)"
  back 2
  adb shell am start -a android.intent.action.SEND -t text/plain -n $PKG/.MainActivity --es android.intent.extra.TEXT "https://recipes.cooklang.org/recipes/$(adb shell cat /data/data/$PKG/files/log.tsv | grep -o "index: [0-9]*" | tail -1 | grep -o "[0-9]*")" > /dev/null
  sleep 25
  shot 31-site
  dump
  note "Recipe site: $(python3 "$HERE/ui.py" texts "$OUT/ui.xml" | tail -6 | tr '\n' '|')"
  tap "Save this recipe" 1 6
  shot 32-site-saved
  back 2
  tap "^More$" -1 3; down; tap "Where recipes come from" 1 2; tap "Get them" 1 45
  shot 33-mealdb
  dump
  note "TheMealDB: $(texts 14)"
  back 2
fi

# ---- dark, and after a restart ----------------------------------------------------------------------------
adb shell cmd uimode night yes; sleep 2
adb shell am force-stop $PKG; sleep 1
adb shell am start -W -n $PKG/.MainActivity | grep TotalTime; sleep 6
shot 40-dark-kitchen
tap "^Recipes$" -1 5
shot 41-dark-recipes
adb shell input tap 400 1100; sleep 3
shot 42-dark-recipe
adb shell input keyevent KEYCODE_HOME; sleep 4
note "Backup: $(adb shell ls -l /data/data/$PKG/files/auto/ 2> /dev/null | tail -1)"

crashes=$(adb logcat -d -b crash | grep -c "FATAL EXCEPTION")
if [ "$crashes" = "0" ]; then note "No crashes"; else warn "$crashes crash(es): see Android's crash log in the run log"; fi
echo "::group::The app's log"; applog | tail -80; echo "::endgroup::"
echo "::group::Android's crash log"; adb logcat -d -b crash | tail -150; echo "::endgroup::"
echo "::group::Android's log about the app"; adb logcat -d | grep -iE "kitchenconf|StrictMode|Choreographer.*Skipped|mlkit|ANR in" | tail -80; echo "::endgroup::"

python3 -c "import PIL" 2> /dev/null || pip install --quiet pillow > /dev/null 2>&1
while read -r n; do
  python3 - "$OUT/$n.png" "$OUT/$n.jpg" <<'PY' || continue
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert('RGB')
im.thumbnail((430, 2000))
im.save(sys.argv[2], quality=68)
PY
  echo "=====SHOT $n====="
  base64 -w 200 "$OUT/$n.jpg"
  echo "=====END====="
done < "$OUT/shots.txt"
exit 0
