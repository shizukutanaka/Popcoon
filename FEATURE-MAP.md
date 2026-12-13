# Popcoon 機能地図（FEATURE-MAP）

作成日: 2026-12-14。対象コミット: `9d457b0ac9880f81c45d2173be4bcc424accde37`。
この地図は現行コード・リソース・テストを grep / 直接読解して作成した。実行機や実配備でしか確認できない値は「未検証」、コードから数えた値は「設計上の値」と明記する。README 等の宣伝文ではなく、実装側を優先する。

## 1. 機能一覧

### 1.1 Android アプリ（ユーザー到達経路）

| 機能 | 到達方法 / 入口 | 実在を確認した識別子 | 備考・上限 |
|---|---|---|---|
| 初回オンボーディング | 初回起動時に自動表示。「スキップ」または 3 ページ目の開始ボタンで完了 | `OnboardingScreen`, `AppRootViewModel.markOnboarded`, `UserPreferences.onboarded` | 3 ページ。スキップ可。完了状態は DataStore。 |
| キーワード検索・3EC 横断比較 | 検索タブの検索欄に入力。300ms debounce 後に自動検索 | `SearchScreen`, `SearchViewModel.performSearch`, `ProductRepository.search` | `limit = 30`。Amazon/楽天/Yahoo 並列。1 ソース失敗は fail-soft、全滅時のみ `AllSourcesUnavailableException`。 |
| 検索オートコンプリート・履歴 | 検索欄へ入力中に候補表示。候補タップで再検索 | `SearchSuggestions`, `Trie.suggest`, `SearchHistoryDao.insertAndDeduplicate` | Trie 候補 `limit = 6`。履歴表示 10 件、保存は重複排除後 50 件まで。 |
| 検索結果ソート | 検索結果上部のチップ | `SortOption`, `SortOption.apply` | `BUY_TIMING`（既定）/ `PRICE_ASC` / `PRICE_DESC` / `DISCOUNT_DESC` / `RATING_DESC`。価格系は実質価格 `effectivePrice`。 |
| 検索結果フィルタ | 画面上に設定 UI は未配線。既定値だけが内部適用 | `SearchFilter`, `SearchFilter.apply` | 在庫切れ除外のみ既定 ON。キーワード・評価・価格帯・プラットフォームのユーザー操作入口は未確認。 |
| クロスモール名寄せ | 検索結果カードの「Nモールで比較」表示 | `ProductMatcher.groupByIdentity`, `ProductMatcher.similarity` | 閾値 `MATCH_THRESHOLD = 0.6`。JAN 一致は 1.0。型番・個数・色の不一致で減点。 |
| 検索結果からウォッチリスト追加 | 検索結果カード長押し → 「ウォッチリストに追加」 | `ProductRow`, `SearchViewModel.addToWatchlist` | Room `REPLACE` で冪等。 |
| 検索結果の共有 | 検索結果カード長押し → 「共有」 | `ProductRow`, `R.string.action_share` | アフィリエイトタグを付けない生 URL。 |
| 商品詳細 | 検索結果またはウォッチリスト行をタップ。または `detail/{productKey}` / `popcoon://product/<key>` | `ProductDetailScreen`, `ProductDetailViewModel.load`, `navigateToDetail` | `ProductNavCache` と backend 履歴・商品ページ再取得を組み合わせる。 |
| 買い時スコア | 商品詳細のスコアカード。検索結果にもバッジ表示 | `ScoreCard`, `BuyTimingScorer.score` | 0–100。履歴 14 件未満は null。70 以上 `BUY_NOW`、35 以下 `WAIT`、その他 `NEUTRAL`。信頼度は 90/30 件で HIGH/MEDIUM/LOW。 |
| ポイント還元・実質価格 | 商品詳細のポイントカード。検索ソートにも反映 | `PointSimulatorCard`, `PointSimulator.simulate` | 楽天 SPU は計算側 1–18。Yahoo/PayPay/Amazon の条件は `UserContext`。設定保存側の実効上限は後述。 |
| 価格履歴チャート | 商品詳細で履歴がある場合に表示 | `PriceChart`, `ProductRepository.getPriceHistory` | backend 未設定・取得失敗時は空で非表示。期間切替 UI は未確認。 |
| 価格予測 | 商品詳細で履歴が十分な場合に表示 | `PricePredictionCard`, `PricePredictionEngine.predict` | Holt 線形。最少 14 件。7 日/30 日予測、Conformal margin、季節分解 7 日予測。 |
| AI 買い物アドバイザー | 商品詳細でスコア計算後に非同期表示 | `BuyingAdvisor.advise`, `AdviceCache`, backend `POST /v1/advice` | backend URL 未設定時は失敗表示。キャッシュ 24 時間・最大 100 件。助言は 100 文字以内をプロンプトで要求。**注意**: 設定画面の `aiOptin` は現状この取得経路から参照されず、実効の opt-in ではない。 |
| ダークパターン警告 | 検索結果の警告チップ、商品詳細の警告カード | `DarkPatternDetector.detect`, `DarkPatternDetector.detectDripPricing`, `DarkPatternTextDetector.detect` | 価格系 4 種 + drip pricing + テキスト系。商品詳細では「様子を見る」ボタンあり。 |
| レビュー信頼性 | 商品詳細「詳細情報」を展開 | `ReviewTrustBadge`, `ReviewTrustScorer.evaluate` | 5 件未満 LOW、5–99 件 MEDIUM、100 件以上 HIGH。ただし 300 件以上で異常に満点へ近い評価分布は LOW。偽レビュー断定はしない。 |
| セット販売実質単価 | 商品詳細「詳細情報」を展開 | `BundleCard`, `BundlePackDetector.extractBundleInfo`, `BundlePackDetector.detectValue` | タイトルから個数抽出。単品価格は現状 `null` のため verdict は多くの場合 `UNKNOWN`。 |
| TCO（総所有コスト） | 商品詳細「詳細情報」を展開し、対象カテゴリのみ表示 | `TCOCard`, `TCOCalculator.inferCategory`, `TCOCalculator.calculate` | 既定 5 年。対象はプリンター・スマホ・ノート PC・冷蔵庫・エアコン・コーヒーカプセル等。 |
| エコ倫理スコア | 商品詳細「詳細情報」を展開し、原産国が取得できた場合のみ表示 | `EthicsCard`, `EcoEthicsScorer.score` | 原産国は商品ページ JSON-LD の `countryOfOrigin` 経由。不明なら非表示。 |
| 購入ページを開く | 商品詳細最下部のボタン | `AffiliateUrlBuilder.build` | アフィリエイト opt-in 時はタグ注入と `#ad` 表示。OFF 時は生 URL。 |
| バーコードスキャン | 検索欄右のバーコードアイコン、または App Shortcut / `popcoon://barcode` | `BarcodeScreen`, `BarcodeScanner`, `JanCodeQuery.toSearchQuery` | Google Code Scanner。CAMERA 権限不要。JAN/EAN/UPC/QR 等。JAN は検索、EC URL は詳細へ。 |
| Share Intent / URL 直接起動 | 他アプリの共有 → Popcoon。または対応 EC 商品 URL を開く | `MainActivity.handleIntent`, `UrlClassifier.classify`, `ShortUrlResolver.resolve` | Amazon/楽天/Yahoo 正規 URL。短縮 URL は最大 5 ホップ解決。分類不能時は `ShareUnrecognized`。 |
| セールバナー・カレンダー | 検索画面のバナータップ、またはカレンダーアイコン | `SaleBanner`, `SaleCalendarScreen`, `SaleCalendar.upcomingSales` | 今後 120 日の大型/中型セール。月例セールは当日バナー側。 |
| ウォッチリスト一覧 | 検索画面の保存アイコン、下部タブ、App Shortcut / `popcoon://watchlist` | `WatchlistScreen`, `WatchlistViewModel` | Room `watchlist` テーブル。空状態から検索へ戻れる。 |
| ウォッチリスト削除・Undo | 行を左スワイプ → 削除、Snackbar で Undo | `SwipeToDelete`, `WatchlistViewModel.remove`, `WatchlistViewModel.add` | 削除は端末内 DB。Undo で同一アイテムを upsert。 |
| ウォッチリスト並べ替え | 2 件以上で右上メニュー | `WatchlistSort`, `WatchlistViewModel.setSortMode` | 既定 `ADDED_DESC`。設定は DataStore に永続化。 |
| 目標価格 | ウォッチリスト行の目標価格チップ → ダイアログ | `TargetPriceDialog`, `WatchlistViewModel.setTargetPrice` | 到達時は率に関係なく通知候補。null で解除。 |
| タグ分類・フィルタ | ウォッチリスト行のタグチップ → ダイアログ。上部チップで絞込 | `TagDialog`, `WatchlistViewModel.setTag`, `WatchlistViewModel.selectTagFilter` | 単一タグ。フィルタ選択は画面内一時状態。 |
| 在庫アラート | ウォッチリスト行の在庫アラートチップ | `WatchlistViewModel.setStockAlertEnabled`, `StockAlertEvaluator.evaluate` | 日次同期で品切れ→在庫ありの edge のみ通知。初回同期・在庫切れ遷移では通知しない。 |
| 横断スマートカート | ウォッチリストに 2 件以上あると自動表示 | `SmartCartCard`, `SmartCartService.optimize`, `CrossMallCartOptimizer.optimize` | 組合せ 200,000 通り以下は全探索、超過時は貪欲。送料/無料ライン/ポイント/Prime 送料を考慮。 |
| 日次価格同期・値下がり通知 | アプリ起動時に WorkManager 登録。通知権限は初回ウォッチ追加時に要求 | `PriceSyncWorker.schedule`, `PriceAlertDebouncer.resolve`, `LocalNotificationManager.sendPriceAlert` | 24 時間周期、flex 4 時間、Wi-Fi のみ。1 回最大 3 通知。誤通知防止に 1 同期遅延確認。 |
| 週次ダイジェスト | アプリ起動時に WorkManager 登録 | `WeeklyDigestWorker.schedule`, `LocalNotificationManager.sendWeeklyDigest` | 7 日周期、flex 12 時間、ネットワーク不要。ウォッチリストが空なら通知しない。 |
| ホーム画面ウィジェット | OS のウィジェット追加 UI で Popcoon を選択 | `PopcoonWidget`, `WidgetUpdater`, `PopcoonWidgetReceiver` | ウォッチリスト上位 3 件と今日/次回セール。OS 更新間隔 30 分。アプリ側キャッシュ更新は 500ms debounce。 |
| 越境 EC 関税シミュレーター | 設定 → ツール → 越境 EC シミュレーター | `CustomsSimulatorScreen`, `CustomsSimulator.simulate` | 10 カテゴリ。課税価格 16,666 円以下は免税。手数料 200 円。概算である旨を画面に表示。 |
| EC 会員設定 | 設定 → EC 会員設定。初回は検索画面の案内バナーからも遷移可 | `SettingsViewModel.setRakutenSpu`, `setYahooPremium`, `setPaypaySoftbank`, `setAmazonPrime` | UI スライダは 1–18、保存側は `coerceIn(1, 15)`。実効上限は 15（齟齬あり）。 |
| 通知感度設定 | 設定 → 通知 | `SettingsViewModel.setNotifDropPercent` | UI 選択肢 1/3/5/10%、既定 3%。保存側は 1–20% に clamp。 |
| プライバシー opt-in | 設定 → プライバシー | `setCrashOptin`, `setAiOptin`, `setAffiliateOptin` | 既定すべて OFF。クラッシュは送信前に PII サニタイズ。 |
| ウォッチリスト backup/restore | 設定 → データ | `WatchlistBackupManager.shareIntent`, `WatchlistBackupManager.import` | JSON。復元は upsert のみで削除しない。上限は後述。 |
| 検索履歴/ウォッチリスト削除 | 設定 → データ | `SettingsViewModel.clearSearchHistory`, `clearWatchlist` | 確認ダイアログなしで実行される項目がある。全削除のみ確認ダイアログあり。 |
| 全データ削除 | 設定 → データ → 全データ削除 → 確認 | `SettingsViewModel.deleteAllData` | Room 全表・DataStore・ローカル crash・画像キャッシュ。サーバー個人データは設計上なし。 |
| Premium 購入と CSV export | 設定 → サブスク。Premium 時のみデータ欄に CSV export | `BillingManager`, `SettingsViewModel.launchPurchase`, `PriceHistoryCsvExporter.shareIntent` | SKU `popcoon_premium_monthly/yearly`。実装済み Premium 特典は CSV export のみ。実購入は未検証。 |
| プライバシーポリシー・OSS ライセンス | 設定 → 情報 | `SettingsViewModel.openPrivacy`, `LicensesScreen` | プライバシーは外部 GitHub URL。ライセンスはアプリ内画面。 |
| App Shortcuts / Deep Links | ホームアイコン長押し、通知タップ、外部 URI | `shortcuts.xml`, `DeepLinks` | `popcoon://barcode`, `popcoon://watchlist`, `popcoon://search?q=...`, `popcoon://product/<platform:sku>`。 |
| クラッシュ報告 | 設定で opt-in 後、次回起動時に滞留分を送信 | `PrivacyCrashReporter.install`, `uploadPendingCrashes` | ローカル最大 30 件、stack は 8,000 文字まで。送信先 backend は 16,384 バイト上限・90 日 TTL。 |
| Play レビュー誘導 | 成功イベント後に条件を満たすと表示 | `ReviewPrompter`, `requestReviewIfEligible` | 成功 5 回以上かつ 90 日超間隔。実表示は Play 側 quota に依存し未検証。 |

