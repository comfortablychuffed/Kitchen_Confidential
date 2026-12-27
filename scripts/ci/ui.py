# SPDX-License-Identifier: GPL-3.0-only
#
# Finds things in a uiautomator screen dump, for scripts/ci/smoke.sh:
#   python3 ui.py find ui.xml REGEX [N]   -> "x y text" of the Nth match (from 1; -1 is the last)
#   python3 ui.py field ui.xml [N]        -> "x y" of the Nth text box
#   python3 ui.py texts ui.xml            -> every text on the screen, one per line

import re
import sys
import xml.etree.ElementTree as ET


def nodes(path):
    try:
        root = ET.parse(path).getroot()
    except (ET.ParseError, OSError):
        return []
    out = []
    for n in root.iter('node'):
        b = [int(v) for v in re.findall(r'-?\d+', n.get('bounds', ''))]
        if len(b) == 4 and b[2] > b[0] and b[3] > b[1]:
            out.append(((n.get('text') or '').strip(), (n.get('content-desc') or '').strip(), n.get('class') or '', *b))
    return out


def main(argv):
    cmd, path = argv[1], argv[2]
    if cmd == 'texts':
        for text, desc, *_ in nodes(path):
            if text or desc:
                print((text or f'[{desc}]').replace('\n', ' / '))
        return 0
    if cmd == 'find':
        rx = re.compile(argv[3])
        hits = [(l, t, r, b, s) for text, desc, cls, l, t, r, b in nodes(path) for s in (text, desc) if s and rx.search(s) and cls != 'android.widget.EditText']
    else:
        hits = [(l, t, r, b, text) for text, desc, cls, l, t, r, b in nodes(path) if cls == 'android.widget.EditText']
    n = int(argv[4] if cmd == 'find' and len(argv) > 4 else argv[3] if cmd == 'field' and len(argv) > 3 else 1)
    if not hits or (n > 0 and n > len(hits)):
        return 1
    l, t, r, b, s = hits[n - 1 if n > 0 else n]
    print((l + r) // 2, (t + b) // 2, s[:60].replace('\n', ' '))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
