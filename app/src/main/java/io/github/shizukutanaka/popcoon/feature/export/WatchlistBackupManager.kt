package io.github.shizukutanaka.popcoon.feature.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.shizukutanaka.popcoon.R
import io.github.shizukutanaka.popcoon.core.MAX_SUPPORTED_PRICE_YEN
import io.github.shizukutanaka.popcoon.core.PopcoonLogger
import io.github.shizukutanaka.popcoon.data.db.WatchlistDao
import io.github.shizukutanaka.popcoon.data.db.WatchlistItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

// 1件数百バイトのバックアップが多数あっても余裕を持たせつつ、端末メモリの枯渇を防ぐ上限。
internal const val MAX_BACKUP_BYTES: Int = 10 * 1024 * 1024

// 1件の最小 JSON は約106バイトで、10MB のファイル上限だけでは約9.9万件まで入る。
// 件数上限が無いと復元が無制限に upsert を繰り返すため、正当なウォッチリストに十分な余裕を持たせた上限を置く。
internal const val MAX_BACKUP_ENTRIES: Int = 10_000

/**
 * ウォッチリストのバックアップ/復元 (JSON、全ユーザー無料)。
 *
 * `PriceHistoryCsvExporter` (Premium 限定) とは別機能: あちらは価格履歴の
 * *分析用データ抽出* が目的で `WatchlistItem` の全フィールドを含まない
 * (機種変更時の復元には使えない)。こちらは `WatchlistItem` を過不足なく
 * JSON にシリアライズし、機種変更・再インストール時の完全復元を可能にする
 * (機能過不足監査 B5: エクスポートのみでインポート手段が無かった、への対応)。
 *
 * Room エンティティを直接 `@Serializable` にせず専用 DTO を介するのは、
 * `PriceRecord`/`PriceCacheEntry` と同じ既存方針 (Room スキーマとシリアライズ
 * 形式を分離し、将来の Room マイグレーションがバックアップ形式に影響しないようにする)。
 *
 * 復元は upsert のみ (追加的マージ)。既存アイテムは productKey が一致すれば上書きされるが、
 * 削除は一切行わない — 復元操作でユーザーの現在のウォッチリストが失われることはない。
 */
