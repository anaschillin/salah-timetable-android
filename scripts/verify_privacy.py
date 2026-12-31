#!/usr/bin/env python3
"""Fail the build if app or merged manifest requests unapproved permissions or enables backups."""
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
NS = '{http://schemas.android.com/apk/res/android}'

PREVIEW = "io.github.anaschillin.salah.offline.preview"
UPDATE_PERMISSIONS = {"android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"}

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
    overlay = path == ROOT / 'app/src/debug/AndroidManifest.xml'
    preview = overlay or package == PREVIEW
    allowed = (UPDATE_PERMISSIONS if preview else set()) | ({internal_receiver} if package else set())
    if not overlay:
        for permission in ("android.permission.SCHEDULE_EXACT_ALARM", "android.permission.POST_NOTIFICATIONS"):
            allowed.add(permission)
            assert grants.count(permission) == 1, f'{path}: expected exactly one {permission}'
    unexpected = [name for name in grants if name not in allowed]
    if preview:
        assert UPDATE_PERMISSIONS <= set(grants), f'{path}: missing approved Preview updater permissions'
    assert not unexpected, f'{path}: unexpected permissions: {unexpected}'
    if internal_receiver in grants:
        declared = {node.attrib.get(NS + 'name'): node.attrib.get(NS + 'protectionLevel')
                    for node in doc.findall('permission')}
        assert declared.get(internal_receiver) == 'signature', (
            f'{path}: internal receiver permission is not signature-protected'
        )
    app = doc.find('application')
    assert app is not None, f'{path}: no application'
    if not preview:
        assert app.get(NS + 'debuggable') != 'true', f'{path}: debuggable release'
        assert not any('PreviewUpdate' in node.get(NS + 'name', '') for node in app), f'{path}: update job'
        assert not any(node.get(NS + 'authorities', '').endswith('.updates') or
                       node.get(NS + 'name') == 'androidx.core.content.FileProvider'
                       for node in app.findall('provider')), f'{path}: update provider'
    if overlay:
        provider = app.find('provider')
        service = app.find('service')
        assert provider is not None and provider.get(NS + 'exported') == 'false' and provider.get(NS + 'grantUriPermissions') == 'true'
        assert service is not None and service.get(NS + 'permission') == 'android.permission.BIND_JOB_SERVICE'
        return
    assert app.get(NS + 'allowBackup') == 'false', f'{path}: backups enabled'
    assert app.get(NS + 'usesCleartextTraffic') == 'false', f'{path}: cleartext enabled'
    assert app.get(NS + 'dataExtractionRules'), f'{path}: missing extraction restrictions'
    print(f'OK: {path.relative_to(ROOT)} — approved permission allowlist ({len(grants)} entries)')

inspect(ROOT / 'app/src/main/AndroidManifest.xml')
inspect(ROOT / 'app/src/debug/AndroidManifest.xml')
paths = ET.parse(ROOT / 'app/src/debug/res/xml/update_paths.xml').getroot()
assert len(paths) == 1 and paths[0].tag == 'files-path' and paths[0].get('path') == 'updates/ready/'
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
