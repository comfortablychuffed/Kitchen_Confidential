#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Runs the app on an Android emulator in CI and goes through it the way a person would: fill the
# kitchen from a setup file, look a barcode up, open recipes, cook one step by step, print a label
# for what's left, add a receipt, shop, review the week, and install this version over an older one.
# First the tests of core/ run on the phone too. It reports what it saw: notes on the run's page,
# and in the run's log the app's own log, Android's crash log, and screenshots (base64 JPEGs
# between "=====SHOT name=====" and "=====END=====").
# It never fails the run: an emulator isn't a phone, so it informs, it doesn't block a release.
#   OLD=older.apk bash scripts/ci/smoke.sh app.apk [online]
# With "online" it also searches for recipes, opens a recipe site and saves from it. OLD is the
# version to update from, signed with the same key.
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
front() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" | grep -qiE "$PKG|documentsui|picker|camera|resolver|chooser"; }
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
up() { for _ in 1 2 3; do adb shell input swipe 540 700 540 1900 200; done; sleep 1; }
# scrolls down until it's on the screen
find() { for _ in 1 2 3 4 5 6; do dump; sees "$1" && return 0; down; done; return 1; }
# text shared from another app (without single quotes in it)
send() { adb shell am start -a android.intent.action.SEND -t text/plain -n $PKG/.MainActivity --es android.intent.extra.TEXT "'$1'" > /dev/null; sleep "${2:-4}"; }
# picks a file in the phone's file chooser
pick() { dump; sees "$1" || { tap "Show roots" 1 2; tap "^Downloads?$" 1 3; }; tap "$1" 1 "${2:-5}"; }
kitchen() { adb shell cat /data/data/$PKG/files/kitchen.json 2> /dev/null; }
packs() { kitchen | python3 -c "import json,sys; k=json.load(sys.stdin); print(len(k['packs']), 'packages,', len(k.get('spots', [])), 'spots,', sum(len(n) for n in k.get('notes', {}).values()), 'notes')" 2> /dev/null; }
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
python3 -c "import PIL" 2> /dev/null || pip install --quiet pillow > /dev/null 2>&1
python3 "$HERE/receipt.py" "$OUT/receipt.png" && adb push "$OUT/receipt.png" /sdcard/Download/receipt.png > /dev/null
python3 -c "from PIL import Image; import sys; Image.open(sys.argv[1]).save(sys.argv[2], resolution=180)" "$OUT/receipt.png" "$OUT/receipt.pdf" && adb push "$OUT/receipt.pdf" /sdcard/Download/order.pdf > /dev/null
adb push "$OUT/receipt.png" /sdcard/Pictures/Screenshot_1.png > /dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null 2>&1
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
pick "^setup.csv$"
shot 02-setup-file
dump
note "Setup file: $(texts 8)"
tap "Add 4[0-9] to the kitchen" 1 4
shot 03-kitchen
dump
note "Kitchen: $(texts 24)"
alive "the setup file"
sees "Ground turkey|Leftovers|Produce" || { warn "The kitchen didn't fill"; GIVEUP=1; }

tap "^Not now$" 1 2

# ---- folding, and the other orders -------------------------------------------------------------------
tap "^Produce$" 1 2
shot 03c-one-folded
tap "^Fold all$" 1 2
shot 03d-all-folded
tap "^Unfold all$" 1 2
tap "^By type$" 1 2
tap "^By date, soonest first$" 1 2
shot 03e-by-date
dump
note "By date: $(texts 24)"
tap "^By date$" 1 2
tap "^By location$" 1 2
shot 03f-by-location
tap "^By location$" 1 2
tap "^By type of food$" 1 2

# ---- one item --------------------------------------------------------------------------------------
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
up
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
send "Weeknight Chili
Serves 6
Ingredients
1 lb ground beef
2 shallots, minced
1 (15 oz) can black beans
2 tsp chili powder
Directions
Brown the beef with the shallots.
Add the rest and simmer 30 minutes."
shot 23-pasted
dump
note "Shared text: $(texts 20)"
tap "^Save$" -1 4
shot 24-saved
dump
note "Saved: $(texts 24)"

# ---- servings, units, and what went bad ------------------------------------------------------------------
tap "^More servings$" 1 1; tap "^More servings$" 1 1
tap "^Units$" 1 1
shot 50-units
tap "^All in grams$" 1 2
shot 51-grams
dump
note "For 8, in grams: $(texts 30)"
tap "^Grams$" 1 1; tap "^As written$" 1 2
tap "black beans" 1 3
shot 52-ingredient
dump
note "Black beans: $(texts 30)"
tap "^Went bad$" 1 2
shot 53-went-bad
dump
note "After one went bad: $(texts 24)"
back 2

