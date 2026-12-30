package my.bridge.com.game.doudizhu

import kotlin.random.Random

/**
 * 斗地主 AI 决策（叫牌强度评估 + 简单/普通/困难三档出牌启发式）。
 *
 * 与 HTML 原型 evaluateBid / chooseAiMove 对齐：
 * - 简单：更保守、概率漏压、领出随机、少用炸弹；
 * - 普通：按代价排序选最小代价非炸弹牌，农民配合队友，残局才用炸弹；
 * - 困难：更积极抢地主/加倍、必抓一把出完、对手剩 1 张时领多牌型、队友顶牌。
 */
object DdzAi {

    // 评估叫牌强度
    /**
     * 评估手牌的叫牌/抢地主/加倍强度
     *
     * @param hand 手牌
     * @param p 玩家索引（0 你 / 1 老掌柜 / 2 吟游诗人）
     * @return 强度档位（0~3，越大越积极）
     */
    fun evaluateBid(hand: List<DdzCard>, p: Int): Int {
        var strength = 0.0
        val counts = HashMap<Int, Int>()
        for (c in hand) {
            counts[c.v] = (counts[c.v] ?: 0) + 1
            when (c.v) {
                17 -> strength += 3.2
                16 -> strength += 2.0
                15 -> strength += 1.25
                14 -> strength += 0.65
                13 -> strength += 0.35
            }
        }
        for (v in counts.keys) {
            when (counts[v]) {
                4 -> strength += 2.4
                3 -> strength += 0.35
            }
        }
        if ((counts[16] ?: 0) > 0 && (counts[17] ?: 0) > 0) strength += 1.5
        if (p == 2) strength += 0.4
        if (p == 1) strength -= 0.35
        return when {
            strength >= 7.2 -> 3
            strength >= 5.0 -> 2
            strength >= 2.8 -> 1
            else -> 0
        }
    }

    // 选择 AI 出牌
    /**
     * 按难度档位选择 AI 的出牌（返回 null 表示不要）
     *
     * @param p 当前行动玩家索引
     * @param hands 三名玩家的手牌
     * @param landlord 地主玩家索引
     * @param lastPlay 当前需要压制的上一手牌（null 表示领出）
     * @param difficulty AI 难度
     * @return 选中的出牌；不出返回 null
     */
    fun chooseAiMove(
        p: Int,
        hands: List<List<DdzCard>>,
        landlord: Int,
        lastPlay: DdzLastPlay?,
        difficulty: DdzDifficulty,
    ): DdzMove? {
        val hand = hands[p]
        val isLandlord = p == landlord
        val legal = DdzRules.generateMoves(hand).filter {
            DdzRules.canBeat(it.typeInfo, lastPlay?.typeInfo)
        }
        if (legal.isEmpty()) return null

        // 按代价升序排序候选出牌
        fun sortByCost(list: List<DdzMove>): List<DdzMove> =
            list.sortedBy { DdzRules.moveCost(it, hand) }

        val lastPlayer = lastPlay?.player ?: -1

        // 农民队友配合：队友出牌时一般不压，困难档在地主快出完时用大牌顶住
        if (lastPlay != null && p != landlord && lastPlayer != landlord && lastPlayer != p) {
            if (difficulty == DdzDifficulty.HARD) {
                val landlordHand = hands[landlord].size
                if (landlordHand <= 2 && lastPlay.typeInfo.main <= 12) {
                    val blockers = legal
                        .filter {
                            it.typeInfo.type == lastPlay.typeInfo.type &&
                                it.typeInfo.cmpLen == lastPlay.typeInfo.cmpLen &&
                                it.typeInfo.main >= 14
                        }
                        .sortedByDescending { it.typeInfo.main }
                    if (blockers.isNotEmpty()) return blockers[0]
                }
            }
            return null
        }

        // 能一把出完直接出（简单难度偶尔漏掉，普通/困难必出）
        val finishing = legal.firstOrNull { it.cards.size == hand.size }
        if (finishing != null && (difficulty != DdzDifficulty.EASY || Random.nextDouble() < 0.65)) {
            return finishing
        }

        val sorted = sortByCost(legal)

        // 简单：更容易失误、漏压、乱出
        if (difficulty == DdzDifficulty.EASY) {
            if (lastPlay != null && Random.nextDouble() < 0.32) return null
            val safeMoves = sorted.filter { it.typeInfo.type != "bomb" && it.typeInfo.type != "rocket" }
            if (lastPlay == null) {
                val pool = if (safeMoves.isNotEmpty()) safeMoves.take(minOf(4, safeMoves.size)) else sorted
                return pool[Random.nextInt(pool.size)]
            }
            if (safeMoves.isNotEmpty()) return safeMoves[0]
            if (lastPlay.player != p && hands[p].size <= 4 && Random.nextDouble() < 0.5) return sorted[0]
            return null
        }

        val opponents = (0..2).filter { i ->
            i != p && (isLandlord || i == landlord)
        }

        // 困难：对手只剩 1 张时避免领出单张，优先出对子/顺子等大牌型
        if (lastPlay == null && difficulty == DdzDifficulty.HARD) {
            val singleCardThreat = opponents.any { hands[it].size == 1 }
            if (singleCardThreat) {
                val multi = sorted.filter {
                    it.cards.size > 1 && it.typeInfo.type != "bomb" && it.typeInfo.type != "rocket"
                }
                if (multi.isNotEmpty()) return multi[0]
                val singles = sorted.filter { it.typeInfo.type == "single" }
                if (singles.isNotEmpty()) return singles.last()
            }
            val safeLead = sorted.filter { it.typeInfo.type != "bomb" && it.typeInfo.type != "rocket" }
            return if (safeLead.isNotEmpty()) safeLead[0] else sorted[0]
        }

        val nonBomb = sorted.filter { it.typeInfo.type != "bomb" && it.typeInfo.type != "rocket" }
        if (nonBomb.isNotEmpty()) return nonBomb[0]

        val minOpp = opponents.minOfOrNull { hands[it].size } ?: Int.MAX_VALUE
        val bombThreshold = if (difficulty == DdzDifficulty.HARD) 3 else 2
        val ownThreshold = if (difficulty == DdzDifficulty.HARD) 6 else 4
        if (lastPlay != null && lastPlay.player != p && (minOpp <= bombThreshold || hands[p].size <= ownThreshold)) {
            return sorted[0]
        }
        return null
    }
}
