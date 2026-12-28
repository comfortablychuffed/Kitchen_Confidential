// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kitchenconfidential.core.*
import zxingcpp.BarcodeReader

/** What only a phone can do: reading barcodes, photos and web pages. */
class PhoneTest {
    private val phone = InstrumentationRegistry.getInstrumentation()

    private fun code(text: String, format: BarcodeFormat): Bitmap {
        val m = MultiFormatWriter().encode(text, format, 500, 220)
        val out = Bitmap.createBitmap(700, 420, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.WHITE)
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) out.setPixel(x + 100, y + 100, Color.BLACK)
        return out
    }

    private fun scan(b: Bitmap): BarcodeReader.Result? {
        val r = BarcodeReader()
        r.options.apply { formats = setOf(BarcodeReader.Format.EAN_13, BarcodeReader.Format.EAN_8, BarcodeReader.Format.UPC_A, BarcodeReader.Format.UPC_E, BarcodeReader.Format.QR_CODE); tryHarder = true; tryRotate = true }
        return r.read(b).firstOrNull()
    }

    @Test fun barcodes() {
        assertEquals("011213384306", Barcode.of(scan(code("011213384306", BarcodeFormat.UPC_A))!!.text)?.code)
        assertEquals("4099100074031", Barcode.of(scan(code("4099100074031", BarcodeFormat.EAN_13))!!.text)?.code)
        assertEquals("96385074", Barcode.of(scan(code("96385074", BarcodeFormat.EAN_8))!!.text)?.code)
        val e = scan(code("01234565", BarcodeFormat.UPC_E))!!
        assertEquals("012345000065", Barcode.of(e.text, e.format == BarcodeReader.Format.UPC_E)?.code)
        val recipe = Draft("Eggs", listOf("2 eggs", "1 tbsp butter"), listOf("Fry them.")).cook()
        val m = MultiFormatWriter().encode(recipe, BarcodeFormat.QR_CODE, 600, 600)
        val qr = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        for (y in 0 until 600) for (x in 0 until 600) qr.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
        assertEquals(recipe, scan(qr)!!.text)
    }

    @Test fun aRecipeCardFromAPhoto() {
        val lines = listOf("Skillet Cornbread", "Serves 8", "Ingredients", "1 cup cornmeal", "1 cup flour", "1 tbsp baking powder", "2 eggs", "1 cup milk", "4 tbsp butter, melted", "Directions", "Heat the oven to 425 degrees.", "Mix the dry things, then stir in the rest.", "Bake for 22 minutes.")
        val b = Bitmap.createBitmap(1200, 1500, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.rgb(250, 246, 236))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 36, 32); textSize = 46f }
        lines.forEachIndexed { i, l -> c.drawText(l, 90f, 130f + i * 100f, p) }
        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val text = Tasks.await(reader.process(InputImage.fromBitmap(b, 0)), 60, TimeUnit.SECONDS).textBlocks.joinToString("\n") { it.text }
        val d = TextRecipe.parse(text)
        assertEquals(text, "Skillet Cornbread", d.title)
        assertEquals(text, 6, d.ingredients.size)
        assertEquals(text, 8.0, d.servings!!, 0.0)
        assertEquals(text, 3, d.steps.size)
        assertEquals(listOf("cornmeal", "flour", "baking-powder", "egg", "milk", "butter"), Card.of("x", Cook.parse(d.cook()), "mine", Core.foods).needs.map { it.foods.first() })
    }

    // ---- receipts and labels -----------------------------------------------------------------

    private val today = Days.of(java.time.LocalDate.of(2026, 12, 27))

    private fun file(b: Bitmap): File = File.createTempFile("test", ".jpg", phone.targetContext.cacheDir).also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) } }

    private fun foods(lines: List<String>): List<String> =
        Receipts.rows(Receipts.read(lines, today), Kitchen(), Core.foods, today) { _, _ -> null }.map { (it.food?.key ?: "-") + " " + it.count + (it.out?.let { o -> " ($o)" } ?: "") }

    @Test fun aPhotoOfAPaperReceipt() {
        val lines = Samples.register.trimIndent().lines()
        val b = Bitmap.createBitmap(1500, 220 + lines.size * 62, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.rgb(196, 188, 176)) // the counter
        c.rotate(1.2f, b.width / 2f, b.height / 2f) // nobody holds a phone quite straight
        c.drawRect(190f, 40f, 1310f, b.height - 40f, Paint().apply { color = Color.rgb(250, 249, 246) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(58, 56, 60); typeface = Typeface.MONOSPACE; textSize = 38f }
        val columns = Regex("^(.*?) (\\d{12}\\S*(?: F)?)(?: (.*))?$")
        lines.forEachIndexed { i, l ->
            val y = 130f + i * 62f
            val m = columns.find(l)
            if (m == null) c.drawText(l, 230f, y, p) else {
                c.drawText(m.groupValues[1], 230f, y, p)
                c.drawText(m.groupValues[2], 600f, y, p)
                val price = m.groupValues[3]
                c.drawText(price, 1270f - p.measureText(price), y, p)
            }
        }
        val read = runBlocking { Reader.picture(file(b)) }
        assertEquals(read.joinToString("\n"), listOf("heavy-cream 1", "black-bean 4", "banana 1", "onion 1", "- 1 (Not food)", "tomato-sauce 2"), foods(read))
        assertEquals("Walmart", Receipts.read(read, today).store)
    }

    private val delivered = listOf("milk 1", "black-bean 4", "banana 1", "spinach 1", "greek-yogurt 2", "- 1 (Not food)", "- 1 (Not food)", "tomato 1", "short-pasta 1 (Didn't come)", "short-pasta 1", "cilantro 1 (Didn't come)")

    /** One scrolling screenshot of a whole order: 1080 dots wide and several screens tall. */
    @Test fun aTallScreenshotOfAnOrder() {
        val lines = Samples.delivery.trimIndent().lines()
        val b = Bitmap.createBitmap(1080, 200 + lines.size * 84, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(46, 47, 50); textSize = 39f }
        val gray = Paint().apply { color = Color.rgb(226, 230, 236) }
        lines.forEachIndexed { i, l ->
            val y = 140f + i * 84f
            if (l.startsWith("Qty")) c.drawRect(40f, y - 130f, 200f, y + 20f, gray) // the product's picture
            // Names that don't fit go on on the next line.
            c.drawText(if (l.length > 42) l.take(42).substringBeforeLast(' ') else l, 240f, y, p)
            if (l.length > 42) c.drawText(l.substring(l.take(42).substringBeforeLast(' ').length).trim().take(44), 240f, y + 42f, p)
        }
        val read = runBlocking { Reader.picture(file(b)) }
        assertEquals(read.joinToString("\n"), delivered, foods(read))
    }

    @Test fun anOrderSavedAsAPdf() {
        val lines = Samples.delivery.trimIndent().lines()
        val f = File.createTempFile("order", ".pdf", phone.targetContext.cacheDir)
        val doc = PdfDocument()
        lines.chunked(40).forEachIndexed { n, l ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(612, 792, n + 1).create())
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 10.5f }
            l.forEachIndexed { i, x -> page.canvas.drawText(x, 60f, 60f + i * 17f, p) }
            doc.finishPage(page)
        }
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        val read = Receipts.join(runBlocking { Reader.pdf(f) })
        assertEquals(read.joinToString("\n"), delivered, foods(read))
    }

    @Test fun aPrintedLabelScansBack() {
        val l = Label("a1b2c3d4-e5f", "Slow Cooker White Chicken Chili with Green Chiles", Amt(3.0, U.SERVING), today, today + 90, true, listOf("chicken breast", "white beans", "chicken broth", "green chiles", "onion", "garlic", "cumin"))
        for (size in LabelSize.entries) {
            val b = LabelArt.draw(phone.targetContext, l, size)
            assertEquals((size.wide * 300).toInt(), b.width)
            // As printed, and as small as a phone sees it from an arm's length.
            assertEquals(size.name, l, Label.read(scan(b)?.text.orEmpty()))
            val far = Bitmap.createScaledBitmap(b, b.width * 5 / 9, b.height * 5 / 9, true)
            assertEquals("$size from afar", l, Label.read(scan(far)?.text.orEmpty()))
        }
        val pdf = LabelArt.pdf(List(5) { LabelArt.draw(phone.targetContext, l, LabelSize.MEDIUM) }, LabelSize.MEDIUM)
        assertEquals("%PDF", String(pdf, 0, 4))
    }

    private fun open(html: String): PageReader.Page {
        val done = CountDownLatch(1)
        var out: PageReader.Page? = null
        phone.runOnMainSync {
            val w = WebView(phone.targetContext)
            w.settings.javaScriptEnabled = true
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, url: String) { v.evaluateJavascript(PageReader.SCRIPT) { out = PageReader.read(it, "https://kitchen.test/chili/"); done.countDown() } }
            }
            w.loadDataWithBaseURL("https://kitchen.test/chili/", html, "text/html", "utf-8", null)
        }
        assertTrue("the page never loaded", done.await(60, TimeUnit.SECONDS))
        return out!!
    }

    @Test fun aPageWithRecipeData() {
        val p = open("""<html><head><title>Easy Chili | Test Kitchen</title><meta property="og:image" content="https://kitchen.test/og.jpg">
<script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"WebPage","name":"Easy Chili"},{"@type":["Recipe"],"name":"Easy &quot;Weeknight&quot; Chili","recipeYield":["6","6 servings"],"prepTime":"PT10M","cookTime":"PT35M",
"recipeIngredient":["1 lb ground beef","2 cloves garlic, minced","1 (15 oz.) can black beans","\u00bd cup sour cream (optional)"],
"recipeInstructions":[{"@type":"HowToSection","name":"Cook","itemListElement":[{"@type":"HowToStep","text":"Brown the beef with the garlic."},{"@type":"HowToStep","text":"Add the beans and simmer 30 minutes."}]}],"nutrition":{"@type":"NutritionInformation","calories":"412 kcal"}}]}</script></head><body><h1>Easy Chili</h1></body></html>""")
        val r = Cook.parse(p.recipe!!.cook())
        assertEquals("Easy \"Weeknight\" Chili", r.title)
        assertEquals(6.0, r.servings!!, 0.0)
        assertEquals(45, r.minutes)
        assertEquals("https://kitchen.test/chili/", r.url)
        assertEquals("https://kitchen.test/og.jpg", r.image)
        assertEquals(listOf("ground beef", "garlic", "black beans", "sour cream"), r.ings.map { it.name })
        assertEquals(Amt(15.0, U.OZ), r.ings[2].each)
        assertTrue(r.ings[3].optional)
        assertEquals(2, r.method.size)
        assertEquals("412 kcal", r.meta["nutrition-calories"])
    }

    @Test fun aPageWithoutItOnlyMarkedText() {
        val p = open("""<html><head><title>Toast</title></head><body><div itemscope itemtype="https://schema.org/Recipe"><h2 itemprop="name">Cinnamon Toast</h2><ul><li itemprop="recipeIngredient">2 slices bread</li><li itemprop="recipeIngredient">1 tbsp butter</li><li itemprop="recipeIngredient">1 tsp cinnamon sugar</li></ul><ol itemprop="recipeInstructions"><li>Toast the bread.</li><li>Butter it and sprinkle.</li></ol></div></body></html>""")
        assertNotNull(p.recipe)
        assertEquals("Cinnamon Toast", p.recipe!!.title)
        assertEquals(3, p.recipe!!.ingredients.size)
        assertEquals(2, p.recipe!!.steps.size)
        assertEquals(null, open("<html><body><h1>About us</h1><p>We like food.</p></body></html>").recipe)
    }

    @Test fun theProductListOpensInsideTheApp() {
        // Only in a build with the data in it; the test build may not have it.
        val l = Lookup(phone.targetContext).list ?: return
        assertTrue(l.count > 200_000)
        assertEquals("cheddar", l.find("011213384306")?.product(Core.foods)?.food)
    }
}