### 1.2 Cloudflare Workers backend（公開 HTTP/cron 入口）

| 機能 | 入口 | 実在を確認した識別子 | 備考・上限 |
|---|---|---|---|
| 価格履歴読取 | `GET /v1/history?key=<product_key>` | `handleRequest`, `getPriceHistory` | 読取系 30 回/分/IP。 |
| 価格履歴追記 | `POST /v1/history` | `appendPriceHistory` | 書込系 5 回/分/IP。商品ごと既定 365 件。同じ `recorded_at` は重複除去。 |
| 価格履歴削除（管理） | `DELETE /v1/history?key=...` + `x-admin-key` | `timingSafeEqual` | `ADMIN_API_KEY` 未設定なら 503。個人データ削除ではなく管理用。 |
| アラート登録 | `POST /v1/alerts` + `x-device-token` | `isValidCondition` | 条件 JSON 最大 2,000 文字、深さ最大 10。ACTIVE TTL 180 日。 |
| アラート削除 | `DELETE /v1/alerts/:id` + 所有デバイス token | `handleRequest` | 所有 token 不一致は 403。存在しない ID は冪等成功。 |
| デバイスデータ削除 | `DELETE /v1/device` + `x-device-token` | `listAllKeys` | 全ページ走査して該当アラートと token を削除。登録用 `POST /v1/device` はコード内に無い。 |
| アラート評価 cron | `0 * * * *` | `evaluateAlerts`, `evaluateCondition` | 条件: `price_below/price_above/atl/discount_pct/and/or/not`。発火後 one-shot で inactive、TTL 30 日。Android 側 FCM 登録経路が無く実配信は未検証/事実上到達不能。 |
| クラッシュ受信 | `POST /v1/crash` | `containsPotentialPii`, `MAX_CRASH_PAYLOAD_BYTES` | 16,384 バイト上限。email/IPv4 らしき値を含むと拒否。90 日 TTL。 |
| AI advice proxy | `POST /v1/advice` | `ANTHROPIC_API_KEY`, `claude-haiku-4-5` | 3 回/分/IP。system/userPrompt 各 2,000 文字まで。`max_tokens = 200`。 |
| health check | `GET /v1/health` | `handleRequest` | `{"status":"ok","environment":"production"}`。 |

