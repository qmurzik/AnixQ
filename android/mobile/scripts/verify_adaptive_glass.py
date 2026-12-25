"""Exercise the shipped adaptive shader with bright/dark/colour/alpha inputs in Skia."""
import numpy as np
import skia
from pathlib import Path

source_path = Path(__file__).resolve().parents[1] / "src/main/java/ru/qmods/anixq/mobile/ui/liquid/GlassOptics.kt"
SHADER = source_path.read_text(encoding="utf-8").split('private const val AGSL = """', 1)[1].split('"""', 1)[0]

effect = skia.RuntimeEffect.MakeForShader(SHADER)


def material(r, g, b, a, polarity):
    source = skia.Surface(32, 32)
    source.getCanvas().clear(skia.ColorSetARGB(a, r, g, b))
    builder = skia.RuntimeShaderBuilder(effect)
    for k, v in {"bounds": [32.,32.], "radius": 4., "edge": 3., "bend": 2.,
                 "spread": 0., "polarity": float(polarity)}.items():
        builder.setUniform(k, v)
    builder.setChild("scene", source.makeImageSnapshot().makeShader())
    out = skia.Surface(32, 32)
    out.getCanvas().drawPaint(skia.Paint(Shader=builder.makeShader()))
    return out.makeImageSnapshot().toarray(colorType=skia.ColorType.kRGBA_8888_ColorType)[16,16,:].astype(int)


if __name__ == "__main__":
    black, white = [0]*3, [255]*3
    assert np.all(material(*white, 255, -1)[:3] < 165)
    assert np.array_equal(material(*black, 255, -1)[:3], black)
    assert np.all(material(*black, 255, 1)[:3] > 95)
    assert np.array_equal(material(*white, 255, 1)[:3], white)
    rgb = material(250, 140, 25, 255, -1)
    assert rgb[0] > rgb[1] > rgb[2]
    for mode in [-1, 1]:
        for a in [0, 1, 90, 254, 255]:
            assert material(212, 132, 99, a, mode)[3] == a
    print("PASS: adaptive AGSL preserves alpha and hue order, darkens bright scenes for light text, lifts dark scenes for dark text.")
