"""Build Google Play Console graphics from the device screenshots.

Colors come from the app itself (res/values/themes.xml and colors.xml):
  primary #6750A4, primary container #E8DEF8, surface #FEF7FF,
  royal dark #2E1065, royal accent #A78BFA, midnight #0F172A, sky #38BDF8.

Outputs:
  docs/store/graphics/phone/            1080x1920 phone screenshots
  docs/store/graphics/tablet-10in/     2560x1600 10-inch tablet screenshots
  docs/store/graphics/tablet-7in/      1920x1200 7-inch tablet screenshots
  docs/store/graphics/feature-graphic/ four options + preview sheet
  docs/store/graphics/style-options/   design options for the screenshot cards
  fastlane/metadata/android/en-US/images/  Play-ready copies
"""

import math
import os
import shutil

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "docs", "images")
OUT = os.path.join(ROOT, "docs", "store", "graphics")
FASTLANE_IMG = os.path.join(ROOT, "fastlane", "metadata", "android", "en-US", "images")

# --- app palette -------------------------------------------------------------
PRIMARY = (103, 80, 164)        # #6750A4  md_theme_default_primary
PRIMARY_CONTAINER = (232, 222, 248)  # #E8DEF8
SURFACE = (254, 247, 255)       # #FEF7FF
INK = (29, 27, 32)              # #1D1B20
ROYAL_DARK = (46, 16, 101)      # #2E1065  royal_dark
ROYAL_ACCENT = (167, 139, 250)  # #A78BFA  royal_accent
MIDNIGHT = (15, 23, 42)         # #0F172A  midnight_blue
SKY = (56, 189, 248)            # #38BDF8  midnight_accent
LAVENDER = (196, 181, 253)
MUTED = (198, 189, 217)
BODY_INK = (72, 66, 88)

FONT_DIR = os.path.join(os.environ.get("WINDIR", r"C:\Windows"), "Fonts")


def font(name, size):
    for candidate in (name, "segoeui.ttf", "arial.ttf"):
        path = os.path.join(FONT_DIR, candidate)
        if os.path.exists(path):
            try:
                return ImageFont.truetype(path, size)
            except OSError:
                continue
    return ImageFont.load_default()


BOLD = "segoeuib.ttf"
REGULAR = "segoeui.ttf"
LIGHT = "segoeuil.ttf"
WIDTH = "bahnschrift.ttf"


# --- helpers -----------------------------------------------------------------
def vgrad(size, top, bottom):
    w, h = size
    grad = Image.new("RGB", (1, h))
    px = grad.load()
    for y in range(h):
        t = y / max(1, h - 1)
        px[0, y] = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
    return grad.resize((w, h), Image.BILINEAR).convert("RGBA")


