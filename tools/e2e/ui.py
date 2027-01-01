#!/usr/bin/env python3
"""Taps or waits for on-screen text through uiautomator, for the move test.

  ui.py tap  "Text" [seconds]   tap the first node whose text or description equals Text (then contains it)
  ui.py wait "Text" [seconds]   wait until such a node is on screen
  ui.py gone "Text" [seconds]   wait until it is not
  ui.py dump                    print every text on screen
Exit code 1 when the text didn't show in time.
"""
import re, subprocess, sys, time, xml.etree.ElementTree as ET

def sh(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True).stdout

def nodes():
    sh("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    raw = sh("exec-out", "cat", "/sdcard/ui.xml")
    try:
        root = ET.fromstring(raw[raw.find("<?xml"):] if "<?xml" in raw else raw)
    except ET.ParseError:
        return []
    out = []
    for n in root.iter("node"):
        t = (n.get("text") or "") or (n.get("content-desc") or "")
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
        if t and m:
            x1, y1, x2, y2 = map(int, m.groups())
            out.append((t, (x1 + x2) // 2, (y1 + y2) // 2))
    return out

def find(text):
    ns = nodes()
    for t, x, y in ns:
        if t == text: return (x, y), ns
    for t, x, y in ns:
        if text.lower() in t.lower(): return (x, y), ns
    return None, ns

def main():
    cmd = sys.argv[1]
    if cmd == "dump":
        for t, x, y in nodes(): print(f"{x:5} {y:5}  {t}")
        return 0
    text = sys.argv[2]; limit = float(sys.argv[3]) if len(sys.argv) > 3 else 30
    end = time.time() + limit
    last = []
    while time.time() < end:
        hit, last = find(text)
        if cmd == "gone":
            if not hit: return 0
        elif hit:
            if cmd == "tap": sh("shell", "input", "tap", str(hit[0]), str(hit[1]))
            print(f"{cmd} '{text}' at {hit}")
            return 0
        time.sleep(1.5)
    print(f"TIMEOUT {cmd} '{text}'. On screen: {[t for t, _, _ in last]}")
    return 1

sys.exit(main())