# ---- cooking it, step by step -------------------------------------------------------------------------------
tap "^Start cooking$" 1 4
shot 54-cooking
dump
note "Cooking: $(texts 40)"
tap "ground beef" 1 1
find "^Done with step 1$"
tap "^Done with step 1$" 1 3
shot 55-step-2
tap "^Add a note$" 1 2
field "Less chili powder next time"
shot 56-note
tap "^Save$" -1 2
back 2; back 2
shot 57-on-the-stove
dump
note "Above the tabs: $(texts 60 | grep -oE "Weeknight Chili.Step[^|]*" | head -1)"
adb shell am force-stop $PKG; sleep 1; adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 6
dump
note "Still there after the app was closed: $(texts 60 | grep -oE "Weeknight Chili.Step[^|]*" | head -1)"
tap "^Step 2 of 2$" 1 4
shot 58-back-at-it
tap "^Done with step 2$" 1 3
shot 59-all-done
alive "cooking"

# ---- leftovers, and their label -------------------------------------------------------------------------------
tap "^Made it$" -1 3
find "^Servings left$"; down
tap "^More$" 1 1; tap "^More$" 1 1; tap "^More$" 1 1
find "^Containers$"
tap "^More$" -1 1
find "^Make a label to print$"
dump; tap "^Make a label to print$" 1 2
shot 60-leftovers
tap "Take it out of the kitchen|^Done$" -1 6
shot 61-labels
dump
note "Labels: $(texts 24)"
find "^Save to Photos$"
tap "^Save to Photos$" 1 3
shot 62-label-saved
note "Pictures of labels: $(adb shell ls -l '"/sdcard/Pictures/Kitchen Confidential/"' 2> /dev/null | grep -c png)"
dump; tap "^Send$" 1 5
shot 63-send-the-labels
# To this app itself: what pictures shared from any other app look like when they arrive.
tap "^Kitchen.Confidential$" 1 5
shot 63b-shared-pictures
dump
note "Pictures shared to the app: $(texts 12)"
tap "^My kitchen$" 1 4
ID=$(kitchen | python3 -c "import json,sys; print(next((p['id'] for p in json.load(sys.stdin)['packs'] if p.get('meal')), ''))" 2> /dev/null)
note "Leftovers: $(kitchen | python3 -c "import json,sys; print([(p['label'], p['n'], p['place'], p.get('made')) for p in json.load(sys.stdin)['packs'] if p.get('meal')])" 2> /dev/null)"
send "KITCHEN CONFIDENTIAL
Weeknight Chili
2 servings
Made 2026-12-28
#$ID"
shot 64-label-found
back 2
send "KITCHEN CONFIDENTIAL
Grandmas Lasagna
4 servings
Made 2026-12-20
Use by 2027-03-20
Frozen
With: ground beef, lasagna noodles, ricotta, tomato sauce
#from-elsewhere"
shot 65-label-new
tap "^Add it to the kitchen$" 1 4
shot 66-label-added
back 2
tap "Add by hand" 1 2
tap "^Leftovers$" 1 2
field "pot roast"
back 1
shot 66b-leftovers-by-hand
tap "^Add$" -1 4
shot 66c-its-label
back 2
alive "the labels"

# ---- where things are kept -----------------------------------------------------------------------------------
tap "^More$" -1 3
find "^Locations$"; tap "^Locations$" 1 3
shot 67-locations
tap "^Add a location$" 1 2
field "spice cabinet"
shot 68-new-location
tap "^Add$" -1 3
tap "^Put things here$" 1 3
tap "^All of them$" 1 1
shot 69-put-things-here
tap "^Done$" -1 3
tap "^Take a picture$" 1 8
tap "Shutter|shutter|Take photo" 1 4
tap "^Done$|^OK$|Accept|Confirm" 1 5
shot 70-location
back 2; back 2
tap "^Kitchen$" -1 3
tap "^Pantry$" 1 3
shot 71-pantry
tap "^Spice cabinet$" 1 3
shot 72-spot
tap "^Pantry$" 1 2
note "Kitchen now: $(packs)"
# The same setup file again, now with locations in it: what's here already is left out, and only learns where it's kept.
python3 - "$HERE/setup.csv" "$OUT/spots.csv" <<'PY'
import csv, sys
rows = list(csv.DictReader(open(sys.argv[1])))
names = list(rows[0]) + ([] if 'spot' in rows[0] else ['spot'])
for r in rows: r['spot'] = {'pantry': 'Tall cabinet', 'fridge': 'Fridge door'}.get(r['place'], '')
w = csv.DictWriter(open(sys.argv[2], 'w', newline=''), names); w.writeheader(); w.writerows(rows)
PY
adb push "$OUT/spots.csv" /sdcard/Download/spots.csv > /dev/null
tap "^More$" -1 3
find "^Use a setup file$"; tap "^Use a setup file$" 1 3
tap "^Open the file$" 1 5
pick "^spots.csv$"
shot 72b-setup-again
dump
note "The same file with locations: $(texts 24)"
if sees "^Untick all$"; then tap "^Untick all$" 1 2; fi
shot 72c-only-locations
B=$(packs)
tap "^Set the locations$" 1 4
shot 72d-locations-set
note "Locations from a file: $B, then $(packs); $(kitchen | python3 -c "import json,sys; k=json.load(sys.stdin); n={s['id']: s['name'] for s in k['spots']}; import collections; print(dict(collections.Counter(n.get(p.get('spot'), '-') for p in k['packs'])))" 2> /dev/null)"
alive "the locations from a file"

