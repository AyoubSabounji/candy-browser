package dev.sk2andy.materialbrowser.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.view.View
import androidx.annotation.RequiresApi

/** Edge lens displacement over an existing captured backdrop; no continuous frame loop. */
@RequiresApi(33)
internal object FocusGlassOptics {
    private const val SHADER = """
        uniform shader backdrop;
        uniform float2 extent;
        half4 main(float2 p) {
            float2 halfSize = max(extent * 0.5, float2(1.0));
            float2 n = (p - halfSize) / halfSize;
            float edge = smoothstep(0.60, 1.0, max(abs(n.x), abs(n.y)));
            float2 displacement = n * edge * edge * min(6.0, halfSize.y * 0.11);
            float2 point = clamp(p - displacement, float2(0.5), extent - float2(0.5));
            return backdrop.eval(point);
        }
    """
    fun apply(view: View, width: Int, height: Int) {
        val shader = RuntimeShader(SHADER)
        shader.setFloatUniform("extent", width.toFloat(), height.toFloat())
        view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "backdrop"))
    }
}
