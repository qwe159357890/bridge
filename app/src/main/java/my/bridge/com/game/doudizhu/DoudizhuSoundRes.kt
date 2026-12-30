package my.bridge.com.game.doudizhu

import my.bridge.com.R

/**
 * 斗地主音频资源映射（由脚本从 HTML 原型 sounds 目录生成）。
 *
 * voice 为动作/牌型/精确报牌语音，pack 为 B 站语音包 AI 切分角色台词。
 */
internal object DoudizhuSoundRes {

    /** 动作、牌型与按牌点精确报牌语音资源（key 与文件名一致）。 */
    val voice: Map<String, Int> = mapOf(
        "beat_dead" to R.raw.ddz_beat_dead,
        "bomb" to R.raw.ddz_bomb,
        "call_landlord" to R.raw.ddz_call_landlord,
        "double" to R.raw.ddz_double,
        "four_two" to R.raw.ddz_four_two,
        "four_two_pairs" to R.raw.ddz_four_two_pairs,
        "lose" to R.raw.ddz_lose,
        "no_call" to R.raw.ddz_no_call,
        "no_double" to R.raw.ddz_no_double,
        "no_rob" to R.raw.ddz_no_rob,
        "pair" to R.raw.ddz_pair,
        "pair_straight" to R.raw.ddz_pair_straight,
        "pass" to R.raw.ddz_pass,
        "pass_buyao" to R.raw.ddz_pass_buyao,
        "pass_guo" to R.raw.ddz_pass_guo,
        "pass_yaobuqi" to R.raw.ddz_pass_yaobuqi,
        "plane" to R.raw.ddz_plane,
        "plane_wing" to R.raw.ddz_plane_wing,
        "rank_pair_10" to R.raw.ddz_rank_pair_10,
        "rank_pair_11" to R.raw.ddz_rank_pair_11,
        "rank_pair_12" to R.raw.ddz_rank_pair_12,
        "rank_pair_13" to R.raw.ddz_rank_pair_13,
        "rank_pair_14" to R.raw.ddz_rank_pair_14,
        "rank_pair_15" to R.raw.ddz_rank_pair_15,
        "rank_pair_3" to R.raw.ddz_rank_pair_3,
        "rank_pair_4" to R.raw.ddz_rank_pair_4,
        "rank_pair_5" to R.raw.ddz_rank_pair_5,
        "rank_pair_6" to R.raw.ddz_rank_pair_6,
        "rank_pair_7" to R.raw.ddz_rank_pair_7,
        "rank_pair_8" to R.raw.ddz_rank_pair_8,
        "rank_pair_9" to R.raw.ddz_rank_pair_9,
        "rank_single_10" to R.raw.ddz_rank_single_10,
        "rank_single_11" to R.raw.ddz_rank_single_11,
        "rank_single_12" to R.raw.ddz_rank_single_12,
        "rank_single_13" to R.raw.ddz_rank_single_13,
        "rank_single_14" to R.raw.ddz_rank_single_14,
        "rank_single_15" to R.raw.ddz_rank_single_15,
        "rank_single_16" to R.raw.ddz_rank_single_16,
        "rank_single_17" to R.raw.ddz_rank_single_17,
        "rank_single_3" to R.raw.ddz_rank_single_3,
        "rank_single_4" to R.raw.ddz_rank_single_4,
        "rank_single_5" to R.raw.ddz_rank_single_5,
        "rank_single_6" to R.raw.ddz_rank_single_6,
        "rank_single_7" to R.raw.ddz_rank_single_7,
        "rank_single_8" to R.raw.ddz_rank_single_8,
        "rank_single_9" to R.raw.ddz_rank_single_9,
        "rank_triple_10" to R.raw.ddz_rank_triple_10,
        "rank_triple_11" to R.raw.ddz_rank_triple_11,
        "rank_triple_12" to R.raw.ddz_rank_triple_12,
        "rank_triple_13" to R.raw.ddz_rank_triple_13,
        "rank_triple_14" to R.raw.ddz_rank_triple_14,
        "rank_triple_15" to R.raw.ddz_rank_triple_15,
        "rank_triple_3" to R.raw.ddz_rank_triple_3,
        "rank_triple_4" to R.raw.ddz_rank_triple_4,
        "rank_triple_5" to R.raw.ddz_rank_triple_5,
        "rank_triple_6" to R.raw.ddz_rank_triple_6,
        "rank_triple_7" to R.raw.ddz_rank_triple_7,
        "rank_triple_8" to R.raw.ddz_rank_triple_8,
        "rank_triple_9" to R.raw.ddz_rank_triple_9,
        "rank_triple_pair_10" to R.raw.ddz_rank_triple_pair_10,
        "rank_triple_pair_11" to R.raw.ddz_rank_triple_pair_11,
        "rank_triple_pair_12" to R.raw.ddz_rank_triple_pair_12,
        "rank_triple_pair_13" to R.raw.ddz_rank_triple_pair_13,
        "rank_triple_pair_14" to R.raw.ddz_rank_triple_pair_14,
        "rank_triple_pair_15" to R.raw.ddz_rank_triple_pair_15,
        "rank_triple_pair_3" to R.raw.ddz_rank_triple_pair_3,
        "rank_triple_pair_4" to R.raw.ddz_rank_triple_pair_4,
        "rank_triple_pair_5" to R.raw.ddz_rank_triple_pair_5,
        "rank_triple_pair_6" to R.raw.ddz_rank_triple_pair_6,
        "rank_triple_pair_7" to R.raw.ddz_rank_triple_pair_7,
        "rank_triple_pair_8" to R.raw.ddz_rank_triple_pair_8,
        "rank_triple_pair_9" to R.raw.ddz_rank_triple_pair_9,
        "rank_triple_single_10" to R.raw.ddz_rank_triple_single_10,
        "rank_triple_single_11" to R.raw.ddz_rank_triple_single_11,
        "rank_triple_single_12" to R.raw.ddz_rank_triple_single_12,
        "rank_triple_single_13" to R.raw.ddz_rank_triple_single_13,
        "rank_triple_single_14" to R.raw.ddz_rank_triple_single_14,
        "rank_triple_single_15" to R.raw.ddz_rank_triple_single_15,
        "rank_triple_single_3" to R.raw.ddz_rank_triple_single_3,
        "rank_triple_single_4" to R.raw.ddz_rank_triple_single_4,
        "rank_triple_single_5" to R.raw.ddz_rank_triple_single_5,
        "rank_triple_single_6" to R.raw.ddz_rank_triple_single_6,
        "rank_triple_single_7" to R.raw.ddz_rank_triple_single_7,
        "rank_triple_single_8" to R.raw.ddz_rank_triple_single_8,
        "rank_triple_single_9" to R.raw.ddz_rank_triple_single_9,
        "rob_landlord" to R.raw.ddz_rob_landlord,
        "rocket" to R.raw.ddz_rocket,
        "single" to R.raw.ddz_single,
        "spring" to R.raw.ddz_spring,
        "straight" to R.raw.ddz_straight,
        "triple" to R.raw.ddz_triple,
        "triple_pair" to R.raw.ddz_triple_pair,
        "triple_single" to R.raw.ddz_triple_single,
        "warn_one" to R.raw.ddz_warn_one,
        "warn_two" to R.raw.ddz_warn_two,
        "win" to R.raw.ddz_win,
    )

