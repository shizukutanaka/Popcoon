package io.github.shizukutanaka.popcoon.feature.settings

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * UserPreferences.setRakutenSpu が使う保存側クランプを固定する回帰テスト。
 *
 * 2026-07 改定で UI (Slider 1–18) と PointSimulator (coerceIn(1, 18)) は上限 18 に
 * 更新済みだが、setter だけが旧上限 15 のまま残り、16–18 を選んでも保存時に
 * 15 へ黙って化けていた。保存側の境界値をここで固定する。
 */
class RakutenSpuClampTest : StringSpec({

    "下限未満は 1 にクランプする" {
        clampRakutenSpu(0) shouldBe 1
        clampRakutenSpu(-1) shouldBe 1
        clampRakutenSpu(Int.MIN_VALUE) shouldBe 1
    }

    "旧上限 15 と UI で選べる 16 から 18 はそのまま保存する" {
        clampRakutenSpu(15) shouldBe 15
        clampRakutenSpu(16) shouldBe 16
        clampRakutenSpu(17) shouldBe 17
        clampRakutenSpu(18) shouldBe 18
    }

    "上限超過は 18 にクランプする" {
        clampRakutenSpu(19) shouldBe 18
        clampRakutenSpu(Int.MAX_VALUE) shouldBe 18
    }
})
