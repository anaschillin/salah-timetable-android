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
    # AndroidX Core (transitive dependency of Material Components) adds this
    # app-private, signature-level permission for non-exported dynamic
    # receivers on older Android versions. It cannot grant network, storage
    # or any user/device capability to this app.
    package = doc.attrib.get('package', '')
    internal_receiver = f'{package}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
    unexpected = [name for name in grants if name != internal_receiver or not package]
    assert not unexpected, f'{path}: unexpected permissions: {unexpected}'
    if internal_receiver in grants:
        declared = {node.attrib.get(NS + 'name'): node.attrib.get(NS + 'protectionLevel')
                    for node in doc.findall('permission')}
        assert declared.get(internal_receiver) == 'signature', (
            f'{path}: internal receiver permission is not signature-protected'
        )
    app = doc.find('application')
    assert app is not None, f'{path}: no application'
    assert app.get(NS + 'allowBackup') == 'false', f'{path}: backups enabled'
    assert app.get(NS + 'usesCleartextTraffic') == 'false', f'{path}: cleartext enabled'
    assert app.get(NS + 'dataExtractionRules'), f'{path}: missing extraction restrictions'
    print(f'OK: {path.relative_to(ROOT)} — no external permissions ({len(grants)} internal signature permission(s))')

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
