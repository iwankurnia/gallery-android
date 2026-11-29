#!/usr/bin/env python3
"""Makes synthetic test photos for the emulator: painted scenes (no real people), with EXIF dates,
camera details and GPS for about half of them, spread over device folders like a real phone.

    python3 tools/test-media/make_photos.py        # writes test-media/out/<device path>/...

Needs Pillow. Output is gitignored.
"""
import math
import os
import random
from datetime import datetime, timedelta

from PIL import Image, ImageDraw, ImageFilter
from PIL.TiffImagePlugin import IFDRational as R

random.seed(7)
ROOT = os.path.join(os.path.dirname(__file__), '..', '..', 'test-media', 'out')

PLACES = {
    'Kota Tua, Jakarta': (-6.1352, 106.8133),
    'Menteng, Jakarta': (-6.1964, 106.8320),
    'Lembang, Bandung': (-6.8117, 107.6170),
    'Bogor': (-6.5950, 106.8166),
    'Bekasi': (-6.2383, 106.9756),
    'Yogyakarta': (-7.7956, 110.3695),
}
CAMERAS = [('Google', 'Pixel 9', 1.68, 6.9), ('Samsung', 'Galaxy S24', 1.8, 6.3), ('Apple', 'iPhone 15', 1.6, 6.0)]
PALETTES = [
    ('sunset', [(247, 197, 138), (238, 138, 95), (162, 74, 92), (38, 64, 92)]),
    ('sea', [(154, 215, 242), (63, 158, 194), (241, 221, 176), (230, 210, 160)]),
    ('forest', [(207, 232, 169), (61, 107, 69), (29, 59, 40), (20, 40, 28)]),
    ('night', [(13, 19, 48), (43, 47, 99), (21, 24, 51), (10, 12, 30)]),
    ('rice', [(243, 217, 160), (111, 174, 74), (79, 143, 53), (140, 196, 97)]),
    ('flowers', [(92, 138, 78), (244, 143, 177), (240, 98, 146), (47, 90, 42)]),
    ('mountain', [(217, 228, 234), (174, 191, 204), (93, 109, 126), (60, 70, 80)]),
    ('food', [(91, 70, 54), (196, 69, 47), (233, 196, 106), (246, 239, 226)]),
    ('street', [(244, 217, 168), (201, 111, 74), (233, 226, 208), (161, 134, 106)]),
    ('rain', [(91, 111, 128), (44, 59, 72), (120, 140, 156), (60, 75, 90)]),
]


