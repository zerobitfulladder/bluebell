package dev.bluebell

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asComposeRenderEffect
import kotlin.random.Random

const val SPAWN_MS = 220

/** The panel spawn, from indigokit's phone app: bands snap in out of
 *  order, each torn sideways with a colour split that settles as it locks. */
private const val SCAN_LOCK = """
uniform shader src;
uniform float2 res;
uniform float t;
uniform float appear;
uniform float rows;
uniform float tear;
uniform float split;
uniform float3 spark;
uniform float seed;

float h1(float x) { return fract(sin(x * 12.9898) * 43758.5453123); }

half4 main(float2 xy) {
    float2 uv = xy / res;
    half4 col = src.eval(xy);
    if (appear < 0.999) {
        float row = floor(uv.y * rows);
        float thr = h1(row * 1.93 + 0.5 + seed);
        float lock = smoothstep(thr, thr + 0.18, appear);
        float unl = 1.0 - lock;
        float j = (h1(row + floor(t * 28.0)) - 0.5) * unl;
        float2 tuv = uv + float2(j * tear, 0.0);
        float sp = split * unl;
        half4 ts = src.eval(tuv * res);
        half4 sr = src.eval((tuv + float2(sp, 0.0)) * res);
        half4 sb = src.eval((tuv - float2(sp, 0.0)) * res);
        half3 tc = half3(sr.r, ts.g, sb.b);
        col = half4(mix(tc, col.rgb, half(lock)), mix(ts.a, col.a, half(lock)));
        float front = smoothstep(0.05, 0.0, abs(appear - thr)) * unl;
        col.rgb += half3(spark) * half(front * 0.8) * col.a;
        col *= half(smoothstep(0.0, 0.12, appear));
    }
    col.rgb = min(col.rgb, half3(col.a));
    return col;
}
"""

@RequiresApi(33)
class ScanLock private constructor() {
    private val shader = RuntimeShader(SCAN_LOCK)
    private val seed = Random.nextFloat() * 97f

    fun effect(size: Size, density: Float, appear: Float): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("res", size.width, size.height)
        shader.setFloatUniform("t", appear * SPAWN_MS / 1000f)
        shader.setFloatUniform("appear", appear)
        shader.setFloatUniform("rows", size.height / (36f * density))
        shader.setFloatUniform("tear", 2f * 29f * density / size.width)
        shader.setFloatUniform("split", 17f * density / size.width)
        shader.setFloatUniform("spark", 0.035f, 0.33f, 0.35f)
        shader.setFloatUniform("seed", seed)
        return RenderEffect.createRuntimeShaderEffect(shader, "src").asComposeRenderEffect()
    }

    companion object {
        /** Null if the phone's graphics refuse the shader. */
        fun create(): ScanLock? = try {
            ScanLock()
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
