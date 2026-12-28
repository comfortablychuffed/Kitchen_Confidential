// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.Context
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.kitchenconfidential.core.*

/** What a barcode is: scanned before, on the phone's own list (USDA), or at Open Food Facts. */
class Lookup(private val app: Context) {
    /** The list is read where it lies, inside the app. */
    val list: ProductList? by lazy {
        try {
            val fd = app.assets.openFd("data/products.bin")
            val ch = FileInputStream(fd.fileDescriptor).channel
            ProductList { at, n ->
                val b = ByteBuffer.allocate(n)
                while (b.hasRemaining()) if (ch.read(b, fd.startOffset + at + b.position()) < 0) break
                b.array()
            }
        } catch (e: FileNotFoundException) {
            Logs.add("error", "This build has no product list in it")
            null
        } catch (e: Exception) {
            Logs.error("the product list", e)
            null
        }
    }

    suspend fun find(b: Barcode, book: FoodBook, online: Boolean): Product? = withContext(Dispatchers.IO) { onPhone(b, book) ?: if (online) online(b, book) else null }

    /** On the list that's inside the app. */
    fun onPhone(b: Barcode, book: FoodBook): Product? = try {
        list?.find(b.code)?.product(book)
    } catch (e: Exception) {
        Logs.error("looking up ${b.code}", e)
        null
    }

    /** At Open Food Facts. Waits for the answer: not for the main thread. */
    fun online(b: Barcode, book: FoodBook): Product? {
        if (b.store != null) return null
        return try {
            val url = "https://world.openfoodfacts.org/api/v2/product/${b.code}.json?fields=product_name,product_name_en,generic_name,brands,quantity,categories_tags"
            Product.openFoodFacts(String(Net.get(url)), book)
        } catch (e: Net.Refused) {
            if (e.code != 404) Logs.add("error", "Open Food Facts: $e")
            null
        } catch (e: Exception) {
            Logs.add("offline", "Open Food Facts for ${b.code}: $e")
            null
        }
    }
}
