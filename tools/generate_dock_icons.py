#!/usr/bin/env python3
"""Generate Artemis Dock launcher/notification icons (PIL, no external assets).

The icon is a deep-navy rounded tile with a soft teal glow, a bright monitor
frame, a warm amber crescent moon and a teal remote-pointer arrow.  The
adaptive foreground is the art-only layer scaled inside the Android safe zone;
a matching monochrome silhouette is generated for themed icons and the
notification small icon.
"""
from pathlib import Path
from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
MASTER = 1024

NAVY_TOP = (9, 24, 43, 255)
NAVY_BOT = (17, 48, 73, 255)
ICE = (241, 247, 255, 255)
ICE_LOW = (206, 226, 247, 255)
DARK_SCREEN_TOP = (6, 19, 34, 255)
DARK_SCREEN_BOT = (11, 37, 60, 255)
TEAL_LIGHT = (94, 244, 220, 255)
TEAL_DARK = (16, 150, 133, 255)
AMBER = (255, 208, 134, 255)
AMBER_DEEP = (245, 146, 64, 255)
WHITE = (255, 255, 255, 255)


def vertical_gradient(size, top, bottom):
    w, h = size
    im = Image.new("RGBA", (w, h))
    draw = ImageDraw.Draw(im)
    denom = max(1, h - 1)
    for y in range(h):
        t = y / denom
        color = tuple(
            int(round(top[i] + (bottom[i] - top[i]) * t)) for i in range(4)
        )
        draw.line([(0, y), (w - 1, y)], fill=color)
    return im


def rounded_mask(size, radius):
    mask = Image.new("L", size, 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size[0] - 1, size[1] - 1], radius=radius, fill=255
    )
    return mask


def draw_art_a(size=MASTER, with_background=True, monochrome=False):
    """Render the master artwork on a 1000-unit logical grid."""
    s = size
    k = s / 1000.0

    def r(v):
        return int(round(v * k))

    def box(a, b, c, d):
        return [r(a), r(b), r(c), r(d)]

    canvas = Image.new("RGBA", (s, s), (0, 0, 0, 0))

    if with_background:
        bg = vertical_gradient((s, s), NAVY_TOP, NAVY_BOT)
        glow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        ImageDraw.Draw(glow).ellipse(
            [r(420), r(380), r(1180), r(1120)], fill=(31, 195, 176, 65)
        )
        glow = glow.filter(ImageFilter.GaussianBlur(r(140)))
        bg = Image.alpha_composite(bg, glow)
        glow2 = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        ImageDraw.Draw(glow2).ellipse(
            [r(-300), r(-260), r(520), r(520)], fill=(70, 130, 255, 35)
        )
        glow2 = glow2.filter(ImageFilter.GaussianBlur(r(150)))
        bg = Image.alpha_composite(bg, glow2)
        bg.putalpha(rounded_mask((s, s), r(225)))
        canvas = Image.alpha_composite(canvas, bg)

    if monochrome:
        mask = Image.new("L", (s, s), 0)
        md = ImageDraw.Draw(mask)
        # Monitor frame as an outline.
        md.rounded_rectangle(box(188, 208, 812, 652), radius=r(68), fill=255)
        md.rounded_rectangle(box(242, 260, 758, 600), radius=r(38), fill=0)
        # Stand neck and base.
        md.polygon(
            [(r(455), r(630)), (r(545), r(630)), (r(565), r(726)), (r(435), r(726))],
            fill=255,
        )
        md.rounded_rectangle(box(372, 714, 628, 784), radius=r(35), fill=255)
        # Crescent moon.
        crescent = Image.new("L", (s, s), 0)
        cd = ImageDraw.Draw(crescent)
        cd.ellipse(box(292, 312, 378, 398), fill=255)
        cd.ellipse(box(316, 300, 396, 380), fill=0)
        mask = ImageChops.lighter(mask, crescent)
        # Cursor arrow.
        cursor = Image.new("L", (s, s), 0)
        ImageDraw.Draw(cursor).polygon(
            [
                (r(478), r(330)), (r(478), r(520)), (r(528), r(471)),
                (r(570), r(556)), (r(620), r(532)), (r(580), r(451)),
                (r(650), r(451)),
            ],
            fill=255,
        )
        mask = ImageChops.lighter(mask, cursor)
        white = Image.new("RGBA", (s, s), (255, 255, 255, 0))
        white.putalpha(mask)
        return white

    def solid_or_grad(shape_fn, top, bottom):
        nonlocal canvas
        m = Image.new("L", (s, s), 0)
        shape_fn(ImageDraw.Draw(m), 255)
        g = vertical_gradient((s, s), top, bottom) if top != bottom else top
        layer = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        if isinstance(g, tuple):
            layer.paste(g, (0, 0), m)
        else:
            layer.paste(g, (0, 0), m)
        canvas = Image.alpha_composite(canvas, layer)

    # Soft shadow underneath the monitor.
    shadow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        box(250, 740, 750, 790), radius=r(25), fill=(0, 8, 18, 120)
    )
    shadow = shadow.filter(ImageFilter.GaussianBlur(r(22)))
    canvas = Image.alpha_composite(canvas, shadow)

    def stand_neck(d, fill):
        d.polygon(
            [(r(455), r(632)), (r(545), r(632)), (r(565), r(728)), (r(435), r(728))],
            fill=fill,
        )

    def stand_base(d, fill):
        d.rounded_rectangle(box(372, 716, 628, 786), radius=r(35), fill=fill)

    def shell(d, fill):
        d.rounded_rectangle(box(186, 206, 814, 654), radius=r(64), fill=fill)

    def screen(d, fill):
        d.rounded_rectangle(box(232, 252, 768, 608), radius=r(38), fill=fill)

    solid_or_grad(stand_neck, ICE, ICE_LOW)
    solid_or_grad(stand_base, ICE, ICE_LOW)
    solid_or_grad(shell, (248, 252, 255, 255), (207, 226, 247, 255))
    solid_or_grad(screen, DARK_SCREEN_TOP, DARK_SCREEN_BOT)

    # Inner teal glow on the screen.
    glow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse(
        box(330, 300, 850, 760), fill=(38, 205, 184, 45)
    )
    glow = glow.filter(ImageFilter.GaussianBlur(r(70)))
    screen_mask = Image.new("L", (s, s), 0)
    ImageDraw.Draw(screen_mask).rounded_rectangle(
        box(232, 252, 768, 608), radius=r(38), fill=255
    )
    glow.putalpha(
        Image.composite(glow.getchannel("A"), Image.new("L", (s, s), 0), screen_mask)
    )
    canvas = Image.alpha_composite(canvas, glow)

    # Warm crescent moon (Artemis) inset at top-left of screen.
    moon_m = Image.new("L", (s, s), 0)
    md = ImageDraw.Draw(moon_m)
    md.ellipse(box(288, 306, 386, 404), fill=255)
    md.ellipse(box(316, 292, 402, 378), fill=0)
    moon_g = vertical_gradient((s, s), AMBER, AMBER_DEEP)
    moon_l = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    moon_l.paste(moon_g, (0, 0), moon_m)
    canvas = Image.alpha_composite(canvas, moon_l)

    # Teal remote-pointer cursor.
    arrow = [
        (r(475), r(320)), (r(475), r(528)), (r(530), r(474)),
        (r(574), r(568)), (r(632), r(541)), (r(587), r(450)),
        (r(664), r(450)),
    ]
    cursor_m = Image.new("L", (s, s), 0)
    ImageDraw.Draw(cursor_m).polygon(arrow, fill=255)
    cursor_shadow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    cursor_shadow.paste(Image.new("RGBA", (s, s), (0, 10, 20, 110)), (0, 0), cursor_m)
    cursor_shadow = cursor_shadow.filter(ImageFilter.GaussianBlur(r(12)))
    canvas = Image.alpha_composite(canvas, cursor_shadow)
    cursor_g = vertical_gradient((s, s), TEAL_LIGHT, TEAL_DARK)
    cursor_l = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    cursor_l.paste(cursor_g, (0, 0), cursor_m)
    canvas = Image.alpha_composite(canvas, cursor_l)

    # Subtle top-edge highlight on the monitor shell.
    hl = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    ImageDraw.Draw(hl).line(
        [(r(256), r(230)), (r(744), r(230))], fill=(255, 255, 255, 70), width=r(8)
    )
    canvas = Image.alpha_composite(canvas, hl)
    return canvas


