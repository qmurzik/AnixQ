#!/usr/bin/env python3
"""Optional desktop smoke test for AnixQ's real AGSL shader geometry.

Install Python-only test prerequisites in an isolated environment:
    python -m pip install skia-python numpy
Then run:
    python scripts/verify_glass_optics.py

No Android app dependency is added. A successful desktop Skia compile and pixel
comparison do not guarantee runtime-shader support or performance on Android.
"""
from pathlib import Path

import numpy as np
import skia

SHADER_PATH = Path(__file__).resolve().parents[1].joinpath(
    "android/mobile/src/main/java/ru/qmods/anixq/mobile/ui/liquid/GlassOptics.kt"
)
SHADER = SHADER_PATH.read_text(encoding="utf-8").split('private const val AGSL = """', 1)[1].split('"""', 1)[0]


def render(phase: int):
    """Return the rasterized production lens over a translated stripe pattern."""
    width, height = 256, 96
    background = skia.Surface(width, height)
    canvas = background.getCanvas()
    canvas.clear(skia.ColorBLACK)
    for x in range(-32, width + 32, 10):
        canvas.drawRect(skia.Rect.MakeXYWH(x + phase, 0, 5, height), skia.Paint(Color=skia.ColorWHITE))
    source = background.makeImageSnapshot()
    shader = source.makeShader(
        skia.TileMode.kClamp, skia.TileMode.kClamp, skia.SamplingOptions(skia.FilterMode.kLinear)
    )

    effect = skia.RuntimeEffect.MakeForShader(SHADER)
    builder = skia.RuntimeShaderBuilder(effect)
    builder.setUniform("bounds", [float(width), float(height)])
    builder.setUniform("radius", 24.0)
    builder.setUniform("edge", 10.0)
    builder.setUniform("bend", 6.6)
    builder.setUniform("spread", 0.0)
    builder.setChild("scene", shader)

    output = skia.Surface(width, height)
    output.getCanvas().drawPaint(skia.Paint(Shader=builder.makeShader()))
    baseline = source.toarray()
    actual = output.makeImageSnapshot().toarray()

    # Interior remains optically neutral. Right edge is away from the directional
    # highlight, so altered stripes there demonstrate refraction, not just shine.
    assert np.array_equal(baseline[24:-24, 24:-24], actual[24:-24, 24:-24]), "lens moved center pixels"
    edge = actual[30:66, -8:, 1]
    reference = baseline[30:66, -8:, 1]
    assert (np.abs(edge.astype(float) - reference) > 30).sum() > 25, "no optical distortion on edge"
    return actual


if __name__ == "__main__":
    assert np.any(render(0) != render(3)), "lens did not change with backdrop"
    print("PASS: AGSL compiles in desktop Skia; center is unchanged, edge refracts, moving input changes output.")
    print("Not an Android SurfaceView, hardware/GPU or on-device integration test.")
