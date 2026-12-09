package io.github.shizukutanaka.popcoon.core

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * DeepLinks のコンシューマ側の受け入れ文法 (入口検証) の回帰テスト。
 * パリティハーネス (popcoon-tdd/kotlin_parity/run_deeplinks.sh) と同じ契約を固定する。
 */
class DeepLinksTest : StringSpec({

    "productKeyOrNull: 正規キーはラウンドトリップする" {
        DeepLinks.productKeyOrNull(DeepLinks.product("amazon:B0TEST001")) shouldBe "amazon:B0TEST001"
        DeepLinks.productKeyOrNull(DeepLinks.product("rakuten:shop:item-123")) shouldBe "rakuten:shop:item-123"
        DeepLinks.productKeyOrNull(DeepLinks.product("amazon:あいう")) shouldBe "amazon:あいう"
    }

    "productKeyOrNull: 空キーは null (遷移先の引数を供給できない)" {
        DeepLinks.productKeyOrNull("popcoon://product/") shouldBe null
    }

    "productKeyOrNull: '/' を含むキーは null (単一セグメントの遷移先に一致しない)" {
        DeepLinks.productKeyOrNull("popcoon://product/yahoo:store/itemcode") shouldBe null
        DeepLinks.productKeyOrNull("popcoon://product/amazon:B0TEST001/extra") shouldBe null
    }

    "productKeyOrNull: '?' '#' '%' を含むキーは null (URI 解釈で黙って化ける)" {
        DeepLinks.productKeyOrNull("popcoon://product/amazon:B0TEST001?ref=x") shouldBe null
        DeepLinks.productKeyOrNull("popcoon://product/amazon:B0TEST001#frag") shouldBe null
        DeepLinks.productKeyOrNull("popcoon://product/amazon:B0%20TEST") shouldBe null
    }

    "productKeyOrNull: platform:sku の形でないキーは null" {
        DeepLinks.productKeyOrNull("popcoon://product/foobar") shouldBe null
        DeepLinks.productKeyOrNull("popcoon://product/:B0TEST001") shouldBe null
        DeepLinks.productKeyOrNull("popcoon://product/amazon:") shouldBe null
        DeepLinks.productKeyOrNull("popcoon://product/amazon:B0 TEST") shouldBe null
    }

    "productKeyOrNull: 商品リンクでない URI は null" {
        DeepLinks.productKeyOrNull(DeepLinks.BARCODE) shouldBe null
        DeepLinks.productKeyOrNull(DeepLinks.WATCHLIST) shouldBe null
        DeepLinks.productKeyOrNull("popcoon://search?q=tv") shouldBe null
        DeepLinks.productKeyOrNull("https://amazon.co.jp/dp/B0") shouldBe null
    }
})
