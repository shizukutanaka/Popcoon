package io.github.shizukutanaka.popcoon.data.network

/**
 * YahooMapper.toProduct() の実行検証ハーネス (Android SDK 不要)。
 * run_yahoo.sh から Product.kt + YahooMapper.kt と一緒にコンパイル・実行する。
 * inStock → stockCount、listPrice/shipping ロジック、既存フィールド保全をアサートする。
 */
fun main() {
    fun hit(inStock: Boolean?, shipCode: Int? = null, defaultPrice: Int? = null, jan: String? = null) =
        YahooResponse.Hit(
            code = "y123", name = "商品Y", price = 3000, url = "https://y.com/y",
            priceLabel = defaultPrice?.let { YahooResponse.PriceLabel(defaultPrice = it) },
            review = YahooResponse.Review(rate = 4.2f, count = 8),
            image = YahooResponse.Image(medium = "https://img/y.jpg"),
            brand = YahooResponse.Brand(name = "ブランドY"),
            shipping = shipCode?.let { YahooResponse.Shipping(code = it) },
            inStock = inStock,
            janCode = jan,
        )

    val inS = hit(true).toProduct()
    val outS = hit(false).toProduct()
    val unknown = hit(null).toProduct()

    check(inS.stockCount == null && inS.isInStock) { "inStock=true -> null/in-stock" }
    check(outS.stockCount == 0 && !outS.isInStock) { "inStock=false -> 0/out-of-stock, got ${outS.stockCount}" }
    check(unknown.stockCount == null) { "inStock=null -> null" }

    // listPrice: defaultPrice 優先、無ければ price
    check(hit(true, defaultPrice = 4000).toProduct().listPrice == 4000L) { "listPrice should use defaultPrice" }
    check(hit(true).toProduct().listPrice == 3000L) { "listPrice should fall back to price" }

    // shipping: code==2 で送料無料、それ以外 500
    check(hit(true, shipCode = 2).toProduct().shippingFee == 0L) { "shipCode 2 -> free" }
    check(hit(true, shipCode = 1).toProduct().shippingFee == 500L) { "shipCode 1 -> 500" }
    check(hit(true).toProduct().shippingFee == 500L) { "no shipping -> 500" }

    // 既存フィールド保全
    check(inS.realPrice == 3000L && inS.brand == "ブランドY" && inS.reviewCount == 8 && inS.rating == 4.2f) {
        "existing field mapping broke"
    }

    // janCode: 正規化して Product.janCode に供給 (ProductMatcher の最優先一致)。
    check(hit(true, jan = "4901234567894").toProduct().janCode == "4901234567894") { "jan13 -> janCode" }
    check(hit(true, jan = "4901234-567894").toProduct().janCode == "4901234567894") { "jan with hyphen normalized" }
    check(hit(true, jan = "junk").toProduct().janCode == null) { "invalid jan -> null" }
    check(hit(true).toProduct().janCode == null) { "no jan -> null" }

    // ── 価格サニタイズ (JSON-LD と同契約: 負・1e15超は価格不明 0) ─────────────
    fun priced(p: Int, defaultPrice: Int? = null) = YahooResponse.Hit(
        code = "c", name = "t", price = p, url = "u",
        priceLabel = defaultPrice?.let { YahooResponse.PriceLabel(defaultPrice = it) },
    ).toProduct()
    check(priced(-500).realPrice == 0L) { "negative price must sanitize to 0" }
    check(priced(-500).listPrice == 0L) { "negative price listPrice must sanitize to 0" }
    check(priced(1000, defaultPrice = -200).listPrice == 0L) {
        "negative defaultPrice must sanitize to 0, got ${priced(1000, defaultPrice = -200).listPrice}"
    }
    check(priced(1980, defaultPrice = 2980).listPrice == 2980L) { "normal defaultPrice unchanged" }

    println("YAHOO MAPPER: all assertions passed (stockCount revived from inStock)")
}