### 1.3 Python オラクル / パリティ層（開発者入口）

| 機能 | 入口 | 実在を確認した識別子 | 備考 |
|---|---|---|---|
| Python 参照実装テスト | `cd popcoon-tdd && python3 -m pytest -q` | `popcoon_core.py`, `alert_optimizer.py`, `buy_timing_scorer.py` | 本番デプロイされない仕様オラクル。 |
| Kotlin parity harness | `cd popcoon-tdd/kotlin_parity && ./run_all.sh` | `run_all.sh`, `compare_oracle.py`, `ParityHarness.kt` | Android SDK なしで純 Kotlin ロジックの一部をコンパイル・比較する仕組み。実行には Kotlin compiler 等の環境が必要。 |

## 2. 核の流れ（最初の成功まで）

ここでの「最初の成功」は、初回インストール後に検索結果（商品カード）が 1 件以上表示されることとする。操作は「タップ/選択/テキスト入力」を 1 操作と数え、文字数や待機時間は操作数に含めない。実機実行ではなくコード経路から数えた**設計上の値**。実機未検証。

| 経路 | 操作列（識別子） | 操作数（設計） | 成否を左右する条件 |
|---|---|---:|---|
| キーワード検索（最短） | 1. オンボーディング「スキップ」タップ (`OnboardingScreen`) → 2. 検索欄タップ (`SearchScreen`) → 3. クエリ入力 (`SearchViewModel.onQueryChange`) | 3（アプリ起動を含めるなら 4） | 入力後 300ms debounce で自動検索。IME の検索ボタンは結果表示に必須ではない。EC API キー未設定/全ソース障害なら成功しない。 |
| オンボーディングを最後まで見る場合 | 「次へ」2 回 → 「はじめる」1 回 → 検索欄タップ → クエリ入力 | 5（アプリ起動を含めるなら 6） | スキップより 2 操作多い。 |
| 他アプリ共有から商品詳細 | 1. EC/ブラウザで共有をタップ → 2. 共有先に Popcoon を選択 (`MainActivity.handleIntent`) | 2（設計。README の「2 タップ」と一致） | URL が `UrlClassifier.classify` で分類できること。短縮 URL は最大 5 ホップの解決が必要で、失敗時は `ShareUnrecognized`。 |
| バーコードから検索 | 1. オンボーディング「スキップ」 → 2. バーコードアイコン → 3. カメラをバーコードに向ける（非タップだが 1 操作として計上） | 3（アプリ起動を含めるなら 4） | JAN は自動で検索クエリ化。EC URL は検索ではなく商品詳細へ。Play Services / scanner module 依存の実機挙動は未検証。 |

