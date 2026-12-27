#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Makes the data packed into the app, from the sources named in sources.json:
#   app/src/main/assets/data/products.bin  products by barcode (USDA)
#   app/src/main/assets/data/starter.bin    the starter recipes
# Run by the build on GitHub; to do it by hand: ./gradlew :tools:installDist, then this.
set -euo pipefail
cd "$(dirname "$0")/../.."
SRC=scripts/data/sources.json
OUT=app/src/main/assets/data
TMP="${RUNNER_TEMP:-data-cache}/sources"
TOOLS="tools/build/install/tools/lib/*"
mkdir -p "$OUT" "$TMP/starter"
get() { python3 -c "import json,sys; d=json.load(open('$SRC')); print(eval(sys.argv[1]))" "$1"; }

for i in $(seq 0 $(($(get "len(d['starter'])") - 1))); do
  ID=$(get "d['starter'][$i]['id']"); REPO=$(get "d['starter'][$i]['repo']"); COMMIT=$(get "d['starter'][$i]['commit']")
  if [ ! -d "$TMP/starter/$ID/.git" ]; then
    mkdir -p "$TMP/starter/$ID"
    git -C "$TMP/starter/$ID" init -q
    git -C "$TMP/starter/$ID" fetch -q --depth 1 "$REPO" "$COMMIT"
    git -C "$TMP/starter/$ID" checkout -q FETCH_HEAD
  fi
done
java -Dfile.encoding=UTF-8 -cp "$TOOLS" StarterKt "$TMP/starter" "$SRC" "$OUT/starter.bin"

DATE=$(get "d['products']['version']")
WANT="$DATE $(cat tools/src/main/kotlin/Products.kt core/src/main/kotlin/org/kitchenconfidential/core/{ProductList,Barcode,Units}.kt | sha256sum | cut -c1-16)"
if [ "$(cat "$OUT/products.txt" 2> /dev/null)" != "$WANT" ]; then
  ZIP="$TMP/branded-$DATE.zip"
  [ -s "$ZIP" ] || curl -fsSL --retry 5 --retry-delay 20 -o "$ZIP" "$(get "d['products']['url']")"
  java -Xmx6g -Dfile.encoding=UTF-8 -cp "$TOOLS" ProductsKt "$ZIP" "$DATE" "$OUT/products.bin"
  echo "$WANT" > "$OUT/products.txt"
fi
ls -l "$OUT"