# ---- a receipt: a picture, then an order as text ------------------------------------------------------------------
tap "^More$" -1 3
tap "^From a receipt$" 1 3
shot 73-receipt
tap "^Open a file$" 1 5
pick "^receipt.png$" 14
shot 74-receipt-read
dump
note "From a picture: $(texts 50)"
down
shot 75-receipt-more
B=$(packs)
tap "^Add [0-9]+ to the kitchen$" 1 4
shot 76-receipt-added
note "Receipt: $B, then $(packs)"
# the same as a PDF, as a screenshot that's picked, and with the camera (which sees no receipt here)
tap "^More$" -1 3
tap "^From a receipt$" 1 3
tap "^Open a file$" 1 5
pick "^order.pdf$" 14
shot 76b-pdf
dump
note "From a PDF: $(texts 14)"
back 2
tap "^More$" -1 3
tap "^From a receipt$" 1 3
# The newest is the first one in the phone's picker.
adb push "$OUT/receipt.png" /sdcard/Pictures/Screenshot_2.png > /dev/null; adb shell touch /sdcard/Pictures/Screenshot_2.png
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null 2>&1; sleep 2
tap "^Choose screenshots$" 1 6
shot 76c-picker
tap "^Photo taken on|^Screenshot|^Photo" 1 2
tap "^Add|^Done|^Select" -1 14
shot 76d-screenshot
dump
note "From a screenshot: $(texts 14)"
back 2
tap "^More$" -1 3
tap "^From a receipt$" 1 3
tap "^Photograph a paper receipt$" 1 8
tap "Shutter|shutter|Take photo" 1 4
tap "^Done$|^OK$|Accept|Confirm" 1 5
shot 76e-photo
tap "^Read it$" 1 8
shot 76f-nothing-found
dump
note "A photo without a receipt: $(texts 14)"
back 2
send "Order details
Delivered on Dec 26
Great Value Whole Milk, 128 fl oz
Qty 1
\$2.97
Great Value Large White Eggs, 18 Count
Qty 2
\$7.24
\$3.62 ea
Bounty Paper Towels, 6 Double Rolls
Qty 1
\$15.94
Fresh Cilantro Bunch, Each
Qty 1
\$0.87
Subtotal
\$27.02" 6
shot 77-order
dump
note "An order as text: $(texts 40)"
back 2; back 1
alive "the receipts"

