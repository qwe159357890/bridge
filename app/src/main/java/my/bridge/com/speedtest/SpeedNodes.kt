package my.bridge.com.speedtest

/**
 * 测速节点协议种类（决定 URL 参数的拼装方式）。
 *
 * LIBRESPEED：标准 LibreSpeed 后端（garbage.php / empty.php / getIP.php 三件套），
 * 国内高校公共节点均为该协议（节点清单来源：references/librespeed-china-education.json，
 * 即 i-abc/speedtest 项目维护的教育网节点列表，2024-03 版）。
 * CLOUDFLARE：Cloudflare speed.cloudflare.com 公共端点（__down / __up / meta），
 * 作为高校节点全部不可用时的国际兜底（国内访问质量不稳定，仅排在最后）。
 */
enum class SpeedNodeKind {
    /** 标准 LibreSpeed 后端（国内高校节点）。 */
    LIBRESPEED,

    /** Cloudflare 公共测速端点（兜底）。 */
    CLOUDFLARE,
}

/**
 * 单个测速节点定义。
 *
 * :param id: 节点唯一标识（稳定字符串，供选择记忆与日志定位）
 * :param name: 节点展示名（中文，供 UI 节点选择器显示）
 * :param kind: 协议种类（决定 URL 参数拼装方式，见 [SpeedNodeKind]）
 * :param server: 服务器根地址（含协议，如 https://test.ustc.edu.cn）
 * :param downloadPath: 下载测速路径（LibreSpeed 通常为 garbage.php 类路径）
 * :param uploadPath: 上传测速路径（LibreSpeed 通常为 empty.php 类路径）
 * :param pingPath: 延迟探测路径（LibreSpeed 通常与上传路径相同，默认复用）
 * :param ipInfoPath: IP/ISP 信息路径（LibreSpeed 为 getIP.php；无则传 null，展示层跳过）
 */
data class SpeedNode(
    val id: String,
    val name: String,
    val kind: SpeedNodeKind,
    val server: String,
    val downloadPath: String,
    val uploadPath: String,
    val pingPath: String = uploadPath,
    val ipInfoPath: String? = null,
) {

    // 拼接根地址与路径（统一去重斜杠，避免 server 末尾带斜杠时出现双斜杠）
    /**
     * 拼接根地址与路径。
     *
     * :param path: 路径（以 / 开头）
     * :return: 完整 URL 前缀（不含查询参数）
     */
    private fun join(path: String): String {
        val base = server.trimEnd('/')
        val sub = path.trimStart('/')
        return "$base/$sub"
    }

    // 构造延迟探测请求 URL（加 cors 与防缓存随机参数）
    /**
     * 构造延迟探测请求 URL。
     *
     * LibreSpeed 走 ping 路径（empty.php 立即返回 200）；
     * Cloudflare 用 bytes=0 的最小响应。nocache 参数防止任何中间层缓存。
     *
     * :return: 完整 URL
     */
    fun pingUrl(): String =
        when (kind) {
            SpeedNodeKind.LIBRESPEED -> "${join(pingPath)}?cors=true&nocache=${System.nanoTime()}"
            SpeedNodeKind.CLOUDFLARE -> "${join(pingPath)}?bytes=0&cors=true&nocache=${System.nanoTime()}"
        }

    // 构造下载测速请求 URL（chunkBytes 为本次请求的字节数）
    /**
     * 构造下载测速请求 URL。
     *
     * LibreSpeed 用 ckSize 参数（单位 MB，须整 MB，服务端上限 1024）；
     * Cloudflare 用 bytes 参数（字节）。
     *
     * :param chunkBytes: 本次请求的字节数（LibreSpeed 节点须为整 MB）
     * :return: 完整 URL
     */
    fun downloadUrl(chunkBytes: Long): String =
        when (kind) {
            SpeedNodeKind.LIBRESPEED ->
                "${join(downloadPath)}?ckSize=${chunkBytes / 1048576}&cors=true&nocache=${System.nanoTime()}"
            SpeedNodeKind.CLOUDFLARE ->
                "${join(downloadPath)}?bytes=$chunkBytes&cors=true&nocache=${System.nanoTime()}"
        }

    // 构造上传测速请求 URL
    /**
     * 构造上传测速请求 URL（POST 随机数据，服务端接收即丢弃）。
     *
     * :return: 完整 URL
     */
    fun uploadUrl(): String =
        when (kind) {
            SpeedNodeKind.LIBRESPEED -> "${join(uploadPath)}?cors=true&nocache=${System.nanoTime()}"
            SpeedNodeKind.CLOUDFLARE -> "${join(uploadPath)}?cors=true&nocache=${System.nanoTime()}"
        }

    // 构造 IP/ISP 信息请求 URL
    /**
     * 构造 IP/ISP 信息请求 URL。
     *
     * :return: 完整 URL；节点无该路径时返回 null
     */
    fun ipInfoUrl(): String? {
        val path = ipInfoPath ?: return null
        return "${join(path)}?cors=true&nocache=${System.nanoTime()}"
    }
}

