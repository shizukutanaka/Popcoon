package io.github.shizukutanaka.popcoon.feature.watchlist

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/** 目標価格入力の境界を固定する回帰テスト。 */
class TargetPriceInputTest : StringSpec({

    "空白は解除として受理する" {
        isValidTargetPriceInput("") shouldBe true
        parseTargetPriceInput("") shouldBe null
    }

    "通常価格と上限ちょうどは受理する" {
        isValidTargetPriceInput("3980") shouldBe true
        parseTargetPriceInput("3980") shouldBe 3980L
        isValidTargetPriceInput("1000000000000000") shouldBe true
        parseTargetPriceInput("1000000000000000") shouldBe 1_000_000_000_000_000L
    }

    "上限超過と 0 は拒否する" {
        isValidTargetPriceInput("1000000000000001") shouldBe false
        isValidTargetPriceInput("0") shouldBe false
    }

    "数字以外を混ぜても数字部分が境界内なら従来どおり解釈する" {
        parseTargetPriceInput("¥3,980") shouldBe 3980L
        isValidTargetPriceInput("¥3,980") shouldBe true
    }
})
