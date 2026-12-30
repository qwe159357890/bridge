package my.bridge.com.game.doudizhu

/**
 * 斗地主规则引擎：发牌、牌型识别、压制判断、候选枚举与牌名文案。
 *
 * 与 HTML 原型 `ui-mockup-doudizhu.html` 中的 findType / canBeat / generateMoves
 * 等逻辑逐条对齐，保证 Android 端行为一致。
 */
object DdzRules {

    /** 固定牌堆（54 张，每次生成时按 1..54 重新编号）。 */
    // 生成一副 54 张牌
    /**
     * 生成一副 54 张扑克牌（3~2 各四花色 + 小王 + 大王）
     *
     * @return 有序的 54 张牌列表
     */
    fun makeDeck(): List<DdzCard> {
        val deck = ArrayList<DdzCard>(54)
        var id = 0
        for (v in 3..15) {
            for ((suit, red) in DdzConstants.suits) {
                deck.add(
                    DdzCard(
                        id = ++id,
                        v = v,
                        suit = suit,
                        red = red,
                        rank = DdzConstants.rankLabel(v),
                        joker = false,
                    ),
                )
            }
        }
        deck.add(DdzCard(id = ++id, v = 16, suit = "★", red = false, rank = "小王", joker = true))
        deck.add(DdzCard(id = ++id, v = 17, suit = "★", red = true, rank = "大王", joker = true))
        return deck
    }

    // 洗牌
    /**
     * 随机打乱牌序
     *
     * @param cards 待洗牌的牌列表
     * @return 打乱顺序后的新列表
     */
    fun shuffle(cards: List<DdzCard>): List<DdzCard> = cards.shuffled()

    // 手牌排序
    /**
     * 手牌排序（点数从大到小，同点数按花色）
     *
     * @param cards 待排序的牌
     * @return 排序后的新列表
     */
    fun sortCards(cards: List<DdzCard>): List<DdzCard> =
        cards.sortedWith(
            compareByDescending<DdzCard> { it.v }.thenBy { it.suit },
        )

    // 判断点数集合是否连续
    /**
     * 判断一组点数是否连续（升序相邻差为 1）
     *
     * @param values 点数列表
     * @return 连续返回 true；空列表返回 false
     */
    private fun isConsecutive(values: List<Int>): Boolean {
        if (values.isEmpty()) return false
        val asc = values.sorted()
        for (i in 1 until asc.size) {
            if (asc[i] != asc[i - 1] + 1) return false
        }
        return true
    }

    // 查找连续三张组合
    /**
     * 查找满足长度的连续三张点数组合（仅到 A，且每个点数至少 3 张）
     *
     * @param values 降序点数列表
     * @param counts 点数张数映射
     * @param k 连续三张的长度
     * @return 所有连续的降序三张点数片段
     */
    private fun findTripleRuns(values: List<Int>, counts: Map<Int, Int>, k: Int): List<List<Int>> {
        val tripleRanks = values
            .filter { it <= 14 && (counts[it] ?: 0) >= 3 }
            .sortedDescending()
        val runs = ArrayList<List<Int>>()
        var i = 0
        while (i + k <= tripleRanks.size) {
            val slice = tripleRanks.subList(i, i + k)
            if (isConsecutive(slice)) runs.add(slice.toList())
            i++
        }
        return runs
    }

