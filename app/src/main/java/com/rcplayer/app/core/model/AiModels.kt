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

object AiModelCatalog {
    val models: List<AiModelSpec> = listOf(
        AiModelSpec(
            id = "fsrcnnx_x2_fast",
            displayName = "FSRCNNX x2 Fast (8-0-4-1)",
            shortName = "FSRCNNX Fast",
            subtitle = "2× live-action CNN upscaler · 720p→1440p / 1080p→4K",
            repoName = "igv/FSRCNN-TensorFlow",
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
            subtitle = "2× high-capacity CNN upscaler · flagship GPUs",
            repoName = "igv/FSRCNN-TensorFlow",
            license = "LGPL-3.0",
            scaleFactor = 2,
            hookTarget = AiHookTarget.LUMA,
            downloadUrl = "https://github.com/igv/FSRCNN-TensorFlow/releases/download/1.1/FSRCNNX_x2_16-0-4-1.glsl",
            sha256 = "d5a24a271e5d9a3f7f7a053b150c460a44c25b3cf7f770857d57cc3a2e1c9965",
            sizeBytes = 246_868L,
            fileName = "FSRCNNX_x2_16-0-4-1.glsl",
        ),
        AiModelSpec(
            id = "anime4k_upscale_cnn_x2_s",
            displayName = "Anime4K Upscale CNN x2 (S)",
            shortName = "Anime4K x2 S",
            subtitle = "2× ultra-fast CNN upscaler · mid-range GPUs",
            repoName = "bloc97/Anime4K",
            license = "MIT",
            scaleFactor = 2,
            hookTarget = AiHookTarget.MAIN,
            downloadUrl = "https://raw.githubusercontent.com/bloc97/Anime4K/master/glsl/Upscale/Anime4K_Upscale_CNN_x2_S.glsl",
            sha256 = "4c53ec2e287908f7ee7bcb266b0170421626d663576468b7d7dafc62962649a4",
            sizeBytes = 18_638L,
            fileName = "Anime4K_Upscale_CNN_x2_S.glsl",
        ),
        AiModelSpec(
            id = "anime4k_upscale_cnn_x2_m",
            displayName = "Anime4K Upscale CNN x2 (M)",
            shortName = "Anime4K x2 M",
            subtitle = "2× balanced CNN upscaler · crisp edges & detail",
            repoName = "bloc97/Anime4K",
            license = "MIT",
            scaleFactor = 2,
            hookTarget = AiHookTarget.MAIN,
            downloadUrl = "https://raw.githubusercontent.com/bloc97/Anime4K/master/glsl/Upscale/Anime4K_Upscale_CNN_x2_M.glsl",
            sha256 = "716e02098a68f0d648761f2b96b4dd139e1cb09b174bb369fca3aa34328fff7e",
            sizeBytes = 37_685L,
            fileName = "Anime4K_Upscale_CNN_x2_M.glsl",
        ),
        AiModelSpec(
            id = "anime4k_upscale_denoise_cnn_x2_m",
            displayName = "Anime4K Upscale + Denoise x2",
            shortName = "Anime4K Denoise",
            subtitle = "2× denoise + upscale CNN · compressed 720p/SMB streams",
            repoName = "bloc97/Anime4K",
            license = "MIT",
            scaleFactor = 2,
            hookTarget = AiHookTarget.MAIN,
            downloadUrl = "https://raw.githubusercontent.com/bloc97/Anime4K/master/glsl/Upscale+Denoise/Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
            sha256 = "8c72b042e2301fe66a45c3089720459148e2504cd72af16f9c0d5017ff14181e",
            sizeBytes = 37_714L,
            fileName = "Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
        ),
        AiModelSpec(
            id = "anime4k_restore_cnn_m",
            displayName = "Anime4K Restore CNN (M)",
            shortName = "Anime4K Restore",
            subtitle = "1× neural blur & compression restoration",
            repoName = "bloc97/Anime4K",
            license = "MIT",
            scaleFactor = 1,
            hookTarget = AiHookTarget.MAIN,
            downloadUrl = "https://raw.githubusercontent.com/bloc97/Anime4K/master/glsl/Restore/Anime4K_Restore_CNN_M.glsl",
            sha256 = "67ea3ed26539e8de3b7d307688535d2ff17e8d147e11dda0247da7770dbecf41",
            sizeBytes = 35_916L,
            fileName = "Anime4K_Restore_CNN_M.glsl",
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
