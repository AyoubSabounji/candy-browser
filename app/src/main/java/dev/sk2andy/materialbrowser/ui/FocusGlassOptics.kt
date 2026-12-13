package dev.sk2andy.materialbrowser.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.view.View
import androidx.annotation.RequiresApi

/** Rounded lens over the captured backdrop. Rebuilt only when its geometry changes. */
@RequiresApi(33)
internal object FocusGlassOptics {
    private const val SHADER = """
        uniform shader backdrop;
        uniform float2 extent;
        uniform float corner;
        half4 main(float2 p) {
            float2 halfSize = max(extent * 0.5, float2(1.0));
            float2 local = p - halfSize;
            float radius = clamp(corner, 1.0, min(halfSize.x, halfSize.y));
            float2 q = abs(local) - halfSize + radius;
            float distanceToEdge = radius - length(max(q, 0.0)) - min(max(q.x, q.y), 0.0);
            float band = max(4.0, min(22.0, halfSize.y * 0.58));
            float rim = 1.0 - smoothstep(0.0, band, distanceToEdge);
            float2 normal = normalize(sign(local) * max(q, 0.0) + local * 0.0001 + float2(0.0001));
            float bend = min(12.0, halfSize.y * 0.28) * rim * rim;
            float2 samplePoint = clamp(p - normal * bend, float2(0.5), extent - float2(0.5));
            half4 base = backdrop.eval(samplePoint);
            float highlight = rim * rim * max(0.0, dot(normal, normalize(float2(-0.55,-0.83))));
            float shadow = rim * max(0.0, dot(normal, normalize(float2(0.55,0.83))));
            base.rgb = min(half3(base.a), base.rgb * half(1.0 - shadow * 0.12) + half3(highlight * 0.13 * base.a));
            return base;
        }
    """
    fun apply(view: View, width: Int, height: Int, radius: Float) {
        val shader = RuntimeShader(SHADER)
        shader.setFloatUniform("extent", width.toFloat(), height.toFloat())
        shader.setFloatUniform("corner", radius)
        view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "backdrop"))
    }
}
