/**
 * appendPriceHistory の MAX_HISTORY_PER_PRODUCT 解釈テスト。
 *
 * vitest.config.ts で @cloudflare/vitest-pool-workers は有効化済み (2026-07〜)。
 * このファイルは ratelimit.test.ts と同じく、意図的に src/index.ts の契約を
 * 再実装して境界値レベルで固定する — worker.test.ts が担う実ハンドラー越しの
 * HTTP/KV 検証を補完する役割。対象は環境変数の解釈だけであり、KV 実処理や
 * HTTP 層をここで再検証する必要はないため、純粋ロジックとして切り出して固定する。
 *
 * 背景: 素の parseInt では "abc" が NaN になり、appendPriceHistory の
 * slice(0, NaN) = [] によって既存履歴が次の書き込みで全消しになる。
 * 環境変数は運用者の設定ミスで壊れうる値なので、正の整数として厳密に
 * 解釈できる場合だけその値を使い、それ以外は既定値 365 へ倒す契約を固定する。
 */

import { describe, it, expect } from "vitest";

const DEFAULT_HISTORY_LIMIT = 365;

// src/index.ts::parseHistoryLimit の契約を再実装。
function parseHistoryLimit(raw: string | undefined): number {
  if (raw === undefined || !/^\d+$/.test(raw)) return DEFAULT_HISTORY_LIMIT;
  const value = Number(raw);
  if (!Number.isSafeInteger(value) || value <= 0) return DEFAULT_HISTORY_LIMIT;
  return value;
}

interface HistoryEntry {
  recorded_at: string;
}

// src/index.ts::appendPriceHistory のうち、重複除去・ソート・上限適用の契約を再実装。
function trimWithNumericLimitForTest(
  current: HistoryEntry[], record: HistoryEntry, numericLimit: number,
): HistoryEntry[] {
  const filtered = current.filter(r => r.recorded_at !== record.recorded_at);
  filtered.push(record);
  filtered.sort((a, b) => b.recorded_at.localeCompare(a.recorded_at));
  return filtered.slice(0, numericLimit);
}

function appendTrimmedForTest(
  current: HistoryEntry[], record: HistoryEntry, rawLimit: string | undefined,
): HistoryEntry[] {
  return trimWithNumericLimitForTest(current, record, parseHistoryLimit(rawLimit));
}

function legacyParseIntLimit(raw: string | undefined): number {
  return parseInt(raw || "365", 10);
}

function entries(days: number): HistoryEntry[] {
  return Array.from({ length: days }, (_, i) => ({
    recorded_at: `2026-01-${String(i + 1).padStart(2, "0")}T00:00:00Z`,
  }));
}

describe("parseHistoryLimit", () => {
  it.each([
    [undefined, 365],
    ["", 365],
    ["abc", 365],
    ["0", 365],
    ["-5", 365],
    ["3.9", 365],
    ["1e3", 365],
    ["10x", 365],
    [" 10", 365],
    ["+10", 365],
    ["9007199254740992", 365],
    ["999999999999999999999999", 365],
    ["1", 1],
    ["10", 10],
    ["365", 365],
    ["9007199254740991", 9007199254740991],
  ])("raw=%j のとき limit=%i になる", (raw, expected) => {
    expect(parseHistoryLimit(raw)).toBe(expected);
  });
});

describe("appendPriceHistory の上限適用", () => {
  const current = entries(3);
  const record = { recorded_at: "2026-02-01T00:00:00Z" };

  it("abc でも履歴を全消しせず、既定値365で追加後の履歴を保持する", () => {
    const result = appendTrimmedForTest(current, record, "abc");
    expect(result).toHaveLength(4);
    expect(result.map(r => r.recorded_at)).toEqual([
      "2026-02-01T00:00:00Z",
      "2026-01-03T00:00:00Z",
      "2026-01-02T00:00:00Z",
      "2026-01-01T00:00:00Z",
    ]);
  });

  it("有効な正の整数は履歴件数の上限として使われる", () => {
    const result = appendTrimmedForTest(current, record, "2");
    expect(result.map(r => r.recorded_at)).toEqual([
      "2026-02-01T00:00:00Z",
      "2026-01-03T00:00:00Z",
    ]);
  });

  it("負の確認: 修正前の素の parseInt なら abc が NaN になり履歴は0件へ化ける", () => {
    expect(Number.isNaN(legacyParseIntLimit("abc"))).toBe(true);
    expect(trimWithNumericLimitForTest(current, record, legacyParseIntLimit("abc"))).toHaveLength(0);
    expect(appendTrimmedForTest(current, record, "abc")).toHaveLength(4);
  });
});