def render_adaptive_foreground(master_art, size, scale=0.78):
    scaled = int(round(MASTER * scale))
    art = master_art.resize((scaled, scaled), Image.LANCZOS)
    out = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
    offset = (MASTER - scaled) // 2
    out.paste(art, (offset, offset), art)
    return out.resize((size, size), Image.LANCZOS)


def save(rel_path, image):
    p = ROOT / rel_path
    p.parent.mkdir(parents=True, exist_ok=True)
    image.save(p, "PNG", optimize=True)
    print(f"wrote {rel_path} {image.size}")


def main():
    full = draw_art_a(MASTER, with_background=True)
    art = draw_art_a(MASTER, with_background=False)
    mono = draw_art_a(MASTER, with_background=False, monochrome=True)

    densities = {
        "mdpi": (48, 108),
        "hdpi": (72, 162),
        "xhdpi": (96, 216),
        "xxhdpi": (144, 324),
        "xxxhdpi": (192, 432),
    }
    for density, (legacy, fg) in densities.items():
        save(
            f"app/src/main/res/mipmap-{density}/ic_launcher.png",
            full.resize((legacy, legacy), Image.LANCZOS),
        )
        save(
            f"app/src/main/res/mipmap-{density}/ic_launcher_foreground.png",
            render_adaptive_foreground(art, fg),
        )
        save(
            f"app/src/main/res/mipmap-{density}/ic_launcher_monochrome.png",
            render_adaptive_foreground(mono, fg),
        )

    save("app/src/main/ic_launcher-web.png", full.resize((512, 512), Image.LANCZOS))
    # Notification small icon: white alpha silhouette on transparent.
    save(
        "app/src/main/res/drawable/app_icon.png",
        render_adaptive_foreground(mono, 96, scale=0.90),
    )


if __name__ == "__main__":
    main()
