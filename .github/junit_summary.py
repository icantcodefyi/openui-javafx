from pathlib import Path
import xml.etree.ElementTree as ET
print("## JavaFX tests\n")
print("| Suite | Tests | Failed | Skipped |")
print("|---|---:|---:|---:|")
totals = [0, 0, 0]
for path in sorted(Path(".").glob("*/build/test-results/*/TEST-*.xml")):
    suite = ET.parse(path).getroot()
    counts = [int(suite.get("tests")), int(suite.get("failures")) + int(suite.get("errors")), int(suite.get("skipped"))]
    totals = [a + b for a, b in zip(totals, counts)]
    print("| {} | {} | {} | {} |".format(path.parent.name + " / " + suite.get("name"), *counts))
print("| **Total** | {} | {} | {} |".format(*totals))