### 最初の成功後の核ループ

| 流れ | 設計上の操作数 | 識別子 |
|---|---:|---|
| 検索結果 → 商品詳細 | +1 | `onProductClick`, `navigateToDetail` |
| 商品詳細 → ウォッチリスト追加 | +1 | `ProductDetailViewModel.toggleWatchlist` |
| 以後の値下がり通知受動確認 | 0（日次 worker が自動実行） | `PriceSyncWorker`, `LocalNotificationManager.sendPriceAlert` |

## 3. 上限と定数

| 対象 | 値 | 根拠識別子 | 備考 |
|---|---:|---|---|
| 検索 debounce | 300ms | `queryFlow.debounce(300)` | 設計値。 |
| 検索 API limit | 30 | `repository.search(query, limit = 30)` | 呼び出し側。 |
| 検索結果履歴の同時履歴取得 | 8 | `SearchViewModel.MAX_CONCURRENCY` | backend GET rate limit 消費抑制。 |
| Amazon 1 API 呼出件数 | 1–10 | `itemCount.coerceIn(1, 10)` | ただし PA-API 5.0 は停止済みで現状常時失敗する設計注記あり。 |
| 楽天 1 API 呼出件数 | 1–30 | `hits.coerceIn(1, 30)` |  |
| Yahoo 1 API 呼出件数 | 1–50 | `results.coerceIn(1, 50)` |  |
| 各 EC HTTP timeout | connect 5s / request 15s / socket 10s | 各 client の `HttpTimeout` | 実効検索待時間は並列・retry・回路状態に依存。 |
| サーキットブレーカー | 連続 3 失敗で OPEN、60s | `CircuitBreaker` | HALF_OPEN は 1 回試行。 |
| backend 書込 rate limit | 5 回/分/IP | `WRITE_RATE_LIMITER`, fallback `rateLimit(..., 5)` | ネイティブ binding は per-PoP 近似。 |
| backend 読取 rate limit | 30 回/分/IP | `READ_RATE_LIMITER`, fallback `rateLimit(..., 30)` | 同上。 |
| advice rate limit | 3 回/分/IP | `ADVICE_RATE_LIMITER` | 通常書込制限とは別バケット。 |
| backend 価格履歴 | 商品ごと 365 件 | `MAX_HISTORY_PER_PRODUCT = "365"` | コメントは 365 日だが実装は件数上限。 |
| backend アラート条件 | JSON 2,000 文字、深さ 10 | `MAX_CONDITION_JSON_LENGTH`, `MAX_CONDITION_DEPTH` | 深さ超過は fail-closed。 |
| アラート TTL | ACTIVE 180 日 / FIRED 30 日 | `ALERT_TTL_ACTIVE_SECONDS`, `ALERT_TTL_FIRED_SECONDS` |  |
| クラッシュ payload | 16,384 バイト | `MAX_CRASH_PAYLOAD_BYTES` | サーバー側。 |
| クラッシュ stack | 8,000 文字 | `sanitized_stack = sanitize(...).take(8000)` | クライアント側。 |
| ローカル crash 保存 | 30 件 | `if (files.size > 30)` | 古い順削除。 |
| AI advice cache | 100 件 / 24 時間 | `AdviceCache.maxSize`, `ttlMillis` | プロセス内メモリ。 |
| AI advice 出力 | 100 文字以内を要求 | `systemPrompt` | モデル側の厳密保証ではない。backend `max_tokens = 200`。 |
| BuyTiming score | 0–100 | `rawSum.coerceIn(0, 100)` | verdict 閾値 70/35。最少履歴 14。 |
| 価格予測 | 最少履歴 14 | `PricePredictionEngine.MIN_RECORDS` | confidence は 90/30 件。 |
| 検索履歴 | 直近表示 10、保存 50 | `observeRecent(10)`, `insertAndDeduplicate(... keep = 50)` | 呼び出し側では 10。DAO 既定は 20。 |
| 検索サジェスト | 6 件 | `trie.suggest(query, limit = 6)` |  |
| 価格通知 | 1 同期最大 3 件 | `PriceSyncWorker.MAX_NOTIFICATIONS` | 目標価格到達を優先、率降順。 |
| 通知感度 | 既定 3%、UI 1/3/5/10%、保存 clamp 1–20% | `setNotifDropPercent` | UI 外の値は通常入らない。 |
| 日次同期 | 24h + flex 4h | `PeriodicWorkRequestBuilder<PriceSyncWorker>` | Wi-Fi、バッテリー/ストレージ低でないこと。 |
| 週次 digest | 7d + flex 12h | `PeriodicWorkRequestBuilder<WeeklyDigestWorker>` | ネットワーク不要。 |
| スマートカート全探索 | 200,000 通り | `bruteCap = 200_000` | 超過時 greedy。 |
| モール送料既定 | Amazon 450 / 楽天 500 / Yahoo 550 円 | `DEFAULT_MALL_CONFIGS` | 無料ライン 2,000/3,300/3,500 円。Prime 時 Amazon は 0/0。 |
| ウォッチ backup | 10MiB・10,000 件 | `MAX_BACKUP_BYTES`, `MAX_BACKUP_ENTRIES` | 復元は重複 productKey・空 productKey・負価格・負 addedAt を拒否。未来 addedAt は復元時刻へ clamp。 |
| 関税免税しきい値 | 16,666 円 | `TAX_EXEMPT_THRESHOLD` | 2028-04 廃止予定のコードコメントあり。 |
| 関税手数料 | 200 円 | `Triple(d, t, 200L)` | 免税時は 0。 |
| 楽天 SPU | 計算側 1–18、保存側 1–15 | `PointSimulator` / `UserPreferences.setRakutenSpu` | **看板と実効がずれる**: UI スライダも 1–18 だが保存時に 15 へ clamp される。 |
| ウィジェット表示 | 3 件 | `items.take(3)`, `minOf(count, 3)` | OS updatePeriodMillis は 1,800,000ms。 |
| Short URL 解決 | 最大 5 ホップ | `MAX_HOPS = 5` | timeout は各 5s。 |
| Room DB | version 7 / 3 テーブル | `PopcoonDatabase` | `watchlist`, `search_history`, `price_cache`。 |
| Android API | minSdk 26 / targetSdk 36 / compileSdk 36 | `app/build.gradle.kts` | ビルド設定値。 |

