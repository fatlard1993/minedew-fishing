#!/usr/bin/env python3
"""Generate Minedew Fishing's mod menu icon: the fight itself.

The mod's own minigame HUD, laid out the way MinigameHud composes it: the
water column (track.png) with the player's bobber bar in it, glowing the
"on fish" green because the fish marker (fish.png) is inside it, and the catch
gauge (gauge.png filled with gauge_fill.png from the bottom) four pixels to its
right. A line in vanilla string's colour drops in from the top to the fish's
mouth, so it reads as a hooked fish. Everything is drawn at 1x in HUD
coordinates and scaled x3 nearest neighbour.

The in-game track is 150px tall, too tall for 128 at x3, so it is shortened to
a 36 row water column: whole rows picked out of the real texture across its
full depth (light at the top, dark at the bottom), with a tick line every 12
rows as the texture has. The gauge fill is shortened the same way.

Pure stdlib PNG reader and writer (zlib + struct) so it runs without Pillow,
the same script generated art approach as the rest of the suite. Deterministic:
re-running produces identical bytes.

Usage: python3 generate_icon.py [path/to/minecraft.jar]
"""

import glob
import os
import struct
import sys
import zipfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "src/main/resources/assets/minedew-fishing/icon.png")

CLEAR = (0, 0, 0, 0)
_JAR = None


def minecraft_version():
    """The version this mod targets, so the icon is cut from the same jar the
    mod is built against rather than whatever happens to be cached."""
    path = os.path.join(HERE, "gradle.properties")
    if not os.path.exists(path):
        return None
    for line in open(path):
        key, sep, value = line.partition("=")
        if sep and key.strip() == "minecraft_version":
            return value.strip()
    return None


def find_jar():
    """Loom caches the remapped Minecraft jars after a build; that is where the
    vanilla art comes from. Override with an argument or $MINECRAFT_JAR."""
    global _JAR
    if _JAR:
        return _JAR
    if len(sys.argv) > 1:
        _JAR = sys.argv[1]
        return _JAR
    if os.environ.get("MINECRAFT_JAR"):
        _JAR = os.environ["MINECRAFT_JAR"]
        return _JAR
    cache = os.path.expanduser("~/.gradle/caches/fabric-loom")
    names = ("minecraft-merged.jar", "minecraft-client.jar")
    found = []
    version = minecraft_version()
    if version:
        for name in names:
            found += glob.glob(os.path.join(cache, version, name))
    if not found:
        for name in names:
            found += glob.glob(os.path.join(cache, "*", name))
    if not found:
        sys.exit("no cached Minecraft jar found: build the mod once, "
                 "or pass a jar path as the first argument")
    _JAR = max(found, key=os.path.getmtime)
    return _JAR


def vanilla(name):
    """Read assets/minecraft/textures/<name> out of the vanilla jar."""
    with zipfile.ZipFile(find_jar()) as jar:
        return decode_png(jar.read("assets/minecraft/textures/" + name))