/**
 * 内置测速节点清单（全部走公共公益节点，流量克制是硬约束）。
 *
 * 清单构成：国内教育网高校 LibreSpeed 节点（v4，优先）+ Cloudflare 兜底（最后）。
 * 高校节点来自 references/librespeed-china-education.json；如果后续有节点下线，
 * 增删 [ALL] 列表即可，无需改动协议层。
 */
object BuiltinSpeedNodes {

    /** 节点清单（顺序即「自动选择」兜底顺序，延迟探测失败时按序取第一个可用）。 */
    val ALL: List<SpeedNode> = listOf(
        SpeedNode(
            id = "nuaa",
            name = "南京航空航天大学",
            kind = SpeedNodeKind.LIBRESPEED,
            server = "http://speed.nuaa.edu.cn",
            downloadPath = "/backend/garbage.php",
            uploadPath = "/backend/empty.php",
            ipInfoPath = "/backend/getIP.php",
        ),
        SpeedNode(
            id = "sjtu",
            name = "上海交通大学",
            kind = SpeedNodeKind.LIBRESPEED,
            server = "https://wsus.sjtu.edu.cn",
            downloadPath = "/speedtest/backend/garbage.php",
            uploadPath = "/speedtest/backend/empty.php",
            ipInfoPath = "/speedtest/backend/getIP.php",
        ),
        SpeedNode(
            id = "ustc",
            name = "中国科学技术大学",
            kind = SpeedNodeKind.LIBRESPEED,
            server = "https://test.ustc.edu.cn",
            downloadPath = "/backend/garbage.php",
            uploadPath = "/backend/empty.php",
            ipInfoPath = "/backend/getIP.php",
        ),
        SpeedNode(
            id = "neu",
            name = "东北大学",
            kind = SpeedNodeKind.LIBRESPEED,
            server = "https://speed.neu.edu.cn",
            downloadPath = "/garbage.php",
            uploadPath = "/empty.php",
            ipInfoPath = "/getIP.php",
        ),
        SpeedNode(
            id = "seu",
            name = "东南大学",
            kind = SpeedNodeKind.LIBRESPEED,
            server = "https://xnfz.seu.edu.cn",
            downloadPath = "/speed/garbage.php",
            uploadPath = "/speed/empty.php",
            ipInfoPath = "/speed/getIP.php",
        ),
        SpeedNode(
            id = "shu",
            name = "上海大学",
            kind = SpeedNodeKind.LIBRESPEED,
            server = "https://speedtest.shu.edu.cn",
            downloadPath = "/backend/garbage.php",
            uploadPath = "/backend/empty.php",
            ipInfoPath = "/backend/getIP.php",
        ),
        SpeedNode(
            id = "zju",
            name = "浙江大学",
            kind = SpeedNodeKind.LIBRESPEED,
            server = "http://speedtest.zju.edu.cn",
            downloadPath = "/garbage.php",
            uploadPath = "/empty.php",
            ipInfoPath = "/getIP.php",
        ),
        SpeedNode(
            id = "cloudflare",
            name = "Cloudflare",
            kind = SpeedNodeKind.CLOUDFLARE,
            server = "https://speed.cloudflare.com",
            downloadPath = "/__down",
            uploadPath = "/__up",
            pingPath = "/__down",
            ipInfoPath = "/meta",
        ),
    )
}
