"""Original, text-free artwork for the desktop draw. Cached images are read-only."""
from __future__ import annotations

import math
from functools import lru_cache
from random import Random

from PIL import Image, ImageColor, ImageDraw, ImageOps


# Number of stars, night sky, aura, deep and bright crystal facets, pearl.
_PALETTES = {
    "sealed": (0, "#120e39", "#593ab2", "#6433ce", "#c7a4ff", "#ffe9bb"),
    "n": (1, "#101c38", "#335281", "#435c98", "#a2d2ff", "#e6f5ff"),
    "r": (2, "#052438", "#0f697c", "#008b97", "#54f3dd", "#ccfffa"),
    "sr": (3, "#270f43", "#8f317e", "#be268f", "#ff82c7", "#ffe8f7"),
    "ur": (4, "#321633", "#a14929", "#bd5312", "#ffb82d", "#fff7ae"),
    "limited": (5, "#1e0e50", "#9a3bd4", "#e338a7", "#ff94d3", "#fff2af"),
}
_RAINBOW = ["#ff8ec5", "#ffce77", "#fff6bc", "#84ffd5", "#84dbff", "#b39aff", "#ffaeed"]


def _gradient(size, colors, horizontal=False):
    strip = Image.new("RGB", (len(colors), 1))
    strip.putdata([ImageColor.getrgb(color) for color in colors])
    if not horizontal:
        strip = strip.transpose(Image.Transpose.TRANSPOSE)
    return strip.resize(size, Image.Resampling.BILINEAR)


_SOFT = Image.radial_gradient("L").point(
    [round(255 * max(0, 1 - i / 180) ** 2) for i in range(256)])


def _glow(image, x, y, rx, ry, color):
    image.paste(color, (x-rx, y-ry, x+rx, y+ry), _SOFT.resize((2*rx, 2*ry)))


def _spark(draw, x, y, r, color):
    draw.polygon([(x + r*u, y + r*v) for u, v in (
        (0, -1), (.22, -.21), (.80, 0), (.22, .21),
        (0, 1), (-.22, .21), (-.80, 0), (-.22, -.21))], fill=color)


def _sky(draw, size, count):
    # Never consume randomness from the draw itself.
    rng = Random(73)
    for _ in range(count):
        x, y = rng.randrange(size[0]), rng.randrange(size[1])
        r = rng.choice((.65, .8, 1.2, 1.7))
        draw.ellipse((x-r, y-r, x+r, y+r), fill=(230, 222, 255, rng.randrange(45, 186)))


