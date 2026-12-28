# Kitchen Confidential

A kitchen tracker and recipe finder for Android. It keeps a list of the food you have, finds recipes you can make with it, and writes the grocery list for what's missing.

- **Kitchen:** scan a barcode, check the size and date, done. Pantry, fridge and freezer, with best-by dates (typed, or a sensible guess), what's open, and how much is left. By type of food, by date or by location, in groups that fold. Name the spots in your kitchen and take pictures of them.
- **Receipts:** a photo of a paper one, or screenshots or a PDF of an order from Walmart, Sam's Club or another store, adds the whole trip at once. You look it over first.
- **Recipes:** Make now, With swaps (beef for chicken, shallots for onions), Missing 1, Missing 2, the ones that use up what expires first at the top. Filter by meal, time and favorites.
- **Cooking:** set the number of servings, see everything in one unit, and check off the steps one by one. Tap an ingredient for what else would do, or to say it went bad. Keep notes for next time. "Made it" takes what you used out of the kitchen.
- **Leftovers:** go in the fridge or freezer as servings, with a label to print: a QR code this app reads, and the same in words.
- **Groceries:** missing ingredients and things running low, by section of the store. Checking something off puts it in the kitchen.
- **AI apps:** prompts to copy, so ChatGPT, Claude or Gemini turns a video of your shelves or a link to a recipe into a file this app opens.
- **Weekly review:** take a photo of a snack or a shelf any time, and set what's left once a week.

In the app, **More, How to use this app** explains each part. The same text is in [guide.md](core/src/main/resources/kc/guide.md).

No account and no ads. What's in your kitchen stays on the phone and in the backups you choose.

## Install

You need a phone with Android 8 or newer (any phone from about 2017 on).

1. Open the [Actions tab](https://github.com/comfortablychuffed/Kitchen_Confidential/actions), the newest green run of "Android app", and download `kitchen-confidential-…` under **Artifacts**. (Or take the APK from the [Releases page](https://github.com/comfortablychuffed/Kitchen_Confidential/releases), when there is one.)
2. Unzip it and open the `.apk` on the phone. The first time, Android asks to allow installs from your browser or Files app.
3. A newer version installs over the older one and keeps everything. From 0.2.0 on, the app then offers a backup of how things were before.

Every APK is signed with the same key. Its certificate's SHA-256 is
`B3:CD:25:80:C1:25:F8:8C:1E:1A:81:BC:FF:A5:DC:6C:52:A4:6E:CC:91:0B:25:DA:C5:0F:70:C5:91:F1:C1:DA`

## Filling the kitchen the first time

Mix these any way you like:

- **Scan everything.** With "Fast" on, anything the app recognizes goes straight in.
- **Tick off the basics:** spices, baking, condiments, produce.
- **A setup file** made from a video or photos of your shelves. Send them to Claude or another AI app with [this text](core/src/main/resources/kc/prompt-food.txt) (it's in the app too, under More, AI prompts), save the file it gives you, and open it in the app. [What's in such a file](docs/setup-file.md).
- **Receipts** from the last few weeks.

## What goes over the internet

| What | When |
| --- | --- |
| A barcode, to [Open Food Facts](https://world.openfoodfacts.org) | Only when it isn't on the phone's own list. Can be switched off. The ones on a receipt too. |
| Search words and ingredient names, to [recipes.cooklang.org](https://recipes.cooklang.org) | When you search online |
| Recipe pages and pictures, from the sites they're on | When you open one |
| TheMealDB's recipes | When you tap "Get them" |

Nothing else. Photos, receipts and recipe cards are read on the phone, and the error log only leaves it when you send it. The AI prompts are only text to copy: the app itself doesn't talk to any AI service.

## Recipes are plain text

Every recipe is saved as a [Cooklang](https://cooklang.org) file, wherever it came from: plain text anyone can read, with the amounts marked. `@ground beef{1%lb}` is a pound of ground beef. That's what "Send the recipe file" sends, and any app that reads Cooklang can open it.

To have an AI app write one from a link, a photo or a message, there's [a prompt for it](core/src/main/resources/kc/prompt-recipe.txt). Several files, or several recipes in one file, open at once.

The app doesn't collect recipes from sites by itself. It reads the recipe on a page you have open, when you tap Save, and keeps the link.

## How it's built

Kotlin and Jetpack Compose, in three parts:

- `core/`: everything that isn't Android (amounts, food names, dates, swaps, matching, recipe files, backups). Plain Kotlin with no libraries, and where the tests are.
  - `core/src/main/resources/kc/foods.txt`: the foods, with weights, storage times and other names
  - `core/src/main/resources/kc/swaps.txt`: what can stand in for what
  - `core/src/main/resources/kc/shelves.txt`: what a store shelf says about a product
  - `core/src/main/resources/kc/receipts.txt`: how stores shorten names, and what on a receipt isn't food
  - `core/src/main/resources/kc/guide.md` and `prompt-*.txt`: the guide and the AI prompts in the app
- `tools/`: makes the data packed into the app: 433,000 products by barcode from the USDA, and the starter recipes. [scripts/data/sources.json](scripts/data/sources.json) says from what.
- `app/`: the screens, camera, storage and reminders.

GitHub builds it on every push, runs the tests, checks the signature, and goes through the app on an emulated phone (`scripts/ci/smoke.sh`).

```
./gradlew :core:test                                    # the logic
./gradlew :tools:installDist && scripts/data/build.sh   # the data (a 430 MB download the first time)
./gradlew :app:assembleDebug                            # an app to try
```

**A release:** raise `app.version` in `gradle.properties`, add a part to [CHANGELOG.md](CHANGELOG.md), then make a release on GitHub with a new tag like `v0.2.0`. The build adds the APK to it.

**Signing:** `signing/release.p12.enc` is the key, encrypted. The repository secret `KC_KEYSTORE_PASSWORD` unlocks it. Keep that password somewhere safe: without it no update can install over the app.

### Adding nutrition later

The pieces are already kept, nothing shows them yet:

- Each product in the list carries its USDA number (`ProductList.Row.usda`), which leads to its nutrition facts.
- Recipes saved from a page keep the page's own numbers in the file (`nutrition-calories`, `nutrition-protein` and so on).
- `Food.grams()` turns any amount of any food into grams, which is what nutrition tables are per.

So it takes a table of facts per 100 g by food, a field on `Pack` for what the package says, and a line on the recipe page.

## License and sources

The app is free software under the [GNU GPL, version 3](LICENSE).

- Products: [USDA FoodData Central](https://fdc.nal.usda.gov), Branded Foods (public domain); [Open Food Facts](https://world.openfoodfacts.org) (Open Database License)
- Storage times for meat, fish, eggs, deli foods and leftovers: the USDA and FDA [cold storage chart](https://www.foodsafety.gov/food-safety-charts/cold-food-storage-charts). The rest are typical times.
- Starter recipes: [Tabular Recipes](https://github.com/johnhkchen/tabular-recipes) by John Chen and [recipes](https://github.com/jpeckhamlorenz/recipes) by James Lorenz (MIT), and [Public Domain Recipes](https://github.com/ronaldl29/public-domain-recipes) (public domain)
- [TheMealDB](https://www.themealdb.com): free for personal use. If the app is ever published in a store, it needs their supporter key.
- Icons: [Material Symbols](https://github.com/google/material-design-icons) (Apache 2.0). Headings: [Barlow Condensed](https://github.com/jpt/barlow) (SIL Open Font License).
