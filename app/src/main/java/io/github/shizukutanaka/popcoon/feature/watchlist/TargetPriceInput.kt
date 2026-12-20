package io.github.shizukutanaka.popcoon.feature.watchlist

import io.github.shizukutanaka.popcoon.core.MAX_SUPPORTED_PRICE_YEN

/** 目標価格入力から数字だけを抽出して Long へ変換する (全角数字・カンマ等は除去)。 */
internal fun parseTargetPriceInput(text: String): Long? =
    text.filter { it.isDigit() }.toLongOrNull()

/**
 * 目標価格入力として受理できるか。空白は解除 (null) を意味し、
 * 数字ありはアプリの円価格境界内だけを受理する。
 */
internal fun isValidTargetPriceInput(text: String): Boolean {
    if (text.isBlank()) return true
    val parsed = parseTargetPriceInput(text) ?: return false
    return parsed in 1..MAX_SUPPORTED_PRICE_YEN
}
