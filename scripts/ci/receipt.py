# SPDX-License-Identifier: GPL-3.0-only
#
# Draws a made-up Walmart receipt the way a phone's camera would see it, for scripts/ci/smoke.sh:
#   python3 receipt.py out.png

import sys
from PIL import Image, ImageDraw, ImageFont

LINES = """Walmart
Save money. Live better.
100 MAIN ST
ST# 00001 OP# 000001 TE# 01 TR# 00001
GV HVY CRM 32|007874208041 F|4.98 N
GV BLK BEANS|007874237155 F|
4 AT 1 FOR 0.86||3.44 N
YEL ONIONS 3L|003338366602 F|2.88 N
MM BNLS CHKN|007874215677 F|11.42 N
CLRX WIPES|004460001593|5.97 X
SHRD MOZZ|007874201234 F|2.22 N
ZZQ BLRG 9|007874299998 F|3.10 N
SUBTOTAL||34.01
TAX 1 6.200 %||0.37
TOTAL||34.38
VISA TEND||34.38
12/26/26 17:42:09""".splitlines()


def font(size):
    for name in ('DejaVuSansMono.ttf', '/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf', '/usr/share/fonts/truetype/liberation/LiberationMono-Regular.ttf'):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            pass
    return ImageFont.load_default(size)


im = Image.new('RGB', (1500, 260 + 64 * len(LINES)), (197, 188, 175))
d = ImageDraw.Draw(im)
d.rectangle((180, 50, 1320, im.height - 50), fill=(250, 249, 246))
f = font(38)
for i, line in enumerate(LINES):
    y = 120 + 64 * i
    left, middle, right = (line.split('|') + ['', ''])[:3]
    d.text((220, y), left, font=f, fill=(60, 58, 62))
    d.text((600, y), middle, font=f, fill=(60, 58, 62))
    d.text((1280 - d.textlength(right, font=f), y), right, font=f, fill=(60, 58, 62))
im.rotate(-1.1, resample=Image.BICUBIC, fillcolor=(197, 188, 175)).save(sys.argv[1])
