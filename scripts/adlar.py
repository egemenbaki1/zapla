"""Screen-reader names on the screen Zapla TV shows now (uiautomator).

    python scripts/adlar.py <adb-serial> <label> [out.tsv]

Lists every focusable node with the name TalkBack would read: its content description, else its own text, else the
texts inside it. A focusable node with none of these is read as just "button" (or skipped): it is printed as UNNAMED.
Appends to the TSV, so several screens can go into one file.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

SERIAL, LABEL = sys.argv[1], sys.argv[2]
OUT = sys.argv[3] if len(sys.argv) > 3 else os.path.join("build", "adlar.tsv")
ENV = dict(os.environ, MSYS_NO_PATHCONV="1")
sys.stdout.reconfigure(encoding="utf-8")


def adb(*a):
    return subprocess.run(["adb", "-s", SERIAL, *a], capture_output=True, env=ENV).stdout.decode("utf-8", "replace")


xml = ""
for _ in range(4):
    adb("shell", "uiautomator", "dump", "/sdcard/adlar.xml")
    xml = adb("shell", "cat", "/sdcard/adlar.xml")
    if xml.strip().startswith("<?xml"): break
    time.sleep(2)
if not xml.strip().startswith("<?xml"):
    print("no dump (screen busy?)")
    sys.exit(1)
root = ET.fromstring(xml[xml.index("<?xml"):])


def inner(n):
    out = []
    for c in n.iter("node"):
        t = (c.get("content-desc") or c.get("text") or "").strip()
        if t: out.append(t)
    return " ".join(out)


rows, bad = [], 0
for n in root.iter("node"):
    if n.get("focusable") != "true" or n.get("package") != "com.zapla.tv": continue
    name = (n.get("content-desc") or "").strip() or (n.get("text") or "").strip() or inner(n)
    cls = n.get("class", "").split(".")[-1]
    b = n.get("bounds")
    if not name: bad += 1
    rows.append("%s\t%s\t%s\t%s\t%s" % (LABEL, "UNNAMED" if not name else "ok", cls, b, re.sub(r"\s+", " ", name)[:120]))
new = not os.path.exists(OUT)
os.makedirs(os.path.dirname(OUT) or ".", exist_ok=True)
with open(OUT, "a", encoding="utf-8") as f:
    if new: f.write("screen\tstate\tclass\tbounds\tname\n")
    f.write("\n".join(rows) + "\n")
print("%-12s focusable %3d  unnamed %d" % (LABEL, len(rows), bad))
for r in rows:
    if "\tUNNAMED\t" in r: print("    " + r)
