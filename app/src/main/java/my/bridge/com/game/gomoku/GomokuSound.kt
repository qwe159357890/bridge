package my.bridge.com.game.gomoku

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

import my.bridge.com.R

/**
 * 五子棋轻量音效播放器。
 *
 * 使用 [SoundPool] 播放随包内置的专用短音效（WAV 资源）：
 * - 落子：短促木质点击音；
 * - 胜利：明亮上行琶音 + 结尾和弦；
 * - 失败：小调下行旋律；
 * - 和棋：中性双音；
 * - 认输：低沉两段下行音；
 * - 点击：轻量界面提示音。
 *
 * 全部音效默认满音量播放（1.0），不申请音频焦点、不创建常驻播放器；
 * 音效开关由用户设置控制，异常时静默降级。
 */
object GomokuSound {

    /** 满档音量（SoundPool 音量范围 0.0 ~ 1.0）。 */
    private const val MAX_VOLUME = 1.0f

    /** 最大同时播放流数。 */
    private const val MAX_STREAMS = 4

    /** 音效池。 */
    private var soundPool: SoundPool? = null

    private var moveSampleId: Int = 0
    private var clickSampleId: Int = 0
    private var winSampleId: Int = 0
    private var loseSampleId: Int = 0
    private var drawSampleId: Int = 0
    private var resignSampleId: Int = 0

    // 初始化音效池并加载内置音效
    /**
     * 初始化音效池并预加载全部内置音效
     *
     * 幂等；离开五子棋页面释放后再次进入会重新加载。
     *
     * @param context 应用上下文
     */
    @Synchronized
    fun init(context: Context) {
        if (soundPool != null) return
        val app = context.applicationContext
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val pool = SoundPool.Builder()
            .setMaxStreams(MAX_STREAMS)
            .setAudioAttributes(attributes)
            .build()
        soundPool = pool
        moveSampleId = pool.load(app, R.raw.gomoku_move, 1)
        clickSampleId = pool.load(app, R.raw.gomoku_click, 1)
        winSampleId = pool.load(app, R.raw.gomoku_win, 1)
        loseSampleId = pool.load(app, R.raw.gomoku_lose, 1)
        drawSampleId = pool.load(app, R.raw.gomoku_draw, 1)
        resignSampleId = pool.load(app, R.raw.gomoku_resign, 1)
    }

    // 播放松子音
    /**
     * 播放落子专用提示音
     */
    fun playStone() {
        playSample(moveSampleId, priority = 2)
    }

    // 播放按钮点击音
    /**
     * 播放界面点击提示音（悔棋/新局/设置等）
     */
    fun playClick() {
        playSample(clickSampleId, priority = 1)
    }

    // 播放胜利音
    /**
     * 播放胜利旋律音效
     */
    fun playWin() {
        playSample(winSampleId, priority = 3)
    }

    // 播放失败音
    /**
     * 播放失败旋律音效
     */
    fun playLose() {
        playSample(loseSampleId, priority = 3)
    }

    // 播放和棋音
    /**
     * 播放和棋提示音效
     */
    fun playDraw() {
        playSample(drawSampleId, priority = 2)
    }

    // 播放认输音
    /**
     * 播放认输提示音效
     */
    fun playResign() {
        playSample(resignSampleId, priority = 3)
    }

    // 播放指定音效
    /**
     * 以满音量播放指定音效样本
     *
     * @param sampleId SoundPool 样本标识
     * @param priority 播放优先级
     */
    @Synchronized
    private fun playSample(sampleId: Int, priority: Int) {
        val pool = soundPool ?: return
        if (sampleId == 0) return
        runCatching {
            pool.play(sampleId, MAX_VOLUME, MAX_VOLUME, priority, 0, 1.0f)
        }
    }

    // 释放音效池
    /**
     * 释放音效池资源并重置样本标识
     *
     * 离开五子棋页面时调用，避免长期占用音频资源。
     */
    @Synchronized
    fun release() {
        runCatching { soundPool?.release() }
        soundPool = null
        moveSampleId = 0
        clickSampleId = 0
        winSampleId = 0
        loseSampleId = 0
        drawSampleId = 0
        resignSampleId = 0
    }
}