def scene(w, h, palette):
    name, cols = palette
    img = Image.new('RGB', (w, h))
    d = ImageDraw.Draw(img)
    top, mid, low, base = cols
    horizon = int(h * random.uniform(0.45, 0.65))
    for y in range(h):
        if y < horizon:
            t = y / horizon
            c = tuple(int(top[i] + (mid[i] - top[i]) * t) for i in range(3))
        else:
            t = (y - horizon) / max(1, h - horizon)
            c = tuple(int(low[i] + (base[i] - low[i]) * t) for i in range(3))
        d.line([(0, y), (w, y)], fill=c)
    if name in ('sunset', 'sea', 'mountain', 'rice'):
        r = int(w * 0.07)
        cx, cy = int(w * random.uniform(0.3, 0.7)), int(horizon * random.uniform(0.4, 0.85))
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(255, 241, 201))
    if name == 'mountain':
        for _ in range(3):
            px = random.randint(0, w)
            d.polygon([(px - w // 2, horizon), (px, int(horizon * 0.45)), (px + w // 2, horizon)], fill=tuple(c - 20 for c in low))
    if name == 'night':
        for _ in range(60):
            x, y = random.randint(0, w), random.randint(int(h * 0.55), h)
            d.rectangle([x, y, x + 6, y + 10], fill=random.choice([(255, 207, 112), (255, 138, 92), (255, 242, 176)]))
    if name == 'flowers':
        for _ in range(40):
            x, y, r = random.randint(0, w), random.randint(horizon, h), random.randint(10, 40)
            d.ellipse([x - r, y - r, x + r, y + r], fill=random.choice(cols[1:3]))
    if name == 'food':
        cx, cy, r = w // 2, h // 2, int(min(w, h) * 0.32)
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(246, 239, 226))
        d.ellipse([cx - r // 2, cy - r // 2, cx + r // 2, cy + r // 2], fill=(196, 69, 47))
    if name == 'rice':
        for y in range(horizon, h, 28):
            d.arc([-w // 2, y - 40, int(w * 1.5), y + 40], 0, 180, fill=(79, 143, 53), width=8)
    return img.filter(ImageFilter.GaussianBlur(1.2))


def deg(v):
    v = abs(v)
    d = int(v)
    m = int((v - d) * 60)
    s = round(((v - d) * 60 - m) * 60 * 100)
    return (R(d, 1), R(m, 1), R(s, 100))


def save_jpeg(img, path, when, camera=None, place=None):
    exif = Image.Exif()
    stamp = when.strftime('%Y:%m:%d %H:%M:%S')
    exif[0x0132] = stamp
    ifd = exif.get_ifd(0x8769)
    ifd[0x9003] = stamp  # DateTimeOriginal
    ifd[0x9004] = stamp
    ifd[0x9010] = '+07:00'  # OffsetTime: real cameras write it; without it Android guesses the zone
    ifd[0x9011] = '+07:00'  # OffsetTimeOriginal
    if camera:
        make, model, f, focal = camera
        exif[0x010F] = make
        exif[0x0110] = model
        ifd[0x829D] = R(int(f * 100), 100)  # FNumber
        ifd[0x829A] = R(1, random.choice([60, 120, 250, 500, 1000]))  # ExposureTime
        ifd[0x8827] = random.choice([50, 64, 100, 200, 400, 800])  # ISO
        ifd[0x920A] = R(int(focal * 10), 10)  # FocalLength
    if place:
        lat, lon = PLACES[place]
        lat += random.uniform(-0.01, 0.01)
        lon += random.uniform(-0.01, 0.01)
        gps = exif.get_ifd(0x8825)
        gps[1] = 'N' if lat >= 0 else 'S'
        gps[2] = deg(lat)
        gps[3] = 'E' if lon >= 0 else 'W'
        gps[4] = deg(lon)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path, 'JPEG', quality=88, exif=exif)
    t = when.timestamp()
    os.utime(path, (t, t))


def main():
    now = datetime(2026, 11, 29, 17, 42)
    n = 0
    # Camera: 40 photos over the last two years, plus "one year ago" and older ones.
    offsets = [0, 0, 0, 0, 2, 2, 2, 5, 9, 14, 21, 33, 40, 61, 90, 120, 160, 200, 240, 300, 364, 365, 366,
               400, 480, 540, 600, 700, 730, 731, 800, 900, 1000, 1100, 1300, 1500, 1800, 2000, 2200, 2400]
    for i, days in enumerate(offsets):
        when = now - timedelta(days=days, hours=random.randint(0, 10), minutes=random.randint(0, 59))
        portrait = random.random() < 0.6
        w, h = (1200, 1600) if portrait else (1600, 1200)
        place = random.choice(list(PLACES)) if i % 3 != 2 else None
        save_jpeg(scene(w, h, random.choice(PALETTES)), f'{ROOT}/DCIM/Camera/IMG_{when:%Y%m%d_%H%M%S}.jpg', when, random.choice(CAMERAS), place)
        n += 1
    # A big 48 MP-class photo to stress the viewer and editor.
    when = now - timedelta(days=1, hours=3)
    save_jpeg(scene(8000, 6000, PALETTES[0]), f'{ROOT}/DCIM/Camera/IMG_{when:%Y%m%d_%H%M%S}_big.jpg', when, CAMERAS[0], 'Kota Tua, Jakarta')
    n += 1
    # Screenshots (PNG, no EXIF).
    for i in range(8):
        when = now - timedelta(days=i * 3, hours=i)
        img = Image.new('RGB', (1080, 2400), (244, 246, 248))
        d = ImageDraw.Draw(img)
        d.rectangle([0, 0, 1080, 300], fill=(43, 108, 176))
        for y in range(400, 2300, 180):
            d.rounded_rectangle([60, y, 1020, y + 130], 30, fill=(223, 229, 234))
        p = f'{ROOT}/Pictures/Screenshots/Screenshot_{when:%Y%m%d-%H%M%S}.png'
        os.makedirs(os.path.dirname(p), exist_ok=True)
        img.save(p)
        os.utime(p, (when.timestamp(), when.timestamp()))
        n += 1
    # Chat apps and downloads: no camera EXIF, dates only.
    for folder, count in [('Pictures/WhatsApp Images', 7), ('Pictures/Telegram', 4), ('Download', 3)]:
        for i in range(count):
            when = now - timedelta(days=random.randint(0, 400), hours=random.randint(0, 23))
            prefix = {'Pictures/WhatsApp Images': 'IMG-', 'Pictures/Telegram': 'photo_', 'Download': 'download_'}[folder]
            save_jpeg(scene(1024, 1024, random.choice(PALETTES)), f'{ROOT}/{folder}/{prefix}{when:%Y%m%d}_{i}.jpg', when)
            n += 1
    # A GIF.
    frames = [scene(400, 400, random.choice(PALETTES)) for _ in range(4)]
    p = f'{ROOT}/Download/loop.gif'
    frames[0].save(p, save_all=True, append_images=frames[1:], duration=300, loop=0)
    n += 1
    print(f'{n} photos in {os.path.abspath(ROOT)}')


if __name__ == '__main__':
    main()