## 4. 確かめ方

### 4.1 識別子の実在確認

地図に書いた識別子は、次のような検索で現行コード上の定義・呼出を辿る。

```bash
# Android 側の例
git grep -n 'class SearchViewModel\|fun performSearch\|debounce(300)' -- app/src/main
git grep -n 'object BuyTimingScorer\|MIN_HISTORY\|coerceIn(0, 100)' -- app/src/main
git grep -n 'MAX_BACKUP_BYTES\|MAX_BACKUP_ENTRIES' -- app/src/main

# backend 側の例
git grep -n 'appendPriceHistory\|evaluateAlerts\|MAX_CONDITION_DEPTH' -- backend/src backend/test

# Python オラクル側の例
git grep -n 'class BuyTimingScorer\|def simulate_customs' -- popcoon-tdd
```

パスが分かっている場合は直接開くほうが速い。主な起点は次の通り。

- Android 画面: `app/src/main/java/io/github/shizukutanaka/popcoon/ui/screens/`
- 純粋ロジック: `app/src/main/java/io/github/shizukutanaka/popcoon/feature/`
- DB / Repository / API client: `app/src/main/java/io/github/shizukutanaka/popcoon/data/`
- backend: `backend/src/index.ts`
- Python オラクル: `popcoon-tdd/popcoon_core.py`, `popcoon-tdd/buy_timing_scorer.py`, `popcoon-tdd/alert_optimizer.py`

