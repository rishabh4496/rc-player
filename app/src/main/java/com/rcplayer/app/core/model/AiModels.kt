package com.rcplayer.app.core.model

enum class AiHookTarget {
    MAIN,
    LUMA,
}

enum class AiModelRuntime {
    GLSL_SHADER,
    NCNN,
}

data class AiModelArtifact(
    val fileName: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
)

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
    val runtime: AiModelRuntime = AiModelRuntime.GLSL_SHADER,
    val additionalArtifacts: List<AiModelArtifact> = emptyList(),
    val ncnnInputBlob: String = "data",
    val ncnnOutputBlob: String = "output",
    val ncnnTilePadding: Int = 12,
    val ncnnOutputCrop: Int = 0,
    val ncnnTileSize: Int = 128,
)

val AiModelSpec.artifacts: List<AiModelArtifact>
    get() = listOf(AiModelArtifact(fileName, downloadUrl, sha256, sizeBytes)) + additionalArtifacts

val AiModelSpec.totalArtifactBytes: Long
    get() = artifacts.sumOf { it.sizeBytes }

/** Shader sources and mobile neural models with pinned URLs and artifact hashes. */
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
            license = "GPL-3.0",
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
            license = "GPL-3.0",
            scaleFactor = 2,
            hookTarget = AiHookTarget.LUMA,
            downloadUrl = "https://github.com/igv/FSRCNN-TensorFlow/releases/download/1.1/FSRCNNX_x2_16-0-4-1.glsl",
            sha256 = "d5a24a271e5d9a3f7f7a053b150c460a44c25b3cf7f770857d57cc3a2e1c9965",
            sizeBytes = 246_868L,
            fileName = "FSRCNNX_x2_16-0-4-1.glsl",
        ),
        AiModelSpec(
            id = "fsrcnn_s_x2_fast",
            displayName = "FSRCNN-s x2 Fast (8-0-2)",
            shortName = "FSRCNN-s Fast",
            subtitle = "2x compact live-action CNN upscaler | 9-pass GPU shader",
            repoName = "igv/FSRCNN-TensorFlow (release 0.2)",
            license = "GPL-3.0",
            scaleFactor = 2,
            hookTarget = AiHookTarget.LUMA,
            downloadUrl = "https://github.com/igv/FSRCNN-TensorFlow/releases/download/0.2/FSRCNN_x2_r2_8-0-2.glsl",
            sha256 = "bf086c1738d0d1d222bb327c0881383b4e4df5e0e719402152925a9aa3f3d213",
            sizeBytes = 58_882L,
            fileName = "FSRCNN_x2_r2_8-0-2.glsl",
        ),
        AiModelSpec(
            id = "nnedi3_nns16_win8x6_x2",
            displayName = "NNEDI3 NNS16 Win8x6 x2",
            shortName = "NNEDI3 NNS16",
            subtitle = "2x neural edge-directed interpolation · four-pass GPU shader",
            repoName = "bjin/mpv-prescalers (b3f0a59)",
            license = "LGPL-3.0",
            scaleFactor = 2,
            hookTarget = AiHookTarget.LUMA,
            downloadUrl = "https://raw.githubusercontent.com/bjin/mpv-prescalers/b3f0a59d68f33b7162051ea5970a5169558f0ea2/nnedi3-nns16-win8x6.hook",
            sha256 = "cf0b9febc11d172b4db97a5159c4dc7d4316f4bca64e028516e951e07f5b9ae8",
            sizeBytes = 48_421L,
            fileName = "nnedi3-nns16-win8x6.hook",
        ),
        AiModelSpec(
            id = "realesr_animevideov3_ncnn_x2",
            displayName = "Real-ESRGAN AnimeVideo-v3 x2 (NCNN)",
            shortName = "AnimeVideo-v3 NCNN",
            subtitle = "Genuine 2× neural frame inference · experimental live SDR path",
            repoName = "xinntao/Real-ESRGAN v0.2.5.0 · NCNN export",
            license = "BSD-3-Clause",
            scaleFactor = 2,
            hookTarget = AiHookTarget.MAIN,
            downloadUrl = "https://raw.githubusercontent.com/ollm/opencomic-ai-models/334cc9806f22110633989fe2e8f341872dfa5477/models/upscale/models/realesr-animevideov3-x2.param",
            sha256 = "b88ff4f00ebf019a7fdac17fdd45a7fd3665d37509efc5baf2e4da2e24420a04",
            sizeBytes = 3_173L,
            fileName = "realesr-animevideov3-x2.param",
            runtime = AiModelRuntime.NCNN,
            additionalArtifacts = listOf(
                AiModelArtifact(
                    fileName = "realesr-animevideov3-x2.bin",
                    downloadUrl = "https://raw.githubusercontent.com/ollm/opencomic-ai-models/334cc9806f22110633989fe2e8f341872dfa5477/models/upscale/models/realesr-animevideov3-x2.bin",
                    sha256 = "548a36f9c3f4ab8da56cd3b13badf23968bee207b396dad14d04b830e5f2ab2d",
                    sizeBytes = 1_247_368L,
                ),
            ),
        ),
        AiModelSpec(
            id = "realcugan_up2x_conservative_ncnn",
            displayName = "Real-CUGAN 2x Conservative (NCNN)",
            shortName = "Real-CUGAN 2x",
            subtitle = "Genuine anime 2× neural upscaler · conservative texture recovery",
            repoName = "nihui/realcugan-ncnn-vulkan (20220728)",
            license = "MIT",
            scaleFactor = 2,
            hookTarget = AiHookTarget.MAIN,
            downloadUrl = "https://raw.githubusercontent.com/nihui/realcugan-ncnn-vulkan/395302c5c70f1bff604c974e92e0a87e45c9f9ee/models/models-se/up2x-conservative.param",
            sha256 = "4b3b5c5710ad1d00503c8243417aa75f13fe497723e8b4952e8b1abfc08f9b84",
            sizeBytes = 4_761L,
            fileName = "up2x-conservative.param",
            runtime = AiModelRuntime.NCNN,
            additionalArtifacts = listOf(
                AiModelArtifact(
                    fileName = "up2x-conservative.bin",
                    downloadUrl = "https://raw.githubusercontent.com/nihui/realcugan-ncnn-vulkan/395302c5c70f1bff604c974e92e0a87e45c9f9ee/models/models-se/up2x-conservative.bin",
                    sha256 = "91c72c136e7ff8556323d4449c5ceeff22d9829bf8463a01137cadb8d59b84a0",
                    sizeBytes = 2_573_648L,
                ),
            ),
            ncnnInputBlob = "in0",
            ncnnOutputBlob = "out0",
            ncnnTilePadding = 18,
            ncnnOutputCrop = 18,
            ncnnTileSize = 256,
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
            id = "anime4k_upscale_denoise_cnn_x2_s",
            displayName = "Anime4K Upscale + Denoise x2 (S)",
            shortName = "Anime4K Denoise S",
            subtitles = "2x light CNN denoiser + upscaler · 5-pass shader",
            scaleFactor = 2,
            directory = "Upscale+Denoise",
            fileName = "Anime4K_Upscale_Denoise_CNN_x2_S.glsl",
            sha256 = "1a45ad3aa20d8368399f2fd46791deed957c2fd0a4afd131cc92516827abab93",
            sizeBytes = 18_667L,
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
            id = "anime4k_restore_cnn_soft_m",
            displayName = "Anime4K Restore CNN Soft (M)",
            shortName = "Anime4K Restore Soft M",
            subtitles = "1x soft restoration · 8-pass shader · 4K falls back to source",
            scaleFactor = 1,
            directory = "Restore",
            fileName = "Anime4K_Restore_CNN_Soft_M.glsl",
            sha256 = "a78a2c76898e08e09e442a9628c64208c26e8e15789649b8755223f009794c02",
            sizeBytes = 36_016L,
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
