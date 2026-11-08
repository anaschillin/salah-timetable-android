#!/usr/bin/env python3
"""Fail the build if app or merged manifest requests permissions or enables backups."""
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
NS = '{http://schemas.android.com/apk/res/android}'

def inspect(path: Path) -> None:
    doc = ET.parse(path).getroot()
    grants = [node.attrib.get(NS + 'name', '<unnamed>') for node in doc
              if node.tag.startswith('uses-permission')]
    assert not grants, f'{path}: unexpected permissions: {grants}'
    app = doc.find('application')
    assert app is not None, f'{path}: no application'
    assert app.get(NS + 'allowBackup') == 'false', f'{path}: backups enabled'
    assert app.get(NS + 'usesCleartextTraffic') == 'false', f'{path}: cleartext enabled'
    assert app.get(NS + 'dataExtractionRules'), f'{path}: missing extraction restrictions'
    print(f'OK: {path.relative_to(ROOT)} — zero declared permissions')

inspect(ROOT / 'app/src/main/AndroidManifest.xml')
for xml_name in ('backup_rules.xml', 'data_extraction_rules.xml'):
    content = (ROOT / 'app/src/main/res/xml' / xml_name).read_text()
    assert 'domain="root" path="."' in content
    assert '<exclude' in content
checked_merged = 0
for kind in ('debug', 'release'):
    dirs = list((ROOT / 'app/build/intermediates').glob(f'**/{kind}/**/AndroidManifest.xml'))
    # Includes merged manifests and other intermediate manifests (where present).
    for path in dirs:
        if 'merged_manifest' in str(path) or 'merged_manifests' in str(path):
            inspect(path)
            checked_merged += 1
if (ROOT / 'app/build').exists() and checked_merged == 0:
    raise AssertionError('Build artifacts exist but no merged manifest was inspected')
print('OK: local privacy declarations and backup exclusions checked')