### 4.2 操作数の再測定

実機または emulator で debug build を起動し、アプリデータ消去後の初回起動から数える。本書の操作数はコード経路から数えた設計上の値であり、実機未検証。

1. `OnboardingScreen` の「スキップ」を 1 タップ
2. `SearchScreen` の検索欄を 1 タップ
3. クエリを 1 回入力
4. `SearchViewModel.onQueryChange` → `queryFlow.debounce(300)` の後、追加タップなしで検索が始まること
5. `SearchUiState.Results` の商品カードが 1 件以上出ること

EC API キーが未設定、ネットワーク全断、または 3 ソース全て失敗の場合は「最初の成功」に到達しない。Amazon はコードコメント上 PA-API 5.0 停止済みのため、楽天/Yahoo または FallbackScraper 経由で確認する。

### 4.3 テスト・検証コマンド

環境が揃っている場合の全走コマンドは次の通り。

```bash
# Android unit tests (Java 17 + Android SDK が必要)
./gradlew test

# backend (Node.js 20 以上)
cd backend
npm ci
npm test
npx tsc --noEmit

# Python オラクル (pytest 等の dev 依存が必要)
cd popcoon-tdd
python3 -m pytest -q

# Kotlin parity harness (Gradle wrapper cache 内の kotlinc を利用。Java が必要)
cd popcoon-tdd/kotlin_parity
./run_all.sh
```

