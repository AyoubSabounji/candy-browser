package dev.sk2andy.materialbrowser.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi

/** Original AGSL optical lens; backdrop, refraction, dispersion and lighting are separate from controls. */
@RequiresApi(33)
internal class FocusGlassOptics(width: Int, height: Int, radius: Float, density: Float) {
    companion object {
        private const val SHADER = """
            uniform shader backdrop;
            uniform float2 extent;
            uniform float corner;
            uniform float density;
            uniform float2 sampleMin;
            uniform float2 sampleMax;
            uniform float2 touch;
            uniform float pressed;
            uniform float soften;
            float2 limited(float2 p) { return clamp(p, sampleMin, sampleMax); }
            half4 main(float2 p) {
                float2 halfSize = max(extent * 0.5, float2(1.0));
                float2 local = p - halfSize;
                float r = clamp(corner, 1.0, min(halfSize.x, halfSize.y));
                float2 q = abs(local) - halfSize + r;
                float2 positive = max(q, 0.0);
                float sdf = length(positive) + min(max(q.x, q.y), 0.0) - r;
                float2 side = float2(local.x >= 0.0 ? 1.0 : -1.0, local.y >= 0.0 ? 1.0 : -1.0);
                float2 n = q.x > q.y ? float2(side.x, 0.0) : float2(0.0, side.y);
                if (length(positive) > 0.001) n = side * positive / length(positive);
                float d = max(0.0, -sdf);
                float band = max(1.0, min(16.0 * density, halfSize.y * 0.76));
                float rim = 1.0 - smoothstep(0.0, band, d);
                float profile = rim * rim * (0.65 + 0.35 * rim);
                float bend = min(17.0 * density, halfSize.y * 0.47) * profile;
                float2 ray = p - n * bend;
                float spread = min(1.35 * density, bend * 0.12) * rim;
                half4 c = backdrop.eval(limited(ray));
                if (soften > 0.01) {
                    float s = soften;
                    c = c * 0.44 + (backdrop.eval(limited(ray + float2(s,0.0))) +
                        backdrop.eval(limited(ray - float2(s,0.0))) +
                        backdrop.eval(limited(ray + float2(0.0,s))) +
                        backdrop.eval(limited(ray - float2(0.0,s)))) * 0.14;
                }
                if (spread > 0.05) {
                    half4 red = backdrop.eval(limited(ray - n * spread));
                    half4 blue = backdrop.eval(limited(ray + n * spread));
                    c.r = mix(c.r, red.r, half(rim * 0.72));
                    c.b = mix(c.b, blue.b, half(rim * 0.72));
                }
                float2 l = float2(-0.55,-0.83);
                float2 fromTouch = touch - p;
                float proximity = exp(-length(fromTouch) / max(1.0, halfSize.y * 2.4));
                if (pressed > 0.5 && length(fromTouch) > 0.01) {
                    l = mix(l, normalize(fromTouch), proximity * 0.85);
                    l = l / max(0.01, length(l));
                }
                float directional = max(0.0, dot(n,l));
                float thin = exp(-d / max(1.0, density * 0.8));
                float highlight = thin * (0.04 + 0.32 * pow(directional, 2.5))
                    + rim * rim * directional * (0.055 + pressed * proximity * 0.13);
                float shadow = rim * rim * max(0.0, -dot(n,l)) * 0.10;
                half lum = dot(c.rgb, half3(0.2126,0.7152,0.0722));
                half3 color = mix(half3(lum), c.rgb, half(1.08));
                color = color * half(1.0 - shadow);
                color += (half3(c.a) - color) * half(highlight);
                return half4(clamp(color, half3(0.0), half3(c.a)), c.a);
            }
        """
    }
    val shader = RuntimeShader(SHADER).apply {
        setFloatUniform("extent", width.toFloat(), height.toFloat())
        setFloatUniform("corner", radius)
        setFloatUniform("density", density)
        setFloatUniform("sampleMin", 0.5f, 0.5f)
        setFloatUniform("sampleMax", width - 0.5f, height - 0.5f)
        setFloatUniform("soften", 0f)
        setFloatUniform("touch", 0f, 0f)
        setFloatUniform("pressed", 0f)
    }
    fun setTouch(x: Float, y: Float, pressed: Boolean) {
        shader.setFloatUniform("touch", if (x.isFinite()) x else 0f, if (y.isFinite()) y else 0f)
        shader.setFloatUniform("pressed", if (pressed) 1f else 0f)
    }
    fun renderEffect(): RenderEffect = RenderEffect.createRuntimeShaderEffect(shader, "backdrop")
}
