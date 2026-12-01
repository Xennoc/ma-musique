"""Trouve un élément dans un dump uiautomator et affiche le centre de sa zone : "x y"."""
import re
import sys
import xml.etree.ElementTree as ET

path, attr, value = sys.argv[1], sys.argv[2], sys.argv[3]
root = ET.parse(path).getroot()
for node in root.iter("node"):
    if node.get(attr) == value:
        m = re.findall(r"\d+", node.get("bounds", ""))
        if len(m) == 4:
            x1, y1, x2, y2 = map(int, m)
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit(1)
