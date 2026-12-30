package com.rcplayer.app.core.model

enum class AiHookTarget {
    MAIN,
    LUMA,
}

enum class AiModelInstallState {
    NOT_INSTALLED,
    DOWNLOADING,
    INSTALLED,
    FAILED,
}

data class AiModelSpec(
    val id: String,
    val displayName: String,
    val shortName: String,
    val subtitle: String,
    val repoName: String,
    val license: String,
    val scaleFactor: Int,
    val hookTarget: AiHookTarget,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val fileName: String,
)

/**
 * Real-time GPU neural shader packs. These are GLSL/mpv multi-pass shaders: their CNN weights
 * live directly inside the shader source, so KB-sized files are expected. Every entry is pinned
 * to a reproducible URL and verified by exact size + SHA-256 before it can be activated.
 */
object AiModelCatalog {
    private const val ANIME4K_TAG = "v4.0.1"
    private const val ANIME4K_BASE = "https://raw.githubusercontent.com/bloc97/Anime4K/$ANIME4K_TAG/glsl"

    private fun anime4k(
        id: String,
        displayName: String,
        shortName: String,
        subtitles: String,
        scaleFactor: Int,
        directory: String,
        fileName: String,
        sha256: String,
        sizeBytes: Long,
    ) = AiModelSpec(
        id = id,
        displayName = displayName,
        shortName = shortName,
        subtitle = "$subtitles · GPU neural shader",
        repoName = "bloc97/Anime4K ($ANIME4K_TAG)",
        license = "MIT",
        scaleFactor = scaleFactor,
        hookTarget = AiHookTarget.MAIN,
        downloadUrl = "$ANIME4K_BASE/$directory/$fileName",
        sha256 = sha256,
        sizeBytes = sizeBytes,
        fileName = fileName,
    )

