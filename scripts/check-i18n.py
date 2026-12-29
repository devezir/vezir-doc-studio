#!/usr/bin/env python3
"""Verify EN/TR string resource parity and ensure no unused string keys."""
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
EN_XML = ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml"
TR_XML = ROOT / "app" / "src" / "main" / "res" / "values-tr" / "strings.xml"
SCAN_ROOT = ROOT / "app" / "src" / "main"


def load_keys(xml_path: Path) -> set[str]:
    tree = ET.parse(xml_path)
    return {elem.attrib["name"] for elem in tree.getroot().findall("string")}


def collect_referenced_keys() -> set[str]:
    refs = set()
    java_pat = re.compile(r"R\.string\.([A-Za-z0-9_]+)")
    xml_pat = re.compile(r"@string/([A-Za-z0-9_]+)")
    for path in SCAN_ROOT.rglob("*"):
        if not path.is_file() or path.suffix not in (".java", ".xml"):
            continue
        if path in (EN_XML, TR_XML):
            continue
        text = path.read_text(encoding="utf-8", errors="ignore")
        refs.update(java_pat.findall(text))
        refs.update(xml_pat.findall(text))
    return refs


def main() -> int:
    en_keys = load_keys(EN_XML)
    tr_keys = load_keys(TR_XML)
    only_en = sorted(en_keys - tr_keys)
    only_tr = sorted(tr_keys - en_keys)
    refs = collect_referenced_keys()
    unused = sorted(en_keys - refs)

    print(f"EN: {len(en_keys)} | TR: {len(tr_keys)} | UNUSED: {len(unused)}")
    errors = 0
    if only_en:
        print(f"Missing in TR: {only_en}", file=sys.stderr)
        errors = 1
    if only_tr:
        print(f"Missing in EN: {only_tr}", file=sys.stderr)
        errors = 1
    if unused:
        print(f"Unused keys: {unused}", file=sys.stderr)
        errors = 1
    if errors == 0:
        print("OK: KEYS_MATCH, UNUSED=0")
    return errors


if __name__ == "__main__":
    raise SystemExit(main())