依存が未導入の環境では、該当レイヤを実行せず「未検証」と明記する。特に Android unit tests / parity harness は Java と Android SDK、backend tests は npm 依存解決、Python tests は pytest 等の dev 依存を必要とする。

### 4.4 上限値の再確認ポイント

- backend 上限: `backend/wrangler.toml` と `backend/src/index.ts` の両方を見る。ネイティブ binding と KV fallback は同じ回数だが、前者は per-PoP 近似、後者は KV カウンター。
- バックアップ上限: `app/src/main/java/io/github/shizukutanaka/popcoon/feature/export/WatchlistBackupManager.kt` の `MAX_BACKUP_BYTES` / `MAX_BACKUP_ENTRIES`。
- UI と保存値の齟齬: 楽天 SPU は `SettingsScreen.kt` の slider range、`UserPreferences.setRakutenSpu`、`PointSimulator` の 3 箇所を見る。
- カート計算量: `CrossMallCartOptimizer.optimize` の `bruteCap` と `SmartCartService.optimize` の呼び出しを見る。
- 通知頻度: `PriceSyncWorker.MAX_NOTIFICATIONS`、`PriceAlertDebouncer.resolve`、`UserPreferences.notifDropPercent` を見る。実際の通知到達は OS 権限・WorkManager 遅延に依存し、単体テストだけでは保証できない。
- AI opt-in: `SettingsScreen` / `SettingsViewModel` に表示状態はあるが、`ProductDetailViewModel` と `BuyingAdvisor` が `aiAdvisorOptin` を参照するかを必ず確認する。現状は参照が無い。

## 5. 現在の重要な到達不能・未検証事項

- Amazon PA-API 5.0 は `AmazonPaApiClient.kt` のコメント上、2026-05-15 停止済み。Amazon 検索は Creators API 移行まで常時失敗し得る。実際の Amazon ライブ検索は未検証。
- Android クライアントに Firebase SDK とデバイストークン登録経路が無く、backend の FCM アラート配信は現状ユーザーへ届かない。実際に届く通知は端末ローカル通知のみ。
- `SearchFilter` の詳細条件には UI からの変更入口を確認できなかった。既定の在庫切れ除外のみ有効。
- 設定画面の AI opt-in は `BuyingAdvisor` 呼出しを止めない。backend URL 未設定なら結果的に失敗するが、設定による送信抑止としては機能していない。
- 実機での初回起動・スキャン・課金・通知受信は未検証。操作数は設計上の値。