    // 识别牌型
    /**
     * 识别一组牌的牌型（返回 null 表示不符合任何合法牌型）
     *
     * @param cards 待识别的牌
     * @return 牌型信息；非法牌型返回 null
     */
    fun findType(cards: List<DdzCard>): DdzCardTypeInfo? {
        if (cards.isEmpty()) return null
        val len = cards.size
        val counts = HashMap<Int, Int>()
        for (c in cards) counts[c.v] = (counts[c.v] ?: 0) + 1
        val values = counts.keys.sortedDescending()
        val maxV = values[0]

        if (len == 2 && counts[16] == 1 && counts[17] == 1) {
            return DdzCardTypeInfo("rocket", 17, 2)
        }
        if (len == 4 && values.size == 1) return DdzCardTypeInfo("bomb", maxV, 4)
        if (len == 1) return DdzCardTypeInfo("single", maxV, 1)
        if (len == 2 && values.size == 1) return DdzCardTypeInfo("pair", maxV, 2)
        if (len == 3 && values.size == 1) return DdzCardTypeInfo("triple", maxV, 3)

        if (len == 4 && values.size == 2) {
            val triple = values.firstOrNull { counts[it] == 3 }
            if (triple != null) return DdzCardTypeInfo("triple_single", triple, 4)
        }
        if (len == 5 && values.size == 2) {
            val triple = values.firstOrNull { counts[it] == 3 }
            val pair = values.firstOrNull { counts[it] == 2 }
            if (triple != null && pair != null) return DdzCardTypeInfo("triple_pair", triple, 5)
        }

        if (len >= 5 && values.size == len && maxV <= 14 && isConsecutive(values)) {
            return DdzCardTypeInfo("straight", maxV, len)
        }
        if (len >= 6 && len % 2 == 0 && values.size == len / 2 && maxV <= 14 && isConsecutive(values)) {
            if (values.all { counts[it] == 2 }) {
                return DdzCardTypeInfo("pair_straight", maxV, len)
            }
        }

        if (len >= 6 && len % 3 == 0) {
            val k = len / 3
            if (k >= 2 && values.size == k && maxV <= 14 && isConsecutive(values)) {
                if (values.all { counts[it] == 3 }) {
                    return DdzCardTypeInfo("plane", maxV, len)
                }
            }
        }

        if (len >= 8 && len % 4 == 0) {
            val k = len / 4
            if (k >= 2) {
                for (run in findTripleRuns(values, counts, k)) {
                    val rem = HashMap<Int, Int>()
                    for (v in values) rem[v] = counts[v] ?: 0
                    for (v in run) rem[v] = (rem[v] ?: 0) - 3
                    if (run.any { (rem[it] ?: 0) > 0 }) continue
                    val total = rem.values.sum()
                    if (total == k) return DdzCardTypeInfo("plane_single", run.max(), len)
                }
            }
        }

        if (len >= 10 && len % 5 == 0) {
            val k = len / 5
            if (k >= 2) {
                for (run in findTripleRuns(values, counts, k)) {
                    val rem = HashMap<Int, Int>()
                    for (v in values) rem[v] = counts[v] ?: 0
                    for (v in run) rem[v] = (rem[v] ?: 0) - 3
                    if (run.any { (rem[it] ?: 0) > 0 }) continue
                    val remKeys = rem.keys.filter { (rem[it] ?: 0) > 0 }
                    if (remKeys.size == k && remKeys.all { rem[it] == 2 }) {
                        return DdzCardTypeInfo("plane_pair", run.max(), len)
                    }
                }
            }
        }

        if (len == 6) {
            val four = values.firstOrNull { counts[it] == 4 }
            if (four != null) return DdzCardTypeInfo("four_two", four, 6)
        }
        if (len == 8) {
            val four = values.firstOrNull { counts[it] == 4 }
            if (four != null) {
                val others = values.filter { it != four }
                if (others.size == 2 && counts[others[0]] == 2 && counts[others[1]] == 2) {
                    return DdzCardTypeInfo("four_two_pairs", four, 8)
                }
            }
        }
        return null
    }

    // 判断能否压过上家
    /**
     * 判断牌型 a 能否压过牌型 b
     *
     * @param a 待出的牌型
     * @param b 上家牌型（null 表示自己领出）
     * @return 能压过返回 true
     */
    fun canBeat(a: DdzCardTypeInfo?, b: DdzCardTypeInfo?): Boolean {
        if (b == null) return true
        if (a == null) return false
        if (a.type == "rocket") return true
        if (b.type == "rocket") return false
        if (a.type == "bomb" && b.type != "bomb") return true
        if (a.type != "bomb" && b.type == "bomb") return false
        if (a.type != b.type) return false
        if (a.cmpLen != b.cmpLen) return false
        return a.main > b.main
    }

