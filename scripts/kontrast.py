"""Text contrast of the Zapla TV screen in front (accessibility: WCAG 4.5:1, 3:1 for large text).

    python scripts/kontrast.py <adb-serial> <label> [out-dir]

Takes the window's text nodes (uiautomator) and a screenshot of the same moment, then estimates each text's contrast
against what is behind it, strip by strip (the estimator is Sedir's scripts/kontrast.py). Appends one line per text to
<out-dir>/kontrast.tsv and prints the ones below the threshold. Drive the TV to each screen first (home, a series,
the player with its controls, the next-episode card) and run it once per screen. An estimate: a failing line is worth
a look, a passing one is not proof.
"""
import io, os, re, subprocess, sys
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8", errors="replace")   # a Windows console cannot print every glyph
SERIAL, LABEL = sys.argv[1], sys.argv[2]
OUT = sys.argv[3] if len(sys.argv) > 3 else "kontrast"
ENV = dict(os.environ, MSYS_NO_PATHCONV="1")

def adb(*a, binary=False):
    r = subprocess.run(["adb", "-s", SERIAL, *a], capture_output=True, env=ENV)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")

def lum(p):
    def ch(v):
        v /= 255.0
        return v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4
    return 0.2126 * ch(p[0]) + 0.7152 * ch(p[1]) + 0.0722 * ch(p[2])

def ratio(px, edge=2.0):
    """Contrast of one patch: its median is the background, the pixels farthest from it (the edge-th percentile from
    either end) the ink. Narrow strips use a smaller edge: widely spaced capitals leave only a few ink pixels in one."""
    px = sorted(px)
    bg = px[len(px) // 2]
    k = int(len(px) * edge / 100)
    lo, hi = px[max(0, k)], px[min(len(px) - 1, len(px) - 1 - k)]
    fg = lo if abs(bg - lo) > abs(hi - bg) else hi
    a, b = max(fg, bg), min(fg, bg)
    return (a + 0.05) / (b + 0.05)

def contrast(img, box):
    """Worst readable strip of the text box, at full resolution.

    The box is cut into vertical strips about one letter-pair wide; each strip gets its own background (its median).
    A sun, a halo or a gradient behind part of the line is then that strip's background instead of being taken for
    letters, which a single median over the whole box got wrong. Strips without ink (gaps, ratio < 1.15) are skipped;
    the result is the lowest ratio among the strips that hold letters.

    A strip of letters drawn on an equally bright patch (white text over the sun) looks exactly like a gap, so the
    share of blank strips comes back too: the caller lists a box with many of them for a look."""
    x0, y0, x1, y1 = box
    if x1 - x0 < 4 or y1 - y0 < 4: return None, 0.0
    crop = img.crop(box).convert("RGB")
    w, h = crop.size
    data = crop.get_flattened_data() if hasattr(Image.Image, "get_flattened_data") else list(crop.getdata())
    lums = [lum(p) for p in data]
    step = max(12, int(h * 0.9))   # about two letters
    # The ink is one colour for the whole line: taken once, from the pixels farthest from the line's median. A strip
    # holding only the anti-aliased fringe of a thin letter would otherwise take that fringe for the ink (1.2:1 for
    # light grey text that is really 8:1 on black).
    srt = sorted(lums)
    med = srt[len(srt) // 2]
    k = max(0, int(len(srt) * 0.004))
    lo, hi = srt[k], srt[len(srt) - 1 - k]
    ink = lo if abs(med - lo) > abs(hi - med) else hi
    worst, strips, blank = None, 0, 0
    for sx in range(0, w, step):
        ex = min(w, sx + step)
        if ex - sx < 6: continue
        strips += 1
        strip = [lums[y * w + x] for y in range(h) for x in range(sx, ex)]
        bg = sorted(strip)[len(strip) // 2]
        near = sum(1 for v in strip if abs(v - bg) > 0.6 * abs(ink - bg))
        r = (max(ink, bg) + 0.05) / (min(ink, bg) + 0.05)
        if near < 3 or r < 1.15: blank += 1; continue   # no letters in this strip (or letters as bright as what is behind them)
        worst = r if worst is None else min(worst, r)
    return (worst if worst is not None else ratio(lums)), blank / max(1, strips)

def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/zk.xml")
    xml = adb("shell", "cat", "/sdcard/zk.xml")
    for m in re.finditer(r"<node [^>]*>", xml):
        n = m.group(0)
        t = re.search(r' text="([^"]*)"', n)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if not t or not b or not t.group(1).strip(): continue
        if 'package="com.zapla.tv"' not in n: continue
        yield tuple(int(b.group(i)) for i in range(1, 5)), t.group(1).replace("&amp;", "&").replace("&quot;", '"')

found = list(nodes())
img = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True)))
scale = 1080.0 / img.height
os.makedirs(OUT, exist_ok=True)
img.save(os.path.join(OUT, LABEL + ".png"))
n = bad = 0
new = not os.path.exists(os.path.join(OUT, "kontrast.tsv"))
with open(os.path.join(OUT, "kontrast.tsv"), "a", encoding="utf-8") as f:
    if new: f.write("screen\tratio\tneeds\ttext\tbounds\n")
    for box, text in found:
        box = (max(0, box[0]), max(0, box[1]), min(img.width, box[2]), min(img.height, box[3]))
        c, blank = contrast(img, box)
        if c is None or c < 1.15: continue
        need = 3.0 if (box[3] - box[1]) * scale >= 56 and len(text) < 40 else 4.5   # node boxes include padding: be strict
        n += 1
        f.write("%s\t%.2f\t%s\t%s\t%s\n" % (LABEL, c, need, text[:50].replace("\n", " "), box))
        if c < need:
            bad += 1
            print("  %.2f < %s  %s  %s" % (c, need, text[:50].replace("\n", " "), box))
print("%-14s texts %3d  below %d" % (LABEL, n, bad))
