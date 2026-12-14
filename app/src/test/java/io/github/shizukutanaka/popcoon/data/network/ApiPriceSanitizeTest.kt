package io.github.shizukutanaka.popcoon.data.network

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * 公式 API マッパー (Rakuten/Yahoo/Amazon PA-API) の価格サニタイズを固定する回帰テスト。
 *
 * 契約は JSON-LD 経路 (parseJsonLdPrice) と同一: 負・非有限・1e15 超は価格不明 (0)。
 * 修正前は負値が素通りして Product.realPrice が負になり、Amazon の amount (Double) は
 * 巨大値が Long.MAX_VALUE に飽和して totalPrice 加減算がオーバーフローしていた。
 */
class ApiPriceSanitizeTest : StringSpec({

    // ── sanitizeApiPrice(Long) ──────────────────────────────────────────────
    "Long: 負値は 0" {
        sanitizeApiPrice(-500L) shouldBe 0L
        sanitizeApiPrice(-1L) shouldBe 0L
        sanitizeApiPrice(Long.MIN_VALUE) shouldBe 0L
    }

    "Long: 1e15 超と Long.MAX_VALUE は 0" {
        sanitizeApiPrice(1_000_000_000_000_001L) shouldBe 0L
        sanitizeApiPrice(Long.MAX_VALUE) shouldBe 0L
    }

    "Long: 通常価格と境界値 (1e15 ちょうど, 0) は不変" {
        sanitizeApiPrice(1980L) shouldBe 1980L
        sanitizeApiPrice(0L) shouldBe 0L
        sanitizeApiPrice(1_000_000_000_000_000L) shouldBe 1_000_000_000_000_000L
    }

    // ── sanitizeApiPrice(Double?) ───────────────────────────────────────────
    "Double: 負値は 0" {
        sanitizeApiPrice(-500.0) shouldBe 0L
        sanitizeApiPrice(-0.5) shouldBe 0L
        sanitizeApiPrice(Double.NEGATIVE_INFINITY) shouldBe 0L
    }

    "Double: NaN / Infinity / null は 0" {
        sanitizeApiPrice(Double.NaN) shouldBe 0L
        sanitizeApiPrice(Double.POSITIVE_INFINITY) shouldBe 0L
        sanitizeApiPrice(null) shouldBe 0L
    }

    "Double: 1e15 超・巨大値 (Long 飽和元) は 0" {
        sanitizeApiPrice(1e26) shouldBe 0L        // 修正前は Long.MAX_VALUE に飽和
        sanitizeApiPrice(1.5e15) shouldBe 0L
        sanitizeApiPrice(Double.MAX_VALUE) shouldBe 0L
    }

    "Double: 通常価格と境界値 (1e15 ちょうど) は不変、小数は切り捨て" {
        sanitizeApiPrice(1980.0) shouldBe 1980L
        sanitizeApiPrice(0.0) shouldBe 0L
        sanitizeApiPrice(1e15) shouldBe 1_000_000_000_000_000L
        sanitizeApiPrice(1980.9) shouldBe 1980L
    }

    // ── sanitizeApiPoints(Int?) ────────────────────────────────────────────
    "Points: null と負値は 0" {
        sanitizeApiPoints(null) shouldBe 0L
        sanitizeApiPoints(-500) shouldBe 0L
        sanitizeApiPoints(-1) shouldBe 0L
        sanitizeApiPoints(Int.MIN_VALUE) shouldBe 0L
    }

    "Points: 0 と正常値は Long 化して不変" {
        sanitizeApiPoints(0) shouldBe 0L
        sanitizeApiPoints(100) shouldBe 100L
        sanitizeApiPoints(2_000_000) shouldBe 2_000_000L
        sanitizeApiPoints(Int.MAX_VALUE) shouldBe Int.MAX_VALUE.toLong()
    }

    // ── マッパー適用 (Rakuten / Yahoo) ─────────────────────────────────────
    fun rakutenItem(price: Int) = RakutenResponse.RakutenItem(
        itemCode = "c", itemName = "t", itemPrice = price,
        itemUrl = "u", shopName = "s",
    ).toProduct()

    fun yahooHit(price: Int, defaultPrice: Int? = null) = YahooResponse.Hit(
        code = "c", name = "t", price = price, url = "u",
        priceLabel = defaultPrice?.let { YahooResponse.PriceLabel(defaultPrice = it) },
    ).toProduct()

    "Rakuten: 負の itemPrice は realPrice/listPrice が 0 (修正前は負値が素通り)" {
        rakutenItem(-500).realPrice shouldBe 0L
        rakutenItem(-500).listPrice shouldBe 0L
        rakutenItem(1980).realPrice shouldBe 1980L
    }

    "Yahoo: 負の price/defaultPrice は 0 (computedListPrice 経由も含む)" {
        yahooHit(-500).realPrice shouldBe 0L
        yahooHit(-500).listPrice shouldBe 0L
        yahooHit(1000, defaultPrice = -200).listPrice shouldBe 0L
        yahooHit(1980, defaultPrice = 2980).listPrice shouldBe 2980L
    }
})
