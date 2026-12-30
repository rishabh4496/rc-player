package com.rcplayer.app.player.ai

import android.content.ContextWrapper
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.UnstableApi
import com.rcplayer.app.core.model.AiModelCatalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

@androidx.annotation.OptIn(UnstableApi::class)
class MpvMultiPassGlEffectTest {
    @Test fun failedConfigureReportsRuntimeErrorAndNeverSignalsFirstFrame() {
        val spec = AiModelCatalog.models.first()
        val parsed = MpvShaderParser.parse(
            """
            //!HOOK MAIN
            //!BIND MAIN
            //!SAVE MAIN
            vec4 hook() { return MAIN_tex(MAIN_pos); }
            """.trimIndent(),
        )
        var runtimeError: String? = null
        var firstFrameCalled = false
        val effect = MpvMultiPassGlEffect(
            modelSpec = spec,
            parsedShader = parsed,
            strengthProvider = { 0.8f },
            onRuntimeError = { runtimeError = it },
            splitProvider = { 0f },
            onFirstFrameDrawn = { firstFrameCalled = true },
        )
        val program = effect.toGlShaderProgram(
            context = ContextWrapper(null),
            useHdr = false,
        ) as MpvMultiPassShaderProgram

        assertThrows(VideoFrameProcessingException::class.java) {
            program.configure(640, 360)
        }
        assertNotNull(runtimeError)
        assertFalse(firstFrameCalled)
    }
}