def _medallion(rank):
    """Mask for the engraved metal. Coordinates are in a 448 × 704 design space."""
    mask = Image.new("L", (448, 704))
    draw = ImageDraw.Draw(mask)
    draw.rounded_rectangle((1, 1, 446, 702), 29, outline=255, width=7)
    draw.rounded_rectangle((16, 16, 431, 687), 19, outline=200, width=2)
    draw.rounded_rectangle((24, 24, 423, 679), 16, outline=110, width=1)
    for x, sx in ((18, 1), (430, -1)):
        for y, sy in ((18, 1), (686, -1)):
            points = [(x+sx*u, y+sy*v) for u, v in (
                (0, 116), (10, 74), (10, 49), (49, 10), (74, 10), (116, 0))]
            draw.line(points, fill=220, width=3)
            _spark(draw, x+sx*28, y+sy*28, 19, 255)
            _spark(draw, x+sx*18, y+sy*87, 9, 225)
    for radius, width, opacity in ((155, 2, 125), (143, 4, 228), (133, 1, 180)):
        draw.ellipse((224-radius, 352-radius, 224+radius, 352+radius),
                     outline=opacity, width=width)
    for i in range(72):
        angle = math.tau * i / 72
        outer = 187 if i % 6 == 0 else 171 if i % 3 == 0 else 161
        draw.line([(224 + math.cos(angle)*r, 352 + math.sin(angle)*r)
                   for r in (150, outer)], fill=200, width=3 if i % 3 == 0 else 1)
    for y, sign in ((20, 1), (684, -1)):
        draw.line((224, y, 224, y + sign*63), fill=220, width=2)
        _spark(draw, 224, y + sign*57, 15, 255)
        for side in (-1, 1):
            draw.line([(224+side*x, y+sign*v) for x, v in (
                (179, 64), (148, 133), (88, 158), (67, 169))], fill=156, width=2)
            _spark(draw, 224 + side*148, y + sign*133, 12, 255)
            draw.line((224+side*52, y, 224+side*52, y+sign*37), fill=155, width=2)
            _spark(draw, 224+side*52, y + sign*37, 7, 225)
    # A crescent and a tiny companion star above the seal.
    draw.ellipse((197, 97, 251, 151), fill=255)
    draw.ellipse((211, 87, 258, 135), fill=0)
    _spark(draw, 239, 113, 14, 255)
    for i in range(max(1, rank)):
        offset = i - (max(1, rank)-1)/2
        _spark(draw, 224+offset*43, 577-3*offset**2, 21 if rank else 31, 255)
    # An oblique orbit, with the jewel covering the crossing in front.
    draw.line([(224 + 183*math.cos(t) + 17*math.sin(t),
                352 - 70*math.cos(t) + 44*math.sin(t))
               for t in (math.tau * i / 128 for i in range(129))], fill=225, width=3)
    return mask


def _crystal(draw, rank, dark, bright, pearl):
    """Cut glass heart with a white star at its core."""
    # Facet vertices run clockwise from the cleft.
    outline = [(224, 284), (260, 258), (302, 265), (331, 302), (323, 349),
               (224, 456), (125, 349), (117, 302), (146, 265), (188, 258)]
    inner = [(224, 310), (278, 294), (299, 325), (282, 353),
             (224, 414), (166, 353), (149, 325), (170, 294)]
    edge = [(224+(x-224)*1.065, 350+(y-350)*1.065) for x, y in outline]
    draw.polygon(edge, fill=pearl)
    facets = [bright, "#fffaff", bright, dark, bright, dark, bright, pearl, "#ffffff", bright]
    if rank == 5:
        facets = ["#ff94c6", "#ffffce", "#ffcc6a", "#47d7f9", "#6864ec", "#a248fb",
                  "#4cb7ff", "#abfffd", "#fffec4", "#ff9dd8"]
    for i, color in enumerate(facets):
        draw.polygon([outline[i], outline[(i+1) % 10], (224, 347)], fill=color)
    for i in range(8):
        draw.polygon([inner[i], inner[(i+1) % 8], (224, 347)],
                     fill=[bright, dark, pearl, bright, dark, bright, dark, pearl][i])
    draw.line(inner + inner[:1], fill=(255, 255, 255, 140), width=2)
    _spark(draw, 224, 347, 53, "#ffffff")
    _spark(draw, 169, 285, 22, "#ffffff")
    _spark(draw, 299, 329, 13, "#ffffff")


