package io.github.shizukutanaka.popcoon.core

/**
 * アプリ内で円価格として扱う上限。商品 API/JSON-LD プロデューサ
 * (JsonLdStock.kt) と backend の PriceRecord 境界が既に 1e15 円で一致している。
 * これを超える値は実在価格を桁違いに上回り、差額率の `* 100` や送料込み加算が
 * Long オーバーフローして符号を反転させうる。
 */
internal const val MAX_SUPPORTED_PRICE_YEN: Long = 1_000_000_000_000_000L
