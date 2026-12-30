package my.bridge.com.game.doudizhu

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.media.ToneGenerator

import my.bridge.com.core.common.DiagLog

/**
 * 斗地主音效与背景音乐播放器。
 *
 * - 真人语音/牌型/按牌点精确报牌/角色语音包/BGM/爆炸/飞机全部来自 res/raw 内置资源；
 * - 短音效用 SoundPool 播放，背景音乐用 MediaPlayer 循环播放（音量 0.3）；
 * - 不申请音频焦点，开关由页面设置控制，异常时静默降级。
 */
object DoudizhuSound {

    private const val TAG = "斗地主音效"

    /** 最大同时播放流数。 */
    private const val MAX_STREAMS = 16

    private var soundPool: SoundPool? = null
    private var toneGenerator: ToneGenerator? = null
    private var bgmPlayer: MediaPlayer? = null

    private val voiceIds = HashMap<String, Int>()
    private val packIds = HashMap<String, Int>()
    private var cc0Slide01Id: Int = 0
    private var cc0Slide04Id: Int = 0
    private var bombBoomId: Int = 0
    private var airplaneId: Int = 0

    private var initialized = false

    /** 背景音乐开关（独立于音效开关）。 */
    var musicOn: Boolean = true

    /** 宿主页面是否在前台。 */
    private var hostActive: Boolean = false

    // 初始化音效池并预加载全部内置音频
    /**
     * 初始化音效池、音调发生器与背景音乐并预加载全部内置音频
     *
     * 幂等；[release] 后再次进入会重新加载。
     *
     * @param context 任意上下文，内部使用 applicationContext
     */
    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        runCatching {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(MAX_STREAMS)
                .setAudioAttributes(attributes)
                .build()
            soundPool = pool
            toneGenerator = runCatching {
                ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            }.getOrNull()

            DoudizhuSoundRes.voice.forEach { (key, resId) ->
                voiceIds[key] = pool.load(app, resId, 1)
            }
            DoudizhuSoundRes.pack.forEach { (key, resId) ->
                packIds[key] = pool.load(app, resId, 1)
            }
            cc0Slide01Id = pool.load(app, DoudizhuSoundRes.cc0Slide01, 1)
            cc0Slide04Id = pool.load(app, DoudizhuSoundRes.cc0Slide04, 1)
            bombBoomId = pool.load(app, DoudizhuSoundRes.bombBoom, 1)
            airplaneId = pool.load(app, DoudizhuSoundRes.airplane, 1)

            bgmPlayer = runCatching {
                MediaPlayer.create(app, DoudizhuSoundRes.bgm)?.apply {
                    isLooping = true
                    setVolume(0.3f, 0.3f)
                }
            }.getOrNull()
            initialized = true
            DiagLog.i(TAG, "音效资源加载完成 语音=${voiceIds.size} 语音包=${packIds.size}")
        }.onFailure {
            DiagLog.e(TAG, "音效资源加载失败", it)
        }
    }

    // 设置宿主页面前后台状态
    /**
     * 更新宿主页面是否在前台并刷新背景音乐播放状态
     *
     * @param active true 页面可见，false 页面进入后台
     */
    @Synchronized
    fun setHostActive(active: Boolean) {
        hostActive = active
        refreshMusic()
    }

    // 设置背景音乐开关
    /**
     * 设置背景音乐开关并立即生效
     *
     * @param on true 开启背景音乐
     */
    @Synchronized
    fun setMusicEnabled(on: Boolean) {
        musicOn = on
        refreshMusic()
    }

    // 刷新背景音乐播放状态
    /**
     * 按「音乐开关 + 页面在前台」刷新背景音乐播放或暂停
     */
    private fun refreshMusic() {
        val player = bgmPlayer ?: return
        runCatching {
            if (musicOn && hostActive) {
                if (!player.isPlaying) player.start()
            } else {
                if (player.isPlaying) player.pause()
            }
        }
    }

    // 播放基础语音
    /**
     * 播放动作/牌型/精确报牌语音
     *
     * @param key 语音键（与 DoudizhuSoundRes.voice 一致）
     * @param vol 音量 0~1，默认 0.95
     * @return 播放请求是否已提交
     */
    @Synchronized
    fun playVoice(key: String, vol: Float = 0.95f): Boolean {
        val id = voiceIds[key] ?: return false
        return playSample(id, vol)
    }

    // 播放角色语音包台词
    /**
     * 播放 B 站语音包切分后的角色台词
     *
     * @param id 台词标识（与 DoudizhuSoundRes.pack 一致）
     * @param vol 音量 0~1，默认 0.95
     * @return 播放请求是否已提交
     */
    @Synchronized
    fun playPackVoice(id: String, vol: Float = 0.95f): Boolean {
        val sample = packIds[id] ?: return false
        return playSample(sample, vol)
    }

    // 播放 CC0 纸牌音效
    /**
     * 播放 CC0 纸牌摩擦/拍牌音效
     *
     * @param slide01 true 播放发牌/选牌音（01），false 播放拍牌音（04）
     * @param vol 音量 0~1
     */
    @Synchronized
    fun playCc0(slide01: Boolean, vol: Float) {
        playSample(if (slide01) cc0Slide01Id else cc0Slide04Id, vol)
    }

    // 播放爆炸音效
    /**
     * 播放原创“嘣”爆炸音效
     *
     * @param vol 音量 0~1
     * @return 播放请求是否已提交
     */
    @Synchronized
    fun playBombBoom(vol: Float = 0.92f): Boolean = playSample(bombBoomId, vol)

    // 播放飞机引擎音效
    /**
     * 播放原创飞机喷气引擎音效
     *
     * @param vol 音量 0~1
     * @return 播放请求是否已提交
     */
    @Synchronized
    fun playAirplane(vol: Float = 0.8f): Boolean = playSample(airplaneId, vol)

    // 播放轻提示音
    /**
     * 播放界面点击/提示轻音
     */
    @Synchronized
    fun playBeep() {
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 30) }
    }

    // 播放错误提示音
    /**
     * 播放操作不合法时的低沉提示音
     */
    @Synchronized
    fun playErrorBeep() {
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_NACK, 90) }
    }

    // 播放确定地主提示音
    /**
     * 播放确定地主/翻底牌时的双音提示
     */
    @Synchronized
    fun playDoubleBeep() {
        runCatching {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 70)
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 90)
        }
    }

    // 播放 SoundPool 样本
    /**
     * 以指定音量播放 SoundPool 样本
     *
     * @param sampleId 样本标识
     * @param vol 音量 0~1
     * @return 样本有效并已提交播放返回 true
     */
    private fun playSample(sampleId: Int, vol: Float): Boolean {
        val pool = soundPool ?: return false
        if (sampleId == 0) return false
        val clamped = vol.coerceIn(0f, 1f)
        return runCatching {
            pool.play(sampleId, clamped, clamped, 1, 0, 1.0f)
            true
        }.getOrDefault(false)
    }

    // 释放全部音频资源
    /**
     * 释放音效池、音调发生器与背景音乐播放器
     *
     * 离开斗地主页面时调用，避免长期占用音频资源。
     */
    @Synchronized
    fun release() {
        hostActive = false
        runCatching { bgmPlayer?.stop() }
        runCatching { bgmPlayer?.release() }
        bgmPlayer = null
        runCatching { soundPool?.release() }
        soundPool = null
        runCatching { toneGenerator?.release() }
        toneGenerator = null
        voiceIds.clear()
        packIds.clear()
        cc0Slide01Id = 0
        cc0Slide04Id = 0
        bombBoomId = 0
        airplaneId = 0
        initialized = false
    }
}