@lru_cache(maxsize=16)
def card_back(width: int, height: int, tier: str = "sealed") -> Image.Image:
    """Return a rounded card with transparent corners, never disclosing an unopened tier."""
    rank, night, aura, dark, bright, pearl = _PALETTES.get(tier, _PALETTES["sealed"])
    image = _gradient((448, 704), [night, aura, night, night, aura, night])
    _glow(image, 224, 345, 284, 295, bright)
    if rank == 5:
        _glow(image, 0, 154, 307, 330, "#34dfff")
        _glow(image, 444, 566, 304, 311, "#ff77b8")
    draw = ImageDraw.Draw(image, "RGBA")
    _sky(draw, image.size, 245)
    for y in (-248, 952):
        for r in range(389, 421, 8):
            draw.ellipse((224-r, y-r, 224+r, y+r), outline=(234, 219, 255, 61), width=2)
    colors = _RAINBOW if rank == 5 else [bright, pearl, bright, "#fffefc", bright, pearl]
    image.paste(_gradient(image.size, colors, horizontal=rank == 5), mask=_medallion(rank))
    if rank >= 3:
        # Overlapping pearlescent feathers tucked under the heart's gold rim.
        for sign in (-1, 1):
            for i in range(rank-1):
                x, y = 184 - i*13, 249 + i*46
                root = 345 + i*17
                color = _RAINBOW[i+2] if rank == 5 else pearl
                feather = [(55, root), (x-53, y+43-i*9), (x, y),
                           (x-7, y+23), (x-25, y+44-i*3), (x-45, y+57-i*5),
                           (71, root+21), (41, root+16)]
                draw.polygon([(224 + sign*u, v) for u, v in feather], fill=color, outline=night, width=2)
                draw.polygon([(224 + sign*u, v) for u, v in (
                    (64, root+12), (x-12, y+17), (x-38, y+40-i*3))], fill=bright)
    _crystal(draw, rank, dark, bright, pearl)
    for x, y, r in [(81, 227, 22), (346, 206, 13), (94, 493, 12),
                    (360, 454, 24), (119, 558, 10), (342, 541, 11)]:
        _spark(draw, x, y, r, "#ffffff")
    mask = Image.new("L", image.size)
    ImageDraw.Draw(mask).rounded_rectangle((1, 1, 446, 702), 29, fill=255)
    image.putalpha(mask)
    return image.resize((width, height), Image.Resampling.LANCZOS)


@lru_cache(maxsize=3)
def star_stage(width: int, height: int) -> Image.Image:
    """Quiet central area, theatrical lighting at the edges and a luminous floor."""
    image = _gradient((1410, 690), ["#100e25", "#1b1640", "#2e2064", "#100e25"])
    _glow(image, 705, 451, 610, 451, "#7051c8")
    _glow(image, 705, 546, 493, 118, "#917ae8")
    _glow(image, 79, 0, 433, 348, "#4844a5")
    _glow(image, 1331, 0, 433, 348, "#79317e")
    lights = ((1, 92, (115, 188, 255)), (-1, 1318, (245, 120, 200)))
    beams = image.copy()
    draw = ImageDraw.Draw(beams, "RGBA")
    for side, x, tint in lights:
        for slope in (.12, .32, .65):
            for i in range(1, 6):
                draw.polygon([(x, -10), (x+side*(slope*560-19*i), 560),
                              (x+side*(slope*560+19*i), 560)], fill=tint+(4,))
    fade = Image.new("L", (1, 8))
    fade.putdata([255, 255, 234, 193, 130, 39, 0, 0])
    image.paste(beams, mask=fade.resize(image.size))
    draw = ImageDraw.Draw(image, "RGBA")
    for side, x, tint in lights:
        for r in range(4):
            draw.ellipse((x-332, -284, x+332, 118+r*9), outline=tint+(87,), width=1)
        for dx, y in ((-43, 264), (52, 204), (121, 102), (211, 138)):
            draw.line((x+side*dx, 0, x+side*dx, y), fill=tint+(113,), width=1)
            _spark(draw, x+side*dx, y-35, 7, tint+(184,))
            _spark(draw, x+side*dx, y, 17, (242, 227, 255, 209))
    _sky(draw, image.size, 510)
    for r, alpha in ((342, 152), (369, 85), (390, 56), (442, 39)):
        draw.ellipse((705-r, 546-r*.159, 705+r, 546+r*.159),
                     outline=(181, 161, 255, alpha), width=2)
    for x, y, r in ((95, 338, 11), (209, 384, 8), (395, 93, 8), (132, 508, 6),
                    (1110, 207, 9), (1296, 421, 13), (1027, 477, 5), (1219, 326, 5)):
        _spark(draw, x, y, r, (244, 226, 255, 192))
    return image.resize((width, height), Image.Resampling.LANCZOS)