def glow(img, center, radius, color, alpha=90, blur=None):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    cx, cy = center
    d.ellipse([cx - radius, cy - radius, cx + radius, cy + radius],
              fill=color + (alpha,))
    layer = layer.filter(ImageFilter.GaussianBlur(blur or radius // 2))
    return Image.alpha_composite(img, layer)


def rounded_mask(size, radius):
    mask = Image.new("L", size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, size[0] - 1, size[1] - 1],
                                           radius=radius, fill=255)
    return mask


def fit_rounded(im, box_w):
    """Resize to box_w and round the corners like a phone screen."""
    scale = box_w / im.width
    im = im.convert("RGBA").resize((box_w, int(round(im.height * scale))), Image.LANCZOS)
    im.putalpha(rounded_mask(im.size, max(6, int(box_w * 0.055))))
    return im


def phone_sprite(shot_path, height, bezel_ratio=0.016, radius_ratio=0.075):
    """Screenshot inside a dark device frame with a soft shadow."""
    shot = Image.open(shot_path)
    target_w = int(round(height * shot.width / shot.height))
    screen = fit_rounded(shot, target_w - 2 * int(target_w * bezel_ratio))
    bezel = int(target_w * bezel_ratio)
    w = screen.width + 2 * bezel
    h = screen.height + 2 * bezel
    frame = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(frame).rounded_rectangle(
        [0, 0, w - 1, h - 1], radius=int(w * radius_ratio), fill=(12, 9, 24, 255))
    frame.paste(screen, (bezel, bezel), screen)

    # outer hairline in the app violet
    ImageDraw.Draw(frame).rounded_rectangle(
        [0, 0, w - 1, h - 1], radius=int(w * radius_ratio),
        outline=(167, 139, 250, 120), width=max(2, w // 220))

    shadow = Image.new("RGBA", (w + 160, h + 160), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        [80, 96, w + 80, h + 120], radius=int(w * radius_ratio), fill=(0, 0, 0, 170))
    shadow = shadow.filter(ImageFilter.GaussianBlur(38))
    return frame, shadow


def paste_phone(canvas, shot_path, height, center_x, top):
    frame, shadow = phone_sprite(shot_path, height)
    x = int(center_x - frame.width / 2)
    canvas.alpha_composite(shadow, (x - 80, int(top) - 80))
    canvas.alpha_composite(frame, (x, int(top)))
    return frame


def text(draw, xy, s, f, fill, anchor="la", spacing=0):
    if spacing == 0:
        draw.text(xy, s, font=f, fill=fill, anchor=anchor)
        return
    total = sum(draw.textlength(ch, font=f) + spacing for ch in s) - spacing
    x = xy[0] - (total / 2 if anchor.startswith("m") else 0)
    for ch in s:
        draw.text((x, xy[1]), ch, font=f, fill=fill, anchor="l" + anchor[1])
        x += draw.textlength(ch, font=f) + spacing


def wrap(draw, s, f, max_w):
    words, lines, line = s.split(), [], ""
    for word in words:
        trial = (line + " " + word).strip()
        if draw.textlength(trial, font=f) <= max_w or not line:
            line = trial
        else:
            lines.append(line)
            line = word
    if line:
        lines.append(line)
    return lines


def pill(draw, center, label, f, fill, ink, pad_x, pad_y, radius):
    tw = draw.textlength(label, font=f)
    w, h = tw + 2 * pad_x, f.size + 2 * pad_y
    x, y = center - w / 2, center - h / 2
    draw.rounded_rectangle([x, y, x + w, y + h], radius=radius, fill=fill)
    draw.text((center, center - 2), label, font=f, fill=ink, anchor="mm")
    return h


def brand_row(draw, x, y, color, bar, size=34):
    draw.text((x, y), "Myusiq", font=font(WIDTH, size), fill=color + (230,), anchor="la")
    draw.rounded_rectangle([x, y + int(size * 1.42), x + int(size * 1.88),
                            y + int(size * 1.42) + max(5, size // 6)],
                           radius=3, fill=bar + (255,))


def kicker_pill(canvas, y, label, fill, ink, outline=None, size=26, pad=(34, 15),
                cx=None, left=None):
    """Kicker pill, blended over the canvas so a translucent fill looks right."""
    layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    f = font(BOLD, size)
    tw = d.textlength(label, font=f)
    h = f.size + 2 * pad[1]
    x = left if left is not None else cx - (tw + 2 * pad[0]) / 2
    d.rounded_rectangle([x, y, x + tw + 2 * pad[0], y + h], radius=h / 2, fill=fill,
                        outline=outline, width=2 if outline else 0)
    d.text((x + tw / 2 + pad[0], y + h / 2 - 2), label, font=f, fill=ink, anchor="mm")
    return Image.alpha_composite(canvas, layer)


# --- phone screenshots -------------------------------------------------------
PHONE_CARDS = [
    ("01_player", "player", "PLAYER", "Everything in one player",
     "Art, lyrics, queue and speed control."),
    ("02_tracks", "tracks", "LIBRARY", "Your whole library",
     "Sort by title, artist or time."),
    ("03_folders", "folders", "FOLDERS", "Only the folders you pick",
     "Skip ringtones and voice notes."),
    ("04_equalizer", "equalizer", "SOUND", "Tune the sound",
     "Presets, bass boost and reverb."),
    ("05_driving", "driving", "DRIVING", "Big buttons for the road",
     "Large art and easy play control."),
    ("06_visualizer", "visualizer", "VISUALIZER", "Watch your music",
     "Live bars while a track plays."),
    ("07_trimmer", "trimmer", "TRIMMER", "Cut your own ringtones",
     "Pick a part of any song."),
    ("08_janitor", "janitor", "CLEAN UP", "Drop the dead files",
     "Find tracks that no longer play."),
]

PHONE_W, PHONE_H = 1080, 1920


def phone_copy(draw, y, title, sub, head_color, sub_color, align="center",
               left=72, width=None):
    """Headline then subline. Returns the y of the line below the last one."""
    head_f = font(BOLD, 62)
    sub_f = font(REGULAR, 34)
    if align == "center":
        anchor, x = "ma", PHONE_W / 2
        width = width or PHONE_W - 180
    else:
        anchor, x = "la", left
        width = width or PHONE_W - 2 * left
    for line in wrap(draw, title, head_f, width):
        draw.text((x, y), line, font=head_f, fill=head_color, anchor=anchor)
        y += 82
    y += 24
    for line in wrap(draw, sub, sub_f, width - (40 if align == "center" else 0)):
        draw.text((x, y), line, font=sub_f, fill=sub_color, anchor=anchor)
        y += 46
    return y


def phone_a(shot, kicker, title, sub):
    """A: deep violet, centered text, framed phone."""
    canvas = vgrad((PHONE_W, PHONE_H), (58, 22, 118), MIDNIGHT)
    canvas = glow(canvas, (120, 120), 520, PRIMARY, 120)
    canvas = glow(canvas, (PHONE_W - 60, PHONE_H - 320), 460, SKY, 55)
    canvas = kicker_pill(canvas, 168, kicker, (103, 80, 164, 110), LAVENDER + (255,),
                         ROYAL_ACCENT + (150,), cx=PHONE_W / 2)
    draw = ImageDraw.Draw(canvas)

    brand_row(draw, 72, 56, PRIMARY_CONTAINER, ROYAL_ACCENT)
    y = phone_copy(draw, 250, title, sub, (255, 255, 255, 255), MUTED + (255,))

    top = max(500, y + 64)
    paste_phone(canvas, os.path.join(SRC, f"screenshot_{shot}.png"),
                height=PHONE_H - top - 56, center_x=PHONE_W / 2, top=top)
    return canvas


def phone_b(shot, kicker, title, sub):
    """B: light surface, ink text, violet accents."""
    canvas = vgrad((PHONE_W, PHONE_H), (255, 253, 255), (233, 223, 249))
    canvas = glow(canvas, (PHONE_W - 70, 110), 430, ROYAL_ACCENT, 60)
    canvas = glow(canvas, (40, PHONE_H - 160), 400, SKY, 25)
    canvas = kicker_pill(canvas, 168, kicker, PRIMARY_CONTAINER + (255,), PRIMARY + (255,),
                         cx=PHONE_W / 2)
    draw = ImageDraw.Draw(canvas)

    brand_row(draw, 72, 56, PRIMARY, PRIMARY)
    y = phone_copy(draw, 250, title, sub, INK + (255,), BODY_INK + (255,))

    top = max(500, y + 64)
    paste_phone(canvas, os.path.join(SRC, f"screenshot_{shot}.png"),
                height=PHONE_H - top - 56, center_x=PHONE_W / 2, top=top)
    return canvas


def phone_c(shot, kicker, title, sub):
    """C: tilted screenshot card over a dark background, text on the left."""
    canvas = vgrad((PHONE_W, PHONE_H), (52, 20, 108), MIDNIGHT)
    canvas = glow(canvas, (PHONE_W - 100, 180), 470, PRIMARY, 125)
    canvas = glow(canvas, (50, PHONE_H - 100), 380, SKY, 45)
    canvas = kicker_pill(canvas, 168, kicker, (103, 80, 164, 110), LAVENDER + (255,),
                         ROYAL_ACCENT + (150,), left=72)
    draw = ImageDraw.Draw(canvas)

    brand_row(draw, 72, 56, PRIMARY_CONTAINER, ROYAL_ACCENT)
    y = phone_copy(draw, 250, title, sub, (255, 255, 255, 255), MUTED + (255,),
                   align="left")

    shot_im = Image.open(os.path.join(SRC, f"screenshot_{shot}.png")).convert("RGBA")
    card_w = 680
    scale = card_w / shot_im.width
    card = shot_im.resize((card_w, int(shot_im.height * scale + 0.5)), Image.LANCZOS)
    card.putalpha(rounded_mask(card.size, 46))
    rot = card.rotate(-5, expand=True, resample=Image.BICUBIC)

    top = int(max(540, y + 80))
    avail = PHONE_H - top
    if rot.height > avail:
        rot = rot.crop((0, 0, rot.width, avail))
    shade = rot.getchannel("A").filter(ImageFilter.GaussianBlur(30))
    shadow = Image.new("RGBA", rot.size, (0, 0, 0, 255))
    shadow.putalpha(shade.point(lambda v: int(v * 0.85)))

    x = min(max(0, int(PHONE_W / 2 - rot.width / 2 + 30)), PHONE_W - rot.width)
    canvas.alpha_composite(shadow, (x, top))
    canvas.alpha_composite(rot, (x, top))
    return canvas


def phone_d(shot, kicker, title, sub):
    """D: solid violet header panel, screenshot bleeding off the bottom."""
    panel_h = 660
    canvas = Image.new("RGBA", (PHONE_W, PHONE_H), MIDNIGHT + (255,))
    panel = vgrad((PHONE_W, panel_h), (88, 46, 158), ROYAL_DARK)
    mask = Image.new("L", (PHONE_W, panel_h), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, -90, PHONE_W - 1, panel_h - 1], radius=72,
                                           fill=255)
    canvas.paste(panel, (0, 0), mask)
    canvas = kicker_pill(canvas, 176, kicker, (232, 222, 248, 235), ROYAL_DARK + (255,),
                         left=72)

    shot_im = Image.open(os.path.join(SRC, f"screenshot_{shot}.png")).convert("RGBA")
    scale = PHONE_W / shot_im.width
    big = shot_im.resize((PHONE_W, int(shot_im.height * scale + 0.5)), Image.LANCZOS)
    view_h = min(PHONE_H - panel_h + 64, big.height)
    view = big.crop((0, 0, PHONE_W, view_h))
    top_mask = Image.new("L", view.size, 0)
    ImageDraw.Draw(top_mask).rounded_rectangle([0, 0, view.width - 1, view.height + 90],
                                               radius=56, fill=255)
    view.putalpha(top_mask)

    draw = ImageDraw.Draw(canvas)
    brand_row(draw, 72, 56, PRIMARY_CONTAINER, ROYAL_ACCENT)
    phone_copy(draw, 254, title, sub, (255, 255, 255, 255), (222, 210, 245, 255),
               align="left")
    canvas.alpha_composite(view, (0, panel_h - 64))
    return canvas


PHONE_STYLES = [
    ("a", "A - Deep violet (current)", phone_a),
    ("b", "B - Light surface", phone_b),
    ("c", "C - Tilted screenshot card", phone_c),
    ("d", "D - Solid color header", phone_d),
]
DEFAULT_PHONE_STYLE = "a"


def phone_card(name, shot, kicker, title, sub, style=DEFAULT_PHONE_STYLE):
    builder = next(b for slug, _, b in PHONE_STYLES if slug == style)
    return builder(shot, kicker, title, sub)


# --- tablet screenshots ------------------------------------------------------
TABLET_CARDS = [
    ("01_player", "player", "PLAYER", "Everything in one player",
     "Plays the music you already own.",
     ["Album art, lyrics and queue", "Sleep timer and speed control",
      "Runs offline, no account"]),
    ("02_tracks", "tracks", "LIBRARY", "Your whole library",
     "Sorted the way you want it.",
     ["Reads your own music folders", "Sort by title, artist or time",
      "Plays MP3, FLAC, AAC and more"]),
    ("03_folders", "folders", "FOLDERS", "Only the folders you pick",
     "You choose what the app reads.",
     ["Add the folders you want", "Skip ringtones and voice notes",
      "Your files never leave the phone"]),
    ("04_equalizer", "equalizer", "SOUND", "Tune the sound",
     "Shape the audio for your ears.",
     ["Presets plus your own curve", "Bass boost and reverb",
      "Settings for each output"]),
]


def tablet_text(canvas, pad, scale, text_w, kicker, title, sub, bullets,
                head_color, sub_color, brand_color, bar_color,
                pill_fill, pill_ink, pill_outline, dot_color, bullet_color):
    px, py = int(42 * scale), int(20 * scale)
    kick_size = int(34 * scale)
    by = int(300 * scale)
    pill_h = font(BOLD, kick_size).size + 2 * py
    canvas = kicker_pill(canvas, by, kicker, pill_fill, pill_ink, pill_outline,
                         size=kick_size, pad=(px, py), left=pad)

    draw = ImageDraw.Draw(canvas)
    brand_row(draw, pad, int(120 * scale), brand_color, bar_color, size=int(44 * scale))
    head_f = font(BOLD, int(104 * scale))
    sub_f = font(REGULAR, int(48 * scale))
    bul_f = font(REGULAR, int(44 * scale))
    y = by + pill_h + int(48 * scale)
    for line in wrap(draw, title, head_f, text_w):
        draw.text((pad, y), line, font=head_f, fill=head_color)
        y += int(132 * scale)
    y += int(28 * scale)
    for line in wrap(draw, sub, sub_f, text_w):
        draw.text((pad, y), line, font=sub_f, fill=sub_color)
        y += int(62 * scale)

    y += int(56 * scale)
    for item in bullets:
        r = int(9 * scale)
        cy = y + int(26 * scale)
        draw.ellipse([pad, cy - r, pad + 2 * r, cy + r], fill=dot_color + (255,))
        draw.text((pad + 2 * r + int(24 * scale), y), item, font=bul_f,
                  fill=bullet_color)
        y += int(62 * scale)
    return canvas


def tablet_a(shot, kicker, title, sub, bullets, size, scale):
    """A: deep violet, text left, framed phone right (current)."""
    w, h = size
    canvas = vgrad(size, (58, 22, 118), MIDNIGHT)
    canvas = glow(canvas, (int(w * 0.18), int(h * 0.1)), int(h * 0.7), PRIMARY, 115)
    canvas = glow(canvas, (int(w * 0.92), int(h * 0.95)), int(h * 0.6), SKY, 50)
    draw = ImageDraw.Draw(canvas)

    canvas = tablet_text(canvas, int(140 * scale), scale, int(w * 0.45), kicker, title,
                         sub, bullets, (255, 255, 255, 255), MUTED + (255,),
                         PRIMARY_CONTAINER, ROYAL_ACCENT, (103, 80, 164, 110),
                         LAVENDER + (255,), ROYAL_ACCENT + (150,), ROYAL_ACCENT,
                         (232, 222, 248, 235))

    paste_phone(canvas, os.path.join(SRC, f"screenshot_{shot}.png"),
                height=h - int(240 * scale), center_x=int(w * 0.735), top=int(120 * scale))
    return canvas


def tablet_b(shot, kicker, title, sub, bullets, size, scale):
    """B: light surface, ink text, violet accents."""
    w, h = size
    canvas = vgrad(size, (255, 253, 255), (231, 221, 248))
    canvas = glow(canvas, (int(w * 0.8), int(h * 0.14)), int(h * 0.6), ROYAL_ACCENT, 55)
    canvas = glow(canvas, (int(w * 0.1), int(h * 0.95)), int(h * 0.5), SKY, 25)
    draw = ImageDraw.Draw(canvas)

    canvas = tablet_text(canvas, int(140 * scale), scale, int(w * 0.45), kicker, title,
                         sub, bullets, INK + (255,), BODY_INK + (255,), PRIMARY, PRIMARY,
                         PRIMARY_CONTAINER + (255,), PRIMARY + (255,), None,
                         PRIMARY, (60, 54, 76, 235))

    paste_phone(canvas, os.path.join(SRC, f"screenshot_{shot}.png"),
                height=h - int(240 * scale), center_x=int(w * 0.735), top=int(120 * scale))
    return canvas


def tablet_c(shot, kicker, title, sub, bullets, size, scale):
    """C: two tone, violet panel on the right holds the phone."""
    w, h = size
    pad = int(140 * scale)
    panel_w = int(w * 0.52)

    canvas = vgrad(size, (250, 247, 255), (237, 229, 250))
    canvas = glow(canvas, (int(w * 0.05), int(h * 0.9)), int(h * 0.5), SKY, 25)

    panel = vgrad((panel_w, h), (92, 50, 162), (38, 13, 84))
    mask = Image.new("L", (panel_w, h), 0)
    md = ImageDraw.Draw(mask)
    r = int(72 * scale)
    md.rounded_rectangle([0, 0, panel_w - 1, h - 1], radius=r, fill=255)
    md.rectangle([panel_w - r, 0, panel_w - 1, h - 1], fill=255)
    canvas.paste(panel, (w - panel_w, 0), mask)

    draw = ImageDraw.Draw(canvas)
    canvas = tablet_text(canvas, pad, scale, w - panel_w - pad - int(60 * scale), kicker,
                         title, sub, bullets, INK + (255,), BODY_INK + (255,), PRIMARY,
                         PRIMARY, PRIMARY_CONTAINER + (255,), PRIMARY + (255,), None,
                         PRIMARY, (60, 54, 76, 235))

    paste_phone(canvas, os.path.join(SRC, f"screenshot_{shot}.png"),
                height=h - int(240 * scale), center_x=w - panel_w // 2,
                top=int(120 * scale))
    return canvas


TABLET_STYLES = [
    ("a", "A - Deep violet (current)", tablet_a),
    ("b", "B - Light surface", tablet_b),
    ("c", "C - Two tone panel", tablet_c),
]
DEFAULT_TABLET_STYLE = "a"

# shipped cards alternate down each list: A, B, A, B ...
SHIP_PHONE_STYLES = ["a", "b"]
SHIP_TABLET_STYLES = ["a", "b"]


def tablet_card(name, shot, kicker, title, sub, bullets, size, scale,
                style=DEFAULT_TABLET_STYLE):
    builder = next(b for slug, _, b in TABLET_STYLES if slug == style)
    return builder(shot, kicker, title, sub, bullets, size, scale)


# --- feature graphic (1024x500) ---------------------------------------------
FG_W, FG_H = 1024, 500


def fg_background(accent_side="left"):
    canvas = vgrad((FG_W, FG_H), (64, 26, 128), (16, 12, 36))
    canvas = glow(canvas, (150 if accent_side == "left" else 880, 120), 320, PRIMARY, 130)
    canvas = glow(canvas, (FG_W - 120, FG_H + 40), 260, SKY, 60)
    return canvas


def eq_bars(draw, x, y, height, bars, bar_w, gap, colors):
    for i, frac in enumerate(bars):
        bh = int(height * frac)
        bx = x + i * (bar_w + gap)
        draw.rounded_rectangle([bx, y + height - bh, bx + bar_w, y + height],
                               radius=bar_w // 2, fill=colors[i % len(colors)] + (255,))


def fg_option_a():
    """Wordmark and one line. Quiet and safe."""
    canvas = fg_background("left")
    draw = ImageDraw.Draw(canvas)

    draw.text((80, 126), "Myusiq", font=font(WIDTH, 108), fill=LAVENDER + (255,))
    draw.text((82, 274), "Your music files. Your way.", font=font(REGULAR, 40),
              fill=(232, 222, 248, 235))
    words = ["Offline", "No ads", "Studio EQ"]
    x = 82
    f = font(BOLD, 26)
    for i, word in enumerate(words):
        tw = draw.textlength(word, font=f)
        draw.text((x, 352), word, font=f, fill=(232, 222, 248, 175))
        x += tw
        if i < len(words) - 1:
            draw.ellipse([x + 16, 363, x + 24, 371], fill=ROYAL_ACCENT + (255,))
            x += 40
    eq_bars(draw, FG_W - 300, 120, 260, [0.3, 0.62, 0.9, 0.5, 0.78, 0.36], 16, 14,
            [ROYAL_ACCENT, SKY, PRIMARY_CONTAINER])
    return canvas


def fg_option_b():
    """Two tilted phones with the library and player screens."""
    canvas = fg_background("left")
    draw = ImageDraw.Draw(canvas)

    for shot, angle, x, top, hgt, alpha in (
        ("tracks", -8, 505, 74, 470, 200),
        ("player", 5, 690, 34, 500, 255),
    ):
        frame, _ = phone_sprite(os.path.join(SRC, f"screenshot_{shot}.png"), hgt)
        frame = frame.rotate(angle, expand=True, resample=Image.BICUBIC)
        if alpha < 255:
            a = frame.getchannel("A").point(lambda v: int(v * alpha / 255))
            frame.putalpha(a)
        canvas.alpha_composite(frame, (min(x, FG_W - frame.width - 18), top))

    draw.text((72, 132), "Myusiq", font=font(WIDTH, 96), fill=LAVENDER + (255,))
    draw.text((74, 248), "Offline music player", font=font(REGULAR, 38),
              fill=(232, 222, 248, 235))
    draw.text((74, 300), "for Android", font=font(REGULAR, 38),
              fill=(232, 222, 248, 235))
    return canvas


def fg_option_c():
    """Centered wordmark over a wide equalizer band."""
    canvas = vgrad((FG_W, FG_H), (74, 34, 146), (20, 14, 40))
    canvas = glow(canvas, (FG_W // 2, 120), 340, PRIMARY, 120)
    canvas = glow(canvas, (90, FG_H - 40), 220, ROYAL_ACCENT, 70)
    draw = ImageDraw.Draw(canvas)

    bars = [0.22, 0.48, 0.72, 0.36, 0.9, 0.55, 0.3, 0.66, 1.0, 0.42, 0.78,
            0.28, 0.58, 0.86, 0.34, 0.6, 0.76, 0.44, 0.94, 0.38]
    bar_w, gap, n = 18, 16, len(bars)
    total = n * bar_w + (n - 1) * gap
    eq_bars(draw, (FG_W - total) // 2, 350, 110, bars, bar_w, gap,
            [ROYAL_ACCENT, SKY, PRIMARY_CONTAINER])

    draw.text((FG_W / 2, 168), "Myusiq", font=font(WIDTH, 120),
              fill=(255, 255, 255, 255), anchor="mm")
    draw.text((FG_W / 2, 268), "Your files. Your sound. No ads.", font=font(REGULAR, 36),
              fill=(232, 222, 248, 240), anchor="mm")
    return canvas


def fg_option_d():
    """Screenshot strip on the right, claim on the left."""
    canvas = fg_background("right")
    draw = ImageDraw.Draw(canvas)

    for shot, x, hgt in (("equalizer", 600, 420), ("tracks", 776, 460)):
        frame, _ = phone_sprite(os.path.join(SRC, f"screenshot_{shot}.png"), hgt)
        canvas.alpha_composite(frame, (min(x, FG_W - frame.width - 18),
                                       FG_H - frame.height + 60))

    draw.text((64, 150), "Myusiq", font=font(WIDTH, 92), fill=LAVENDER + (255,))
    draw.text((66, 258), "Offline music player", font=font(REGULAR, 34),
              fill=(232, 222, 248, 235))
    draw.text((66, 300), "with a real equalizer", font=font(REGULAR, 34),
              fill=(232, 222, 248, 235))
    return canvas


def fg_phone(canvas, shot, height, center_x, top):
    """Phone in its dark frame with a shadow that stays inside the canvas."""
    frame, _ = phone_sprite(os.path.join(SRC, f"screenshot_{shot}.png"), height)
    x = int(center_x - frame.width / 2)

    mask = Image.new("L", canvas.size, 0)
    mask.paste(frame.getchannel("A").point(lambda v: int(v * 0.45)), (x + 6, top + 14))
    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    shadow.putalpha(mask.filter(ImageFilter.GaussianBlur(18)))
    canvas.alpha_composite(shadow)
    canvas.alpha_composite(frame, (x, top))
    return frame


def fg_light():
    """Light feature graphic: the look of the light screenshot cards."""
    canvas = vgrad((FG_W, FG_H), (255, 253, 255), (231, 221, 248))
    canvas = glow(canvas, (FG_W - 20, 30), 320, ROYAL_ACCENT, 60)
    canvas = glow(canvas, (10, FG_H), 240, SKY, 32)

    # soft white stage behind the phone, for depth
    stage = Image.new("RGBA", (FG_W, FG_H), (0, 0, 0, 0))
    sd = ImageDraw.Draw(stage)
    box = [744, 22, 1010, 478]
    sd.rounded_rectangle(box, radius=44, fill=(255, 255, 255, 130))
    sd.rounded_rectangle(box, radius=44, outline=ROYAL_ACCENT + (80,), width=2)
    canvas = Image.alpha_composite(canvas, stage)

    # phone on the right, dark frame like the light cards
    fg_phone(canvas, "player", height=406, center_x=877, top=48)

    draw = ImageDraw.Draw(canvas)
    draw.text((68, 128), "Myusiq", font=font(WIDTH, 88), fill=PRIMARY + (255,))
    draw.rounded_rectangle([70, 248, 70 + 96, 256], radius=4, fill=PRIMARY + (255,))
    draw.ellipse([70 + 104, 248, 70 + 112, 256], fill=SKY + (255,))
    draw.text((70, 282), "Your music. Your way.", font=font(REGULAR, 34),
              fill=BODY_INK + (255,))

    chips = ["Offline", "No ads", "Studio EQ"]
    chip_f = font(BOLD, 22)
    x = 70
    for label in chips:
        canvas = kicker_pill(canvas, 344, label, PRIMARY_CONTAINER + (255,),
                             PRIMARY + (255,), size=22, pad=(18, 11), left=x)
        x += int(draw.textlength(label, font=chip_f)) + 36 + 12
    return canvas


FEATURE_OPTIONS = [
    ("option-a-wordmark", "Wordmark and one line", fg_option_a),
    ("option-b-two-phones", "Two tilted phones", fg_option_b),
    ("option-c-wordmark-eq", "Big wordmark over an equalizer", fg_option_c),
    ("option-d-screenshot-strip", "Screenshot strip", fg_option_d),
    ("feature-graphic-light", "Light, same look as the light cards (shipped)", fg_light),
]


def preview_sheet(images):
    """Stack the options with a label bar under each for quick comparing."""
    pad, label_h = 28, 60
    width = FG_W + pad * 2
    height = pad + len(images) * (FG_H + label_h + pad)
    sheet = Image.new("RGBA", (width, height), (24, 20, 34, 255))
    draw = ImageDraw.Draw(sheet)
    f = font(BOLD, 26)
    y = pad
    for label, im in images:
        sheet.alpha_composite(im, (pad, y))
        draw.rounded_rectangle([pad, y + FG_H + 12, pad + FG_W, y + FG_H + 12 + 40],
                               radius=8, fill=(46, 16, 101, 255))
        draw.text((pad + 16, y + FG_H + 32), label, font=f, fill=(232, 222, 248, 255),
                  anchor="lm")
        y += FG_H + label_h + pad
    return sheet


def option_sheet(items, cols, cell_w, label_h=54, pad=26):
    """Small copies in a grid, each with a label bar under it."""
    thumbs = []
    for label, im in items:
        th = int(round(cell_w * im.height / im.width))
        thumbs.append((label, im.resize((cell_w, th), Image.LANCZOS)))

    rows = math.ceil(len(thumbs) / cols)
    cell_h = thumbs[0][1].height
    width = pad + cols * (cell_w + pad)
    height = pad + rows * (cell_h + label_h + pad)
    sheet = Image.new("RGBA", (width, height), (246, 243, 250, 255))
    draw = ImageDraw.Draw(sheet)
    f = font(BOLD, 24)
    for i, (label, im) in enumerate(thumbs):
        cx = pad + (i % cols) * (cell_w + pad)
        cy = pad + (i // cols) * (cell_h + label_h + pad)
        sheet.alpha_composite(im, (cx, cy))
        draw.rounded_rectangle([cx, cy + cell_h + 10, cx + cell_w, cy + cell_h + 48],
                               radius=8, fill=(46, 16, 101, 255))
        draw.text((cx + 14, cy + cell_h + 29), label, font=f, fill=(232, 222, 248, 255),
                  anchor="lm")
    return sheet


# --- main --------------------------------------------------------------------
def save(im, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    im.convert("RGB").save(path, "PNG", optimize=True)
    print("wrote", os.path.relpath(path, ROOT))


def main():
    for folder in ("phone", "tablet-10in", "tablet-7in", "feature-graphic",
                   "style-options"):
        os.makedirs(os.path.join(OUT, folder), exist_ok=True)

    opt_dir = os.path.join(OUT, "style-options")

    # design options, shown on the first card
    first = PHONE_CARDS[0]
    phone_opts = []
    for slug, label, builder in PHONE_STYLES:
        card = builder(first[1], first[2], first[3], first[4])
        save(card, os.path.join(opt_dir, f"phone-option-{slug}.png"))
        phone_opts.append((label, card))
    save(option_sheet(phone_opts, 2, 520), os.path.join(opt_dir, "phone-options.png"))

    tab_first = TABLET_CARDS[0]
    tab_opts = []
    for slug, label, builder in TABLET_STYLES:
        card = builder(tab_first[1], tab_first[2], tab_first[3], tab_first[4],
                       tab_first[5], (2560, 1600), 1.0)
        save(card, os.path.join(opt_dir, f"tablet-option-{slug}.png"))
        tab_opts.append((label, card))
    save(option_sheet(tab_opts, 1, 960), os.path.join(opt_dir, "tablet-options.png"))

    phone_dir = os.path.join(OUT, "phone")
    for i, (name, shot, kicker, title, sub) in enumerate(PHONE_CARDS, start=1):
        style = SHIP_PHONE_STYLES[(i - 1) % len(SHIP_PHONE_STYLES)]
        card = phone_card(name, shot, kicker, title, sub, style=style)
        save(card, os.path.join(phone_dir, f"{i:02d}-{shot}.png"))
        save(card, os.path.join(FASTLANE_IMG, "phoneScreenshots", f"{i:02d}-{shot}.png"))

    for bucket, size, scale in (
        ("tablet-10in", (2560, 1600), 1.0),
        ("tablet-7in", (1920, 1200), 0.75),
    ):
        fastlane_bucket = ("tenInchScreenshots" if bucket == "tablet-10in"
                           else "sevenInchScreenshots")
        for i, (name, shot, kicker, title, sub, bullets) in enumerate(TABLET_CARDS, start=1):
            style = SHIP_TABLET_STYLES[(i - 1) % len(SHIP_TABLET_STYLES)]
            card = tablet_card(name, shot, kicker, title, sub, bullets, size, scale,
                               style=style)
            save(card, os.path.join(OUT, bucket, f"{i:02d}-{shot}.png"))
            save(card, os.path.join(FASTLANE_IMG, fastlane_bucket, f"{i:02d}-{shot}.png"))

    fg_dir = os.path.join(OUT, "feature-graphic")
    made, built = [], {}
    for slug, label, builder in FEATURE_OPTIONS:
        im = builder()
        if im.size != (FG_W, FG_H):
            im = im.resize((FG_W, FG_H), Image.LANCZOS)
        save(im, os.path.join(fg_dir, f"{slug}.png"))
        built[slug] = im
        made.append((label, im))

    sheet = preview_sheet(made)
    save(sheet, os.path.join(fg_dir, "preview-all.png"))

    # Play needs one file; the light one matches the shipped light cards.
    save(built["feature-graphic-light"], os.path.join(FASTLANE_IMG, "featureGraphic.png"))


if __name__ == "__main__":
    main()