# ---- what an AI app gives back ---------------------------------------------------------------------------------------
send "Here is your list:
\`\`\`csv
name,counts_as,size,count,left,place,spot,expires,opened,note,price,store
Kikkoman Soy Sauce,soy sauce,15 oz,1,half,fridge,fridge door,,yes,,,
Thai Kitchen Coconut Milk,coconut milk,13.66 oz,2,,pantry,,,,,2.48,Walmart
\`\`\`
Let me know!"
shot 78-list-from-ai
dump
note "A list from an AI app: $(texts 24)"
back 2
send "Two recipes:
\`\`\`
---
title: Garlic Butter Shrimp
servings: 4
time: 15 minutes
meal: dinner
---

Get out @shrimp{1%lb}, @butter{3%tbsp}, @garlic{4%cloves}(minced), @lemon{1}.

Melt the butter and cook the garlic for a minute.

Add the shrimp and cook until pink. Squeeze the lemon over them.

---
title: Simple Rice
servings: 4
meal: side
---

Get out @rice{1%cup}, @water{2%cups}, @salt{}.

Boil the water with the salt.

Add the rice, cover, and cook on low for 18 minutes.
\`\`\`"
shot 79-recipes-from-ai
dump
note "Recipes from an AI app: $(texts 24)"
back 2

# ---- the tools under More -----------------------------------------------------------------------------------------------
tap "^More$" -1 3
tap "^Convert amounts$" 1 3
shot 80-converter
tap "^All-purpose flour$" 1 2
shot 81-converter-flour
dump
note "A cup of flour: $(texts 50)"
back 2
tap "^AI prompts$" 1 3
shot 82-prompts-food
tap "^A recipe$" 1 2
shot 83-prompts-recipe
back 2
tap "^How to use this app$" 1 3
tap "^Adding a receipt$" 1 2
shot 84-guide
back 2

# ---- a backup file, written and read back --------------------------------------------------------------
tap "^More$" -1 2
find "^Backup$"; tap "^Backup$" 1 2
tap "Choose where" 1 5
dump
note "Where to save: $(texts 30)"
tap "^(SAVE|Save)$" -1 6
shot 26-backup-on
F=$(adb shell "ls -l '/sdcard/Download/Kitchen Confidential backup.zip'" 2>&1 | tail -1)
note "Backup file: $F"
find "Open a backup"; tap "Open a backup" 1 5
pick "^Kitchen Confidential backup.zip$"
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

# ---- larger letters, as set in the phone's settings ----------------------------------------------------------
adb shell cmd uimode night no
adb shell settings put system font_scale 1.3
adb shell am force-stop $PKG; sleep 1; adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 6
shot 43-large-kitchen
tap "^Recipes$" -1 5
adb shell input tap 400 1300; sleep 4
shot 44-large-recipe
tap "^Start cooking$" 1 4
shot 45-large-cooking
back 2; back 2
tap "^More$" -1 3; tap "^Convert amounts$" 1 3
shot 46-large-converter
back 2
adb shell settings put system font_scale 1.0; sleep 3
alive "larger letters"

# ---- installed over an older version ------------------------------------------------------------------------
if [ -f "$OLD" ]; then
  adb shell cmd uimode night no
  adb uninstall $PKG > /dev/null
  adb install -r -g "$OLD" > /dev/null || warn "The older version didn't install"
  adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 14
  tap "Use a setup file" 1 3
  tap "^Open the file$" 1 5
  pick "^setup.csv$"
  tap "Add 4[0-9] to the kitchen" 1 4
  send "Pot Roast
Serves 8
Ingredients
3 lb chuck roast
4 carrots
Directions
Braise 3 hours."
  tap "^Save$" -1 4
  B=$(packs)
  adb shell input keyevent KEYCODE_HOME; sleep 4
  V=$(adb shell dumpsys package $PKG | grep -m1 versionName | tr -d ' \r')
  adb install -r "$APK" > /dev/null || warn "It didn't install over the older version"
  adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 14
  shot 90-updated
  dump
  note "Update: $V with $B, then $(adb shell dumpsys package $PKG | grep -m1 versionName | tr -d ' \r') with $(packs). On screen: $(texts 12)"
  tap "^Save a backup$" 1 5
  dump
  note "Backup's name: $(texts 60 | grep -oE "Kitchen Confidential [^|]*zip" | head -1)"
  tap "^(SAVE|Save)$" -1 6
  shot 91-update-saved
  F=$(adb shell ls /sdcard/Download | grep -E "Confidential 0" | tr -d '\r' | head -1)
  adb pull "/sdcard/Download/$F" "$OUT/before.zip" > /dev/null 2>&1
  note "In that backup: $(python3 -c "import zipfile,json,sys; z=zipfile.ZipFile('$OUT/before.zip'); k=json.loads(z.read(next(n for n in z.namelist() if n.endswith('.json')))); print(len(k['packs']), 'packages;', [n for n in z.namelist()][:6])" 2>&1 | tail -1)"
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 6
  dump
  sees "Updated to" && warn "It asks again after the backup was saved"
  tap "^Recipes$" -1 6
  field "pot roast"
  sleep 4
  shot 92-recipes-after-update
  tap "^With swaps$" 1 3
  dump
  note "Recipes after the update: $(texts 40 | grep -oE "Pot Roast[^|]*.[^|]*" | head -2 | tr '\n' ' ')"
  alive "the update"
else
  echo "No older version to update from"
fi

crashes=$(adb logcat -d -b crash | grep -c "FATAL EXCEPTION")
if [ "$crashes" = "0" ]; then note "No crashes"; else warn "$crashes crash(es): see Android's crash log in the run log"; fi
echo "::group::The app's log"; applog | tail -80; echo "::endgroup::"
echo "::group::Android's crash log"; adb logcat -d -b crash | tail -150; echo "::endgroup::"
echo "::group::Android's log about the app"; adb logcat -d | grep -iE "kitchenconf|StrictMode|Choreographer.*Skipped|mlkit|ANR in" | tail -80; echo "::endgroup::"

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