@Singleton
class WatchlistBackupManager @Inject constructor(
    private val watchlistDao: WatchlistDao,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    sealed interface ImportResult {
        data class Success(val count: Int) : ImportResult
        data class Failure(val reason: String) : ImportResult
    }

    /**
     * バックアップファイルを生成。
     * @return 生成した JSON ファイルの URI (FileProvider 経由)。ウォッチリストが空なら null。
     */
    suspend fun export(context: Context): Uri? {
        val items = watchlistDao.observeAll().first()
        if (items.isEmpty()) return null

        val entries = items.map { it.toBackupEntry() }
        val jsonText = json.encodeToString(ListSerializer(WatchlistBackupEntry.serializer()), entries)

        val dir = File(context.cacheDir, "backups").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        dir.listFiles()?.forEach { f -> if (f.lastModified() < cutoff) f.delete() }
        val file = File(dir, "popcoon_watchlist_backup_${System.currentTimeMillis()}.json")
        file.writeText(jsonText, Charsets.UTF_8)

        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** Share Sheet を起動するインテントを生成。 */
    suspend fun shareIntent(context: Context): Intent? {
        val uri = export(context) ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            // ハードコードされた日本語件名は EN/KO/ZH ロケールに漏れていた
            // (商用リリース監査で発見)。context があるので直接 getString で解決する。
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.watchlist_backup_share_title))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * ファイルピッカーで選択された URI からウォッチリストを復元する。
     * 失敗 (不正な JSON、読み込み不能等) しても既存データは一切変更しない。
     *
     * 入口検証では件数上限超過、productKey が blank のエントリ、productKey の重複、負または
     * サポート上限超過の価格 (realPrice/listPrice/addedPrice、非 null の targetPrice/pendingPrice)、
     * 負の addedAt を弾く。
     * 検証は全件 upsert の前に行い、失敗時は DAO に一切触れず既存データを変更しない。
     *
     * 未来の addedAt は検証では弾かず、upsert 前に復元時刻へクランプする (clampFutureAddedAt)。
     * 端末の時計が進んだ状態で追加・バックアップされた正当な値があり得るため、未来値だけで
     * バックアップ全体を復元不能にはしない。一方、細工された巨大な未来値 (西暦9999年等) を
     * そのまま取り込むと、そのアイテムが追加日降順の先頭に固定され続け本来の並びが
     * 恒久的に歪むため、害の部分だけを無効化する。
     */
    suspend fun import(context: Context, uri: Uri): ImportResult {
        val bytes = try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return ImportResult.Failure("file_read_error")
            input.use { readBackupBytes(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PopcoonLogger.w(this, "ウォッチリスト復元: ファイル読み込み失敗 ${e.message}", e)
            return ImportResult.Failure("file_read_error")
        } ?: return ImportResult.Failure("file_too_large")
        val text = bytes.toString(Charsets.UTF_8)

        val entries = try {
            json.decodeFromString(ListSerializer(WatchlistBackupEntry.serializer()), text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PopcoonLogger.w(this, "ウォッチリスト復元: JSON 解析失敗 ${e.message}", e)
            return ImportResult.Failure("parse_error")
        }

        findBackupImportProblem(entries)?.let { reason ->
            PopcoonLogger.w(this, "ウォッチリスト復元: バックアップ入力が不正 ($reason)")
            return ImportResult.Failure(reason)
        }

        val normalized = clampFutureAddedAt(entries, System.currentTimeMillis())
        normalized.forEach { watchlistDao.upsert(it.toWatchlistItem()) }
        return ImportResult.Success(entries.size)
    }
}

internal fun readBackupBytes(input: java.io.InputStream, maxBytes: Int = MAX_BACKUP_BYTES): ByteArray? {
    val buffer = ByteArray(8 * 1024)
    val output = ByteArrayOutputStream()
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read > maxBytes - output.size()) return null
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

/**
 * バックアップ専用のシリアライズ可能 DTO。`WatchlistItem` の Room アノテーションと分離する。
 * `pendingPrice` はアラート誤発火防止の観測状態であり、完全復元のため含める。
 * 一方 `previousInStock` (内部同期状態) のみ意図的に含めない — 復元後は次回同期で自然に再構築される。
 */
@Serializable
internal data class WatchlistBackupEntry(
    val productKey: String,
    val sku: String,
    val title: String,
    val platform: String,
    val realPrice: Long,
    val listPrice: Long,
    val url: String,
    val imageUrl: String? = null,
    val addedAt: Long = 0,
    val targetPrice: Long? = null,
    val addedPrice: Long = 0,
    val stockAlertEnabled: Boolean = false,
    val tag: String? = null,
    val pendingPrice: Long? = null,
)

/**
 * 復元前の入口検証。問題が無ければ null、あれば短い識別子の理由を返す。
 * import() が upsert 前に呼び、失敗時は既存データを一切変更しない契約を守るために使う。
 */
internal fun findBackupImportProblem(entries: List<WatchlistBackupEntry>): String? {
    if (entries.size > MAX_BACKUP_ENTRIES) return "too_many_entries"
    if (entries.any { it.productKey.isBlank() }) return "blank_product_key"
    if (entries.map { it.productKey }.toSet().size != entries.size) return "duplicate_product_key"
    if (entries.any {
            it.realPrice < 0 ||
                it.listPrice < 0 ||
                it.addedPrice < 0 ||
                (it.targetPrice != null && it.targetPrice < 0) ||
                (it.pendingPrice != null && it.pendingPrice < 0)
        }
    ) return "negative_price"
    if (entries.any {
            it.realPrice > MAX_SUPPORTED_PRICE_YEN ||
                it.listPrice > MAX_SUPPORTED_PRICE_YEN ||
                it.addedPrice > MAX_SUPPORTED_PRICE_YEN ||
                (it.targetPrice != null && it.targetPrice > MAX_SUPPORTED_PRICE_YEN) ||
                (it.pendingPrice != null && it.pendingPrice > MAX_SUPPORTED_PRICE_YEN)
        }
    ) return "price_out_of_range"
    if (entries.any { it.addedAt < 0 }) return "negative_added_at"
    return null
}

/**
 * 未来の addedAt を [nowMillis] に寄せる (クランプ)。過去および現在ちょうどの値はそのまま。
 *
 * addedAt の消費側は並び順のみ (DAO の ORDER BY addedAt DESC と WatchlistSort の全モードで
 * 降順キー/タイブレーク) で、日付表示や期限判定には使われない。未来値をそのまま取り込むと
 * そのアイテムが「最も新しい」として先頭に居座り続け、後から正当に追加したアイテムが
 * 一切上に来られなくなる。かといって未来値でバックアップ全体を拒否すると、時計が進んだ
 * 端末で作られた正当なバックアップまで復元できなくなる (端末間同期は無く、バックアップは
 * ファイル受け渡しのみ)。そこで拒否ではなくクランプとし、未来だったアイテムは
 * 「復元時点で最も新しい」という、時計ずれケースの実態に概ね合う位置に置く。
 */
internal fun clampFutureAddedAt(
    entries: List<WatchlistBackupEntry>,
    nowMillis: Long,
): List<WatchlistBackupEntry> =
    entries.map { if (it.addedAt > nowMillis) it.copy(addedAt = nowMillis) else it }

internal fun WatchlistItem.toBackupEntry(): WatchlistBackupEntry = WatchlistBackupEntry(
    productKey = productKey,
    sku = sku,
    title = title,
    platform = platform,
    realPrice = realPrice,
    listPrice = listPrice,
    url = url,
    imageUrl = imageUrl,
    addedAt = addedAt,
    targetPrice = targetPrice,
    addedPrice = addedPrice,
    stockAlertEnabled = stockAlertEnabled,
    tag = tag,
    pendingPrice = pendingPrice,
)

internal fun WatchlistBackupEntry.toWatchlistItem(): WatchlistItem = WatchlistItem(
    productKey = productKey,
    sku = sku,
    title = title,
    platform = platform,
    realPrice = realPrice,
    listPrice = listPrice,
    url = url,
    imageUrl = imageUrl,
    addedAt = addedAt,
    targetPrice = targetPrice,
    addedPrice = addedPrice,
    stockAlertEnabled = stockAlertEnabled,
    previousInStock = null,
    tag = tag,
    pendingPrice = pendingPrice,
)
