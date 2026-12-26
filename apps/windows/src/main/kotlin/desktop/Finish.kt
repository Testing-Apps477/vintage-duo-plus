package desktop

import androidx.compose.ui.geometry.Rect
import com.khumam.gbaduo.emu.ColorCorrection
import com.khumam.gbaduo.emu.TiltShift
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode

/** Color correction and the tilt-shift blur, on the finished picture as the graphics card draws it. */
object Finish {
    fun wanted(session: Session) = session.color != ColorCorrection.OFF || session.tilt != TiltShift.OFF

    fun draw(canvas: Canvas, session: Session, image: Image, at: Rect, sampling: SamplingMode) {
        val toScreen = Matrix33(at.width / image.width, 0f, at.left, 0f, at.height / image.height, at.top, 0f, 0f, 1f)
        val shader = image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, sampling, toScreen).use { game ->
            RuntimeShaderBuilder(effect).use { builder ->
                builder.child("game", game)
                builder.uniform("top", at.top)
                builder.uniform("height", at.height)
                builder.uniform("mode", session.color.mode)
                // The radius is for a picture 960 pixels tall.
                builder.uniform("radius", session.tilt.maxRadius * at.height / 960f)
                builder.uniform("focus", session.tilt.focus)
                builder.makeShader()
            }
        }
        shader.use { Paint().use { paint -> paint.shader = it; canvas.drawRect(org.jetbrains.skia.Rect.makeLTRB(at.left, at.top, at.right, at.bottom), paint) } }
    }

    /** The phone app's color_correction.glsl and tilt/fragment.glsl, its two blurs as one ring of samples. The GBA's colors are mGBA's gba-color (MPL-2.0). */
    private val effect by lazy {
        RuntimeEffect.makeForShader("""
            uniform shader game;
            uniform float top;
            uniform float height;
            uniform float mode;
            uniform float radius;
            uniform float focus;

            half4 main(float2 at) {
                float away = abs((at.y - top) / height - 0.5) * 2.0;
                float reach = radius * smoothstep(focus, 1.0, away);
                float3 c = game.eval(at).rgb;
                if (reach > 0.5) {
                    float weights = 1.0;
                    for (int i = 1; i < 32; i++) {
                        float u = sqrt(float(i) / 31.0);
                        float turn = float(i) * 2.399963;
                        float weight = exp(-2.5 * u * u);
                        c += game.eval(at + float2(cos(turn), sin(turn)) * reach * u).rgb * weight;
                        weights += weight;
                    }
                    c /= weights;
                }
                if (mode > 1.5) {
                    c = clamp(float3x3(26.0, 0.0, 6.0, 4.0, 24.0, 4.0, 2.0, 8.0, 22.0) / 32.0 * c, 0.0, 1.0);
                } else if (mode > 0.5) {
                    float3 lin = pow(c, float3(2.7)) * 0.99;
                    c = pow(clamp(float3x3(0.84, 0.09, 0.15, 0.18, 0.67, 0.10, 0.00, 0.26, 0.73) * lin, 0.0, 1.0), float3(0.4625));
                }
                return half4(half3(c), 1.0);
            }
        """.trimIndent())
    }
}
