package io.github.shizukutanaka.popcoon.feature.export

import io.github.shizukutanaka.popcoon.data.db.WatchlistItem
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream

/**
 * WatchlistBackupManager の純粋な変換ロジックのテスト。
 * Context/DAO/Uri を要する export()/import() 本体は Android 依存のため対象外とし、
 * 往復の正しさを左右する DTO 変換 + JSON シリアライズのみを検証する。
 */
class WatchlistBackupManagerTest : StringSpec({

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    val sample = WatchlistItem(
        productKey = "amazon:B0TEST001",
        sku = "B0TEST001",
        title = "テスト商品",
        platform = "amazon",
        realPrice = 3980,
        listPrice = 4980,
        url = "https://amazon.co.jp/dp/B0TEST001",
        imageUrl = "https://example.com/img.jpg",
        addedAt = 1_700_000_000_000L,
        targetPrice = 3000,
        addedPrice = 4500,
        stockAlertEnabled = true,
        previousInStock = true,
        tag = "ガジェット",
        pendingPrice = 3500L,
    )

    "toBackupEntry → toWatchlistItem は主要フィールドを保持する (previousInStock を除く)" {
        val restored = sample.toBackupEntry().toWatchlistItem()
        restored shouldBe sample.copy(previousInStock = null)
    }

    "tag (フォルダ分類) もバックアップ・復元される" {
        sample.toBackupEntry().toWatchlistItem().tag shouldBe "ガジェット"
    }

    "pendingPrice (価格アラート保留観測値) もバックアップ・復元される" {
        sample.toBackupEntry().toWatchlistItem().pendingPrice shouldBe 3500L
    }

    "旧バックアップ (tag 列が無い) は tag=null として復元される (前方互換性)" {
        val minimalJson = """
            {"productKey":"amazon:OLD","sku":"OLD","title":"旧商品","platform":"amazon",
             "realPrice":1000,"listPrice":1500,"url":"https://example.com"}
        """.trimIndent()
        val decoded = json.decodeFromString(WatchlistBackupEntry.serializer(), minimalJson)
        decoded.tag.shouldBeNull()
    }

    "previousInStock (内部同期状態) は意図的にバックアップに含まれない" {
        sample.toBackupEntry().toWatchlistItem().previousInStock.shouldBeNull()
    }

    "旧バックアップ (pendingPrice 列が無い) は pendingPrice=null として復元される (前方互換性)" {
        val minimalJson = """
            {"productKey":"amazon:OLD","sku":"OLD","title":"旧商品","platform":"amazon",
             "realPrice":1000,"listPrice":1500,"url":"https://example.com"}
        """.trimIndent()
        val decoded = json.decodeFromString(WatchlistBackupEntry.serializer(), minimalJson)
        decoded.pendingPrice.shouldBeNull()
    }

    "JSON エンコード→デコードで WatchlistBackupEntry は往復で等価" {
        val entry = sample.toBackupEntry()
        val encoded = json.encodeToString(WatchlistBackupEntry.serializer(), entry)
        val decoded = json.decodeFromString(WatchlistBackupEntry.serializer(), encoded)
        decoded shouldBe entry
    }

    "複数件のリストも往復で等価" {
        val entries = listOf(
            sample.toBackupEntry(),
            sample.copy(productKey = "rakuten:shop:item-2", sku = "item-2").toBackupEntry(),
        )
        val encoded = json.encodeToString(ListSerializer(WatchlistBackupEntry.serializer()), entries)
        val decoded = json.decodeFromString(ListSerializer(WatchlistBackupEntry.serializer()), encoded)
        decoded shouldBe entries
    }

    "targetPrice/imageUrl が null でもエンコード・デコードできる" {
        val entry = sample.copy(targetPrice = null, imageUrl = null).toBackupEntry()
        val encoded = json.encodeToString(WatchlistBackupEntry.serializer(), entry)
        val decoded = json.decodeFromString(WatchlistBackupEntry.serializer(), encoded)
        decoded shouldBe entry
    }

    "旧バックアップ (新フィールド欠落) を欠落フィールドのデフォルト値でデコードできる (前方互換性)" {
        // stockAlertEnabled 等が存在しなかった旧バージョンの最小限 JSON を模擬。
        val minimalJson = """
            {"productKey":"amazon:OLD","sku":"OLD","title":"旧商品","platform":"amazon",
             "realPrice":1000,"listPrice":1500,"url":"https://example.com"}
        """.trimIndent()
        val decoded = json.decodeFromString(WatchlistBackupEntry.serializer(), minimalJson)
        decoded.stockAlertEnabled shouldBe false
        decoded.targetPrice.shouldBeNull()
        decoded.addedPrice shouldBe 0
    }

    "findBackupImportProblem は正常な複数件で null を返す" {
        val entries = listOf(
            sample.toBackupEntry(),
            sample.copy(productKey = "rakuten:shop:item-2", sku = "item-2").toBackupEntry(),
        )
        findBackupImportProblem(entries).shouldBeNull()
    }

    "findBackupImportProblem はちょうど MAX_BACKUP_ENTRIES 件なら null を返す" {
        val entries = (1..MAX_BACKUP_ENTRIES).map { index ->
            sample.toBackupEntry().copy(productKey = "entry:$index")
        }
        findBackupImportProblem(entries).shouldBeNull()
    }

    "findBackupImportProblem は MAX_BACKUP_ENTRIES + 1 件を too_many_entries として検出する" {
        val entries = (1..(MAX_BACKUP_ENTRIES + 1)).map { index ->
            sample.toBackupEntry().copy(productKey = "entry:$index")
        }
        findBackupImportProblem(entries) shouldBe "too_many_entries"
    }

    "findBackupImportProblem は blank productKey を blank_product_key として検出する" {
        val entries = listOf(
            sample.toBackupEntry().copy(productKey = " "),
            sample.copy(productKey = "rakuten:shop:item-2", sku = "item-2").toBackupEntry(),
        )
        findBackupImportProblem(entries) shouldBe "blank_product_key"
    }

    "findBackupImportProblem は重複 productKey を duplicate_product_key として検出する" {
        val entry = sample.toBackupEntry()
        findBackupImportProblem(listOf(entry, entry)) shouldBe "duplicate_product_key"
    }

    "findBackupImportProblem は負の realPrice を negative_price として検出する" {
        val entries = listOf(sample.toBackupEntry().copy(realPrice = -1))
        findBackupImportProblem(entries) shouldBe "negative_price"
    }

    "findBackupImportProblem は負の targetPrice を negative_price として検出する" {
        val entries = listOf(sample.toBackupEntry().copy(targetPrice = -1))
        findBackupImportProblem(entries) shouldBe "negative_price"
    }

    "findBackupImportProblem は上限を超える realPrice を price_out_of_range として検出する" {
        val entries = listOf(sample.toBackupEntry().copy(realPrice = 1_000_000_000_000_001L))
        findBackupImportProblem(entries) shouldBe "price_out_of_range"
    }

    "findBackupImportProblem は Long.MAX_VALUE の価格を price_out_of_range として検出する" {
        val entries = listOf(sample.toBackupEntry().copy(realPrice = Long.MAX_VALUE))
        findBackupImportProblem(entries) shouldBe "price_out_of_range"
    }

    "findBackupImportProblem は上限ちょうどの価格を受理する" {
        val entries = listOf(
            sample.toBackupEntry().copy(
                realPrice = 1_000_000_000_000_000L,
                listPrice = 1_000_000_000_000_000L,
                addedPrice = 1_000_000_000_000_000L,
                targetPrice = 1_000_000_000_000_000L,
                pendingPrice = 1_000_000_000_000_000L,
            ),
        )
        findBackupImportProblem(entries).shouldBeNull()
    }

    "findBackupImportProblem は上限を超える targetPrice/pendingPrice を price_out_of_range として検出する" {
        val base = sample.toBackupEntry()
        findBackupImportProblem(
            listOf(base.copy(targetPrice = 1_000_000_000_000_001L)),
        ) shouldBe "price_out_of_range"
        findBackupImportProblem(
            listOf(base.copy(pendingPrice = 1_000_000_000_000_001L)),
        ) shouldBe "price_out_of_range"
    }

    "findBackupImportProblem は負の addedAt を negative_added_at として検出する" {
        val entries = listOf(sample.toBackupEntry().copy(addedAt = -1))
        findBackupImportProblem(entries) shouldBe "negative_added_at"
    }

    "findBackupImportProblem は addedAt=0 を受理する" {
        val entries = listOf(sample.toBackupEntry().copy(addedAt = 0))
        findBackupImportProblem(entries).shouldBeNull()
    }

    "findBackupImportProblem は正の addedAt を受理する" {
        val entries = listOf(sample.toBackupEntry().copy(addedAt = 1_700_000_000_000L))
        findBackupImportProblem(entries).shouldBeNull()
    }

    "findBackupImportProblem は未来の addedAt も拒否しない (クランプ側で処理する)" {
        val entries = listOf(sample.toBackupEntry().copy(addedAt = Long.MAX_VALUE))
        findBackupImportProblem(entries).shouldBeNull()
    }

    "clampFutureAddedAt は未来の addedAt を nowMillis に寄せる" {
        val now = 1_700_000_000_000L
        val entries = listOf(sample.toBackupEntry().copy(addedAt = now + 86_400_000L))
        clampFutureAddedAt(entries, now).single().addedAt shouldBe now
    }

    "clampFutureAddedAt は Long.MAX_VALUE の addedAt も nowMillis に寄せる" {
        val now = 1_700_000_000_000L
        val entries = listOf(sample.toBackupEntry().copy(addedAt = Long.MAX_VALUE))
        clampFutureAddedAt(entries, now).single().addedAt shouldBe now
    }

    "clampFutureAddedAt は過去とちょうど現在ちょうどの addedAt を変えない" {
        val now = 1_700_000_000_000L
        val past = sample.toBackupEntry().copy(productKey = "k-past", addedAt = now - 1)
        val exact = sample.toBackupEntry().copy(productKey = "k-exact", addedAt = now)
        clampFutureAddedAt(listOf(past, exact), now) shouldBe listOf(past, exact)
    }

    "clampFutureAddedAt は混在リストで未来のエントリだけを寄せ、他のフィールドを変えない" {
        val now = 1_700_000_000_000L
        val past = sample.toBackupEntry().copy(productKey = "k-past", addedAt = now - 1000)
        val future = sample.toBackupEntry().copy(productKey = "k-future", addedAt = now + 1000)
        val clamped = clampFutureAddedAt(listOf(past, future), now)
        clamped[0] shouldBe past
        clamped[1] shouldBe future.copy(addedAt = now)
    }

    "clampFutureAddedAt は空リストを空のまま返す" {
        clampFutureAddedAt(emptyList(), 1_700_000_000_000L) shouldBe emptyList()
    }

    "readBackupBytes は通常サイズを内容どおり返す" {
        val payload = "backup-json".toByteArray(Charsets.UTF_8)
        val result = readBackupBytes(ByteArrayInputStream(payload), maxBytes = payload.size + 1)
            .shouldNotBeNull()
        result.toList() shouldBe payload.toList()
    }

    "readBackupBytes は上限ちょうどを受理する" {
        val payload = ByteArray(8) { it.toByte() }
        val result = readBackupBytes(ByteArrayInputStream(payload), maxBytes = payload.size)
            .shouldNotBeNull()
        result.toList() shouldBe payload.toList()
    }

    "readBackupBytes は上限を1バイト超過すると null を返す" {
        val payload = ByteArray(9)
        readBackupBytes(ByteArrayInputStream(payload), maxBytes = 8).shouldBeNull()
    }

    "readBackupBytes は空ストリームを空配列として返す" {
        readBackupBytes(ByteArrayInputStream(ByteArray(0)), maxBytes = 1)
            .shouldNotBeNull()
            .size shouldBe 0
    }

})