def decode_png(data):
    """Minimal PNG reader: no interlacing, every colour type and bit depth
    vanilla actually ships. Returns rows of RGBA tuples."""
    pos = 8
    idat = b""
    width = height = depth = ctype = None
    palette = trns = None
    while pos < len(data):
        (length,) = struct.unpack(">I", data[pos:pos + 4])
        tag = data[pos + 4:pos + 8]
        body = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if tag == b"IHDR":
            width, height, depth, ctype, _, _, interlace = struct.unpack(">IIBBBBB", body)
            assert interlace == 0, "interlaced PNG not supported"
        elif tag == b"PLTE":
            palette = body
        elif tag == b"tRNS":
            trns = body
        elif tag == b"IDAT":
            idat += body
        elif tag == b"IEND":
            break

    channels = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[ctype]
    stride = (width * channels * depth + 7) // 8
    step = max(1, (channels * depth) // 8)
    raw = zlib.decompress(idat)
    out = bytearray(stride * height)
    prev = bytearray(stride)
    p = 0
    for y in range(height):
        filt = raw[p]
        p += 1
        line = bytearray(raw[p:p + stride])
        p += stride
        if filt == 1:
            for i in range(step, stride):
                line[i] = (line[i] + line[i - step]) & 0xFF
        elif filt == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif filt == 3:
            for i in range(stride):
                a = line[i - step] if i >= step else 0
                line[i] = (line[i] + ((a + prev[i]) >> 1)) & 0xFF
        elif filt == 4:
            for i in range(stride):
                a = line[i - step] if i >= step else 0
                b = prev[i]
                c = prev[i - step] if i >= step else 0
                pa, pb, pc = abs(b - c), abs(a - c), abs(a + b - 2 * c)
                pr = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[i] = (line[i] + pr) & 0xFF
        out[y * stride:(y + 1) * stride] = line
        prev = line

    pixels = []
    if depth < 8:
        per = 8 // depth
        mask = (1 << depth) - 1
        for y in range(height):
            base = y * stride
            row = []
            for x in range(width):
                i = x * channels
                value = (out[base + i // per] >> (8 - depth * (i % per + 1))) & mask
                if ctype == 3:
                    r, g, b = palette[value * 3:value * 3 + 3]
                    a = trns[value] if trns and value < len(trns) else 255
                    row.append((r, g, b, a))
                else:
                    v = value * 255 // mask
                    row.append((v, v, v, 255))
            pixels.append(row)
        return pixels

    for y in range(height):
        base = y * stride
        row = []
        for x in range(width):
            i = base + x * channels
            if ctype == 6:
                row.append(tuple(out[i:i + 4]))
            elif ctype == 2:
                row.append((out[i], out[i + 1], out[i + 2], 255))
            elif ctype == 4:
                row.append((out[i], out[i], out[i], out[i + 1]))
            elif ctype == 0:
                row.append((out[i], out[i], out[i], 255))
            else:
                r, g, b = palette[out[i] * 3:out[i] * 3 + 3]
                a = trns[out[i]] if trns and out[i] < len(trns) else 255
                row.append((r, g, b, a))
        pixels.append(row)
    return pixels


def write_png(path, pixels):
    """pixels: rows of RGBA tuples."""
    height = len(pixels)
    width = len(pixels[0])
    raw = b"".join(b"\x00" + b"".join(bytes(px) for px in row) for row in pixels)

    def chunk(tag, body):
        c = tag + body
        return struct.pack(">I", len(body)) + c + struct.pack(">I", zlib.crc32(c))

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr)
           + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)
    print("wrote %s (%dx%d)" % (path, width, height))


def scale(pixels, n):
    """Nearest neighbour only: these are pixel textures, never smooth them."""
    return [[px for px in row for _ in range(n)] for row in pixels for _ in range(n)]


GUI = os.path.join(HERE, "src/main/resources/assets/minedew-fishing/textures/gui")

# MinigameHud's own numbers
TRACK_BORDER = 3
GAUGE_GAP = 4
BOBBER_INSET = 1
BOBBER_ON_FISH = (0x59, 0xE8, 0x6A, 0x99)   # BOBBER_COLOR_ON_FISH, #AARRGGBB 9959E86A

SCALE = 3
INNER = 36          # shortened water column, in texture rows
FISH_ROW = 19       # fish marker centre, rows down the column
BOBBER_TOP = 11
BOBBER_H = 15
PROGRESS = 0.72     # catch gauge fill


def mod_texture(name):
    with open(os.path.join(GUI, name + ".png"), "rb") as f:
        return decode_png(f.read())


def over(dst, src):
    """Source-over alpha compositing of one RGBA pixel onto another."""
    sa, da = src[3], dst[3]
    if sa == 255 or da == 0:
        return src if sa else dst
    if sa == 0:
        return dst
    out_a = sa + da * (255 - sa) / 255.0
    rgb = tuple(int(round((s * sa + d * da * (255 - sa) / 255.0) / out_a))
                for s, d in zip(src[:3], dst[:3]))
    return rgb + (int(round(out_a)),)


def blank(w, h):
    return [[CLEAR] * w for _ in range(h)]


def paste(canvas, img, x0, y0):
    for y, row in enumerate(img):
        for x, px in enumerate(row):
            cx, cy = x0 + x, y0 + y
            if px[3] and 0 <= cx < len(canvas[0]) and 0 <= cy < len(canvas):
                canvas[cy][cx] = over(canvas[cy][cx], px)


def short_track(inner):
    """track.png with its 144 row water column cut down to `inner` rows: each
    row is a real row of the texture, sampled across the whole depth so the
    light-to-dark water survives, and the tick lines (every 12th row, starting
    at row 9) are kept on a 12 row rhythm."""
    t = mod_texture("track")
    rows = []
    for i in range(inner):
        r = TRACK_BORDER + (i * 144) // inner
        if i % 12 == 6:
            r = 9 + 12 * round((r - 9) / 12)    # nearest real tick row
        elif (r - 9) % 12 == 0:
            r -= 1                              # a plain water row instead
        rows.append(t[r])
    return t[:TRACK_BORDER] + rows + t[-TRACK_BORDER:]


def short_gauge(inner, progress):
    """gauge.png shortened to an `inner` row slot, filled from the bottom with
    gauge_fill.png's rows picked across its full red-to-green gradient: the
    bottom of the art shows, as MinigameHud's texture-v trick shows it."""
    g = mod_texture("gauge")
    fill = mod_texture("gauge_fill")
    slot = [list(g[2]) for _ in range(inner)]
    filled = round(progress * inner)
    for i in range(inner - filled, inner):
        src = fill[(i * len(fill)) // inner]
        slot[i] = [slot[i][0]] + list(src) + [slot[i][-1]]
    return g[:2] + slot + g[-2:]


def minigame():
    """The HUD at 1x, in MinigameHud's layout."""
    track = short_track(INNER)
    track_w = len(track[0])
    inner_w = track_w - 2 * TRACK_BORDER
    gauge = short_gauge(INNER, PROGRESS)
    hud = blank(track_w + GAUGE_GAP + len(gauge[0]), len(track))
    paste(hud, track, 0, 0)
    bobber_w = inner_w - 2 * BOBBER_INSET
    paste(hud, [[BOBBER_ON_FISH] * bobber_w for _ in range(BOBBER_H)],
          TRACK_BORDER + BOBBER_INSET, TRACK_BORDER + BOBBER_TOP)
    fish = mod_texture("fish")
    fish_x = TRACK_BORDER + (inner_w - len(fish[0])) // 2
    fish_y = TRACK_BORDER + FISH_ROW - len(fish) // 2
    paste(hud, fish, fish_x, fish_y)
    paste(hud, gauge, track_w + GAUGE_GAP, 0)
    return hud, (fish_x, fish_y), fish


def fish_mouth(fish):
    """The fish marker's dark eye/mouth pixel, the leftmost opaque near-black one."""
    best = None
    for y, row in enumerate(fish):
        for x, px in enumerate(row):
            if px[3] and sum(px[:3]) < 120 and (best is None or x < best[0]):
                best = (x, y)
    return best


def string_colour():
    """Vanilla string's body colour, the most common light pixel of item/string.png."""
    counts = {}
    for row in vanilla("item/string.png"):
        for px in row:
            if px[3] and sum(px[:3]) > 450:
                counts[px] = counts.get(px, 0) + 1
    return min(counts, key=lambda px: (-counts[px], sum(px[:3])))


def build_icon():
    hud, (fish_x, fish_y), fish = minigame()
    # the line, in HUD coordinates: from above the frame straight down to the mouth
    line = string_colour()
    mx, my = fish_mouth(fish)
    lx, ly = fish_x + mx, fish_y + my
    for y in range(0, ly):
        hud[y][lx] = line

    icon = blank(128, 128)
    big = scale(hud, SCALE)
    ox = (128 - len(big[0])) // 2
    oy = (128 - len(big)) // 2
    # the line carries on up out of the frame to the icon's top edge
    for y in range(0, oy):
        for dx in range(SCALE):
            icon[y][ox + lx * SCALE + dx] = line
    paste(icon, big, ox, oy)
    return icon


if __name__ == "__main__":
    icon = build_icon()
    assert len(icon) == 128 and len(icon[0]) == 128, "mod menu icons are 128x128"
    write_png(OUT, icon)