    // 枚举手牌可出的候选牌型
    /**
     * 枚举一副手牌可出的所有候选牌型
     *
     * @param hand 手牌列表
     * @return 去重后的候选出牌列表
     */
    fun generateMoves(hand: List<DdzCard>): List<DdzMove> {
        val byRank = HashMap<Int, MutableList<DdzCard>>()
        for (c in hand) {
            byRank.getOrPut(c.v) { ArrayList() }.add(c)
        }
        for (arr in byRank.values) {
            arr.sortWith(compareBy { it.suit })
        }
        val ranks = byRank.keys.sortedDescending()
        val moves = ArrayList<DdzMove>()
        val seen = HashSet<String>()

        // 添加候选出牌并去重
        fun add(cards: List<DdzCard>) {
            if (cards.isEmpty()) return
            val typeInfo = findType(cards) ?: return
            val key = cards.map { it.id }.sorted().joinToString(",")
            if (!seen.add(key)) return
            moves.add(DdzMove(cards.toList(), typeInfo))
        }

        for (v in ranks) {
            val arr = byRank[v] ?: continue
            add(arr.subList(0, 1))
            if (arr.size >= 2) add(arr.subList(0, 2))
            if (arr.size >= 3) add(arr.subList(0, 3))
            if (arr.size >= 4) add(arr.subList(0, 4))
        }

        for (v in ranks) {
            val arr = byRank[v] ?: continue
            if (arr.size < 3) continue
            val triple = arr.subList(0, 3)
            val othersAsc = ranks.filter { it != v }.sorted()
            if (othersAsc.isNotEmpty()) {
                add(triple + byRank.getValue(othersAsc[0]).subList(0, 1))
            }
            for (r in othersAsc) {
                if (byRank.getValue(r).size >= 2) {
                    add(triple + byRank.getValue(r).subList(0, 2))
                    break
                }
            }
        }

        for (v in ranks) {
            val arr = byRank[v] ?: continue
            if (arr.size != 4) continue
            val four = arr.subList(0, 4)
            val othersAsc = ranks.filter { it != v }.sorted()
            val singles = ArrayList<DdzCard>()
            var i = 0
            while (i < othersAsc.size && singles.size < 2) {
                val list = byRank.getValue(othersAsc[i])
                var j = 0
                while (j < list.size && singles.size < 2) {
                    singles.add(list[j])
                    j++
                }
                i++
            }
            if (singles.size == 2) add(four + singles)
            val pairGroups = ArrayList<List<DdzCard>>()
            i = 0
            while (i < othersAsc.size && pairGroups.size < 2) {
                val list = byRank.getValue(othersAsc[i])
                if (list.size >= 2) pairGroups.add(list.subList(0, 2).toList())
                i++
            }
            if (pairGroups.size == 2) {
                add(four + pairGroups[0] + pairGroups[1])
            }
        }

        if (byRank.containsKey(16) && byRank.containsKey(17)) {
            add(listOf(byRank.getValue(16)[0], byRank.getValue(17)[0]))
        }

        val straightRanks = ranks.filter { it <= 14 }.sorted()
        var i = 0
        while (i < straightRanks.size) {
            var j = i
            while (j + 1 < straightRanks.size && straightRanks[j + 1] == straightRanks[j] + 1) j++
            val run = straightRanks.subList(i, j + 1)
            if (run.size >= 5) {
                for (len in 5..run.size) {
                    for (s in 0..run.size - len) {
                        val seg = run.subList(s, s + len)
                        add(seg.map { byRank.getValue(it)[0] })
                    }
                }
            }
            i = j + 1
        }

        val pairRanks = ranks
            .filter { it <= 14 && byRank.getValue(it).size >= 2 }
            .sorted()
        i = 0
        while (i < pairRanks.size) {
            var j = i
            while (j + 1 < pairRanks.size && pairRanks[j + 1] == pairRanks[j] + 1) j++
            val run = pairRanks.subList(i, j + 1)
            if (run.size >= 3) {
                for (len in 3..run.size) {
                    for (s in 0..run.size - len) {
                        val seg = run.subList(s, s + len)
                        val cards = ArrayList<DdzCard>()
                        for (v in seg) cards.addAll(byRank.getValue(v).subList(0, 2))
                        add(cards)
                    }
                }
            }
            i = j + 1
        }

        val tripleRanks = ranks
            .filter { it <= 14 && byRank.getValue(it).size >= 3 }
            .sorted()
        i = 0
        while (i < tripleRanks.size) {
            var j = i
            while (j + 1 < tripleRanks.size && tripleRanks[j + 1] == tripleRanks[j] + 1) j++
            val run = tripleRanks.subList(i, j + 1)
            if (run.size >= 2) {
                for (k in 2..run.size) {
                    for (s in 0..run.size - k) {
                        val seg = run.subList(s, s + k)
                        val tripleCards = ArrayList<DdzCard>()
                        for (v in seg) tripleCards.addAll(byRank.getValue(v).subList(0, 3))
                        add(tripleCards)
                        val wingPool = ArrayList<DdzCard>()
                        ranks.filter { it !in seg }
                            .sorted()
                            .forEach { r -> wingPool.addAll(byRank.getValue(r)) }
                        wingPool.sortWith(compareBy<DdzCard> { it.v }.thenBy { it.suit })
                        if (wingPool.size >= k) {
                            add(tripleCards + wingPool.subList(0, k))
                        }
                        val pairPool = ArrayList<List<DdzCard>>()
                        ranks.filter { it !in seg && byRank.getValue(it).size >= 2 }
                            .sorted()
                            .forEach { r ->
                                if (pairPool.size < k) {
                                    pairPool.add(byRank.getValue(r).subList(0, 2).toList())
                                }
                            }
                        if (pairPool.size >= k) {
                            val wings = ArrayList<DdzCard>()
                            for (p in pairPool.take(k)) wings.addAll(p)
                            add(tripleCards + wings)
                        }
                    }
                }
            }
            i = j + 1
        }
        return moves
    }