    val models: List<AiModelSpec> = listOf(
        AiModelSpec(
            id = "fsrcnnx_x2_fast",
            displayName = "FSRCNNX x2 Fast (8-0-4-1)",
            shortName = "FSRCNNX Fast",
            subtitle = "2× live-action CNN upscaler · 720p→1440p / 1080p→4K · GPU neural shader",
            repoName = "igv/FSRCNN-TensorFlow (release 1.1)",
            license = "LGPL-3.0",
            scaleFactor = 2,
            hookTarget = AiHookTarget.LUMA,
            downloadUrl = "https://github.com/igv/FSRCNN-TensorFlow/releases/download/1.1/FSRCNNX_x2_8-0-4-1.glsl",
            sha256 = "e800dbc5c1c95185cc82216c597724533ff5f2880179f256eef600f03e8dc2ae",
            sizeBytes = 71_296L,
            fileName = "FSRCNNX_x2_8-0-4-1.glsl",
        ),
        AiModelSpec(
            id = "fsrcnnx_x2_high",
            displayName = "FSRCNNX x2 High (16-0-4-1)",
            shortName = "FSRCNNX High",
            subtitle = "2× high-capacity CNN upscaler · flagship GPUs · GPU neural shader",
            repoName = "igv/FSRCNN-TensorFlow (release 1.1)",
            license = "LGPL-3.0",
            scaleFactor = 2,
            hookTarget = AiHookTarget.LUMA,
            downloadUrl = "https://github.com/igv/FSRCNN-TensorFlow/releases/download/1.1/FSRCNNX_x2_16-0-4-1.glsl",
            sha256 = "d5a24a271e5d9a3f7f7a053b150c460a44c25b3cf7f770857d57cc3a2e1c9965",
            sizeBytes = 246_868L,
            fileName = "FSRCNNX_x2_16-0-4-1.glsl",
        ),
        anime4k(
            id = "anime4k_upscale_cnn_x2_s",
            displayName = "Anime4K Upscale CNN x2 (S)",
            shortName = "Anime4K x2 S",
            subtitles = "2× ultra-fast CNN upscaler · lightest Anime4K pack",
            scaleFactor = 2,
            directory = "Upscale",
            fileName = "Anime4K_Upscale_CNN_x2_S.glsl",
            sha256 = "4c53ec2e287908f7ee7bcb266b0170421626d663576468b7d7dafc62962649a4",
            sizeBytes = 18_638L,
        ),
        anime4k(
            id = "anime4k_upscale_cnn_x2_m",
            displayName = "Anime4K Upscale CNN x2 (M)",
            shortName = "Anime4K x2 M",
            subtitles = "2× balanced CNN upscaler · crisp edges & detail",
            scaleFactor = 2,
            directory = "Upscale",
            fileName = "Anime4K_Upscale_CNN_x2_M.glsl",
            sha256 = "716e02098a68f0d648761f2b96b4dd139e1cb09b174bb369fca3aa34328fff7e",
            sizeBytes = 37_685L,
        ),
        anime4k(
            id = "anime4k_upscale_cnn_x2_l",
            displayName = "Anime4K Upscale CNN x2 (L)",
            shortName = "Anime4K x2 L",
            subtitles = "2× higher-capacity CNN upscaler · stronger line restoration",
            scaleFactor = 2,
            directory = "Upscale",
            fileName = "Anime4K_Upscale_CNN_x2_L.glsl",
            sha256 = "db1fedf7be82f6fd9034e6bf39b64daf2b7576988bb584ec38f24f5236b1cd97",
            sizeBytes = 73_443L,
        ),
        anime4k(
            id = "anime4k_upscale_cnn_x2_vl",
            displayName = "Anime4K Upscale CNN x2 (VL)",
            shortName = "Anime4K x2 VL",
            subtitles = "2× very-large CNN upscaler · maximum detail, heavy GPU",
            scaleFactor = 2,
            directory = "Upscale",
            fileName = "Anime4K_Upscale_CNN_x2_VL.glsl",
            sha256 = "5638fe31c37c151a3443fea3451a3ef91af073f4dbb9615f6c0d1e29db11493d",
            sizeBytes = 146_743L,
        ),
        anime4k(
            id = "anime4k_upscale_cnn_x2_ul",
            displayName = "Anime4K Upscale CNN x2 (UL)",
            shortName = "Anime4K x2 UL",
            subtitles = "2× ultra-large 25-pass CNN upscaler · slowest, most detailed",
            scaleFactor = 2,
            directory = "Upscale",
            fileName = "Anime4K_Upscale_CNN_x2_UL.glsl",
            sha256 = "fa7cf0ecc1cca84d8291bbff5a42b60f5816d57b4e97d42bc377235ac8db02e8",
            sizeBytes = 290_257L,
        ),
        anime4k(
            id = "anime4k_upscale_denoise_cnn_x2_m",
            displayName = "Anime4K Upscale + Denoise x2 (M)",
            shortName = "Anime4K Denoise M",
            subtitles = "2× denoise + upscale CNN · compressed 720p/SMB streams",
            scaleFactor = 2,
            directory = "Upscale+Denoise",
            fileName = "Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
            sha256 = "8c72b042e2301fe66a45c3089720459148e2504cd72af16f9c0d5017ff14181e",
            sizeBytes = 37_714L,
        ),
        anime4k(
            id = "anime4k_upscale_denoise_cnn_x2_vl",
            displayName = "Anime4K Upscale + Denoise x2 (VL)",
            shortName = "Anime4K Denoise VL",
            subtitles = "2× very-large denoise + upscale · heavy cleanup for low-bitrate video",
            scaleFactor = 2,
            directory = "Upscale+Denoise",
            fileName = "Anime4K_Upscale_Denoise_CNN_x2_VL.glsl",
            sha256 = "359c48fe5a317fbc6b706ce368401eef496e84ed98abac7a43efebca2b65d79b",
            sizeBytes = 146_811L,
        ),
        anime4k(
            id = "anime4k_restore_cnn_m",
            displayName = "Anime4K Restore CNN (M)",
            shortName = "Anime4K Restore M",
            subtitles = "1× neural blur & compression restoration",
            scaleFactor = 1,
            directory = "Restore",
            fileName = "Anime4K_Restore_CNN_M.glsl",
            sha256 = "67ea3ed26539e8de3b7d307688535d2ff17e8d147e11dda0247da7770dbecf41",
            sizeBytes = 35_916L,
        ),
        anime4k(
            id = "anime4k_restore_cnn_vl",
            displayName = "Anime4K Restore CNN (VL)",
            shortName = "Anime4K Restore VL",
            subtitles = "1× very-large neural restoration · sharpened lines & less ringing",
            scaleFactor = 1,
            directory = "Restore",
            fileName = "Anime4K_Restore_CNN_VL.glsl",
            sha256 = "35036722733305cd4d4e57660b883bbe2569ba2914033c254327107d7b77e35e",
            sizeBytes = 144_075L,
        ),
        anime4k(
            id = "anime4k_restore_cnn_soft_vl",
            displayName = "Anime4K Restore CNN Soft (VL)",
            shortName = "Anime4K Restore Soft",
            subtitles = "1× very-large soft restoration · natural edges, less harsh detail",
            scaleFactor = 1,
            directory = "Restore",
            fileName = "Anime4K_Restore_CNN_Soft_VL.glsl",
            sha256 = "094334b0e20c1a201fe4941c7c68de72451e5aee9efb5524d7fb82b12dca64b9",
            sizeBytes = 144_204L,
        ),
    )

    fun findById(id: String?): AiModelSpec? = models.firstOrNull { it.id == id }
}

data class AiModelStatus(
    val spec: AiModelSpec,
    val installState: AiModelInstallState = AiModelInstallState.NOT_INSTALLED,
    val downloadProgress: Float = 0f,
    val localFilePath: String? = null,
    val errorMessage: String? = null,
) {
    val isInstalled: Boolean get() = installState == AiModelInstallState.INSTALLED
}

data class AiEnhancementUiState(
    val models: List<AiModelStatus> = AiModelCatalog.models.map { AiModelStatus(it) },
    val activeModelId: String? = null,
    val strengthPercent: Int = 80,
    val isProcessingActive: Boolean = false,
    val statusBadge: String = "AI · OFF",
    val errorMessage: String? = null,
) {
    val installedModels: List<AiModelStatus>
        get() = models.filter { it.isInstalled }

    val activeModel: AiModelSpec?
        get() = activeModelId?.let { id ->
            models.firstOrNull { it.spec.id == id && it.isInstalled }?.spec
        }
}
