package io.github.shizukutanaka.popcoon.core

/**
 * アプリ内ディープリンクの単一の真実源 (pure, Android 非依存)。
 *
 * 背景 (プロデューサ/コンシューマの継ぎ目): ディープリンク文字列は
 *  - プロデューサ: 通知 (`LocalNotificationManager.deepLinkUri`) / ウィジェット / ショートカット
 *  - コンシューマ: `MainActivity` のインテント解釈
 * の双方に散在し、片側だけ scheme/path を変えると黙って壊れる構造だった。
 * ここに集約し、生成 (`product`) と解析 (`productKeyOrNull` 等) を同じ定義から導く。
 * 純粋なのでラウンドトリップ性 (product → productKeyOrNull == 元キー) を単体検証できる。
 */
object DeepLinks {
    const val SCHEME = "popcoon"
    const val BARCODE = "popcoon://barcode"
    const val WATCHLIST = "popcoon://watchlist"
    const val SEARCH = "popcoon://search"
    const val PRODUCT_PREFIX = "popcoon://product/"

    /** productKey から商品詳細ディープリンクを生成する (プロデューサ側)。 */
    fun product(productKey: String): String = "$PRODUCT_PREFIX$productKey"

    /**
     * 商品ディープリンクなら productKey を返す。違えば null (コンシューマ側)。
     *
     * 受け入れ文法の検証もここで行う。ディープリンクは外部アプリ/ブラウザからも
     * 送られ得る信頼境界であり、検証なしで通すと:
     *  - '/' を含むキーや空キーは遷移先ルート "detail/{productKey}" (引数は単一
     *    パスセグメント) に一致せず、navigate() が例外で落ちる (アプリ全体が停止)
     *  - '?' / '#' / '%' を含むキーは URI 解釈で引数が切り詰め・復号され、
     *    リンクが指す商品とは別の商品が黙って開く
     * ため、遷移先 (ProductDetailViewModel.isValidProductKey) と同じ
     * "platform:sku" (両側非空) の文法に加え、遷移で壊れる文字を入口で弾く。
     * repo 内の全プロデューサ (UrlClassifier の抽出パターン・各 EC API の SKU・
     * skuFromUrl の単一セグメント抽出) はこの文法を満たすため、正規リンクは不変。
     * 不正なリンクは null → MainActivity 側で分類不能 (ShareUnrecognized) に倒れる。
     */
    fun productKeyOrNull(uri: String): String? {
        if (!uri.startsWith(PRODUCT_PREFIX)) return null
        val key = uri.removePrefix(PRODUCT_PREFIX)
        return if (isAcceptableProductKey(key)) key else null
    }

    /** 外部ディープリンクとして受け入れ可能な productKey か (検証根拠は [productKeyOrNull] 参照)。 */
    private fun isAcceptableProductKey(key: String): Boolean {
        if (key.isEmpty()) return false
        if (key.any { it.isWhitespace() || it.isISOControl() }) return false
        if (key.any { it == '/' || it == '?' || it == '#' || it == '%' }) return false
        val parts = key.split(":", limit = 2)
        return parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()
    }

    fun isBarcode(uri: String): Boolean = uri == BARCODE
    fun isWatchlist(uri: String): Boolean = uri == WATCHLIST
    fun isSearch(uri: String): Boolean = uri.startsWith(SEARCH)
}