    /** B 站语音包切分后的 28 条角色台词资源。 */
    val pack: Map<String, Int> = mapOf(
        "v1_01_dont_quarrel" to R.raw.ddz_v1_01_dont_quarrel,
        "v1_02_dont_go" to R.raw.ddz_v1_02_dont_go,
        "v1_03_hello" to R.raw.ddz_v1_03_hello,
        "v1_04_sorry_leave" to R.raw.ddz_v1_04_sorry_leave,
        "v1_05_cooperate" to R.raw.ddz_v1_05_cooperate,
        "v1_06_hurry" to R.raw.ddz_v1_06_hurry,
        "v1_07_good_cards" to R.raw.ddz_v1_07_good_cards,
        "v1_08_mm_or_gg" to R.raw.ddz_v1_08_mm_or_gg,
        "v1_09_make_friends" to R.raw.ddz_v1_09_make_friends,
        "v1_10_contact" to R.raw.ddz_v1_10_contact,
        "v1_11_play_again" to R.raw.ddz_v1_11_play_again,
        "v1_12_leave" to R.raw.ddz_v1_12_leave,
        "v1_13_goodbye" to R.raw.ddz_v1_13_goodbye,
        "v1_14_disconnect" to R.raw.ddz_v1_14_disconnect,
        "v1_15_quarrel2" to R.raw.ddz_v1_15_quarrel2,
        "v1_16_dont_go2" to R.raw.ddz_v1_16_dont_go2,
        "v2_01_hello" to R.raw.ddz_v2_01_hello,
        "v2_02_sorry_leave" to R.raw.ddz_v2_02_sorry_leave,
        "v2_03_cooperate" to R.raw.ddz_v2_03_cooperate,
        "v2_04_hurry" to R.raw.ddz_v2_04_hurry,
        "v2_05_good_cards" to R.raw.ddz_v2_05_good_cards,
        "v2_06_mm_or_gg" to R.raw.ddz_v2_06_mm_or_gg,
        "v2_07_make_friends" to R.raw.ddz_v2_07_make_friends,
        "v2_08_contact" to R.raw.ddz_v2_08_contact,
        "v2_09_play_again" to R.raw.ddz_v2_09_play_again,
        "v2_10_leave" to R.raw.ddz_v2_10_leave,
        "v2_11_goodbye" to R.raw.ddz_v2_11_goodbye,
        "v2_12_disconnect" to R.raw.ddz_v2_12_disconnect,
    )

    /** CC0 纸牌摩擦音效：发牌/选牌。 */
    val cc0Slide01: Int = R.raw.ddz_cc0_card_slide_01

    /** CC0 纸牌拍牌音效：出牌/炸弹。 */
    val cc0Slide04: Int = R.raw.ddz_cc0_card_slide_04

    /** 原创“嘣”爆炸音效。 */
    val bombBoom: Int = R.raw.ddz_bomb_boom

    /** 原创飞机喷气引擎音效。 */
    val airplane: Int = R.raw.ddz_airplane

    /** B 站 BV1Ksng6bEqK p1 背景音乐。 */
    val bgm: Int = R.raw.ddz_bgm
}