    // 统计点数张数
    /**
     * 统计一组牌中各点数的张数
     *
     * @param cards 牌列表
     * @return 点数 → 张数映射
     */
    fun cardRankCounts(cards: List<DdzCard>): Map<Int, Int> {
        val map = HashMap<Int, Int>()
        for (c in cards) map[c.v] = (map[c.v] ?: 0) + 1
        return map
    }

    // 计算拆炸弹/拆王惩罚
    /**
     * 计算拆炸弹、拆王炸出牌带来的额外代价
     *
     * @param hand 当前手牌
     * @param cards 拟出的牌
     * @return 惩罚值（越大越不倾向拆牌）
     */
    fun breakPenalty(hand: List<DdzCard>, cards: List<DdzCard>): Int {
        val before = cardRankCounts(hand)
        val used = cardRankCounts(cards)
        var penalty = 0
        for (v in used.keys) {
            if (before[v] == 4 && (used[v] ?: 0) < 4) penalty += 16
            if ((v == 16 || v == 17) && !(used.containsKey(16) && used.containsKey(17))) penalty += 12
        }
        if (before[16] == 1 && before[17] == 1 && !(used.containsKey(16) && used.containsKey(17))) {
            penalty += 10
        }
        return penalty
    }

    // 计算候选出牌代价
    /**
     * 计算候选出牌的综合代价（越低越优先）
     *
     * @param move 候选出牌
     * @param hand 当前手牌（用于拆牌惩罚，可为 null）
     * @return 代价数值
     */
    fun moveCost(move: DdzMove, hand: List<DdzCard>?): Double {
        val t = move.typeInfo
        var cost = t.main.toDouble()
        if (t.type == "bomb") cost += 60
        if (t.type == "rocket") cost += 100
        cost -= move.cards.size * 0.7
        if (hand != null) cost += breakPenalty(hand, move.cards)
        return cost
    }

    // 计算精确报牌语音键
    /**
     * 根据牌型与主牌点返回精确报牌语音键
     *
     * @param type 牌型标识
     * @param main 主牌点数
     * @return 语音资源键；无精确语音返回 null
     */
    fun rankVoiceKey(type: String, main: Int?): String? {
        if (main == null) return null
        if (type == "single" && main in 3..17) return "rank_single_$main"
        if (main < 3 || main > 15) return null
        if (type == "pair" || type == "triple" || type == "triple_single" || type == "triple_pair") {
            return "rank_${type}_$main"
        }
        return null
    }

    // 生成牌型中文念法
    /**
     * 生成牌型的中文念法（用于中央大字、气泡与消息）
     *
     * @param typeInfo 牌型信息
     * @return 中文念法（如 对三、顺子、炸弹）
     */
    fun cardCombinationName(typeInfo: DdzCardTypeInfo?): String {
        if (typeInfo == null) return ""
        val spoken = DdzConstants.rankSpoken[typeInfo.main] ?: ""
        return when (typeInfo.type) {
            "single" -> spoken
            "pair" -> "对$spoken"
            "triple" -> "三个$spoken"
            "triple_single" -> "三个${spoken}带一"
            "triple_pair" -> "三个${spoken}带一对"
            "straight" -> "顺子"
            "pair_straight" -> "连对"
            "plane" -> "飞机"
            "plane_single" -> "飞机带翅膀"
            "plane_pair" -> "飞机带对"
            "four_two" -> "四带二"
            "four_two_pairs" -> "四带两对"
            "bomb" -> "炸弹"
            "rocket" -> "王炸"
            else -> DdzConstants.typeNames[typeInfo.type] ?: "出牌"
        }
    }

    // 计算各点数剩余未出数量
    /**
     * 计算各点数剩余未出牌数量（全副牌 - 自己手牌 - 已打出的牌）
     *
     * @param ownHand 玩家自己的手牌
     * @param playedCards 已经打出的全部牌
     * @return 点数 → 剩余张数映射
     */
    fun computeRemainingCounts(ownHand: List<DdzCard>, playedCards: List<DdzCard>): Map<Int, Int> {
        val base = HashMap<Int, Int>()
        for (v in 3..15) base[v] = 4
        base[16] = 1
        base[17] = 1
        for (c in ownHand) base[c.v] = (base[c.v] ?: 0) - 1
        for (c in playedCards) base[c.v] = (base[c.v] ?: 0) - 1
        return base
    }
}
