"""Overlay plans preserve old receipts; optional reviewed bytes exercise real UI."""
import contextlib
import copy
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import types
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).with_name('install-workspace-provider.py')
ROOT = SCRIPT.parents[2]
spec = importlib.util.spec_from_file_location('phone_sidebar_adapter', SCRIPT)
adapter = importlib.util.module_from_spec(spec)
# Only pure archive planning/admission is exercised on Windows. The production
# publisher still requires actual POSIX locks, O_NOFOLLOW, atomic rename/fsync.
with patch.dict(sys.modules, {'fcntl': types.ModuleType('fcntl')} if os.name == 'nt' else {}):
    spec.loader.exec_module(adapter)


def archive(members):
    header, payload = {'files': {}}, b''
    for name, data in members.items():
        header['files'][name] = dict(size=len(data), offset=str(len(payload)), integrity=dict(
            algorithm='SHA256', hash=adapter.digest(data), blockSize=16,
            blocks=[adapter.digest(data[i:i+16]) for i in range(0, len(data), 16)]))
        payload += data
    raw = json.dumps(header, separators=(',', ':')).encode()
    padded = raw + b'\0' * (-len(raw) % 4)
    header_bytes = struct.pack('<II', len(padded)+4, len(raw)) + padded
    return struct.pack('<II', 4, len(header_bytes)) + header_bytes + payload


def member(source, name):
    _, header_size, _, json_size = struct.unpack_from('<IIII', source)
    entry = json.loads(source[16:16+json_size])['files'][name]
    start = 8 + header_size + int(entry['offset'])
    data = source[start:start+entry['size']]
    assert adapter.digest(data) == entry['integrity']['hash']
    return data


@contextlib.contextmanager
def windows_snapshot(path):
    with path.open('rb') as stream:
        yield stream


class PhoneSidebarAdapterTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='phone-sidebar-test-')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.asar, self.state = self.root/'webview.asar', self.root/'state'
        data = b'function shell(){navigation=original;return 1,status()}'
        self.source = archive({'sidebar.js': data, 'summary.js': b'const labels=2;', 'other.txt': b'preserved'})
        self.sha = adapter.digest(self.source)
        self.descriptor = dict(module='sidebar.js', sha256=adapter.digest(data), catalogOnly=True,
            catalogSync=dict(module='sidebar.js', sha256=adapter.digest(data), at=data.index(b',status()'),
                before=',status()', code=',catalogSync()'),
            runningSummary=[dict(module='summary.js', sha256=adapter.digest(b'const labels=2;'),
                replacements=[dict(before='labels=2', after='labels=1')])],
            androidDesktop=[dict(module='sidebar.js', sha256=adapter.digest(data),
                replacements=[dict(role='cached', before='navigation=original;', after='navigation=cached;')])],
            phoneSidebar=[dict(module='sidebar.js', sha256=adapter.digest(data),
                replacements=[dict(role='overlay', before='navigation=cached;', after='navigation=overlay;')])])
        known = patch.dict(adapter.KNOWN, {self.sha: self.descriptor}, clear=True)
        known.start()
        self.addCleanup(known.stop)
        if os.name == 'nt':
            snapshots = patch.object(adapter, 'snapshot', windows_snapshot)
            snapshots.start()
            self.addCleanup(snapshots.stop)
            # Windows lstat/fstat disagree about ctime (creation vs change).
            # Admission tests below authenticate archive/receipt bytes only.
            identities = patch.object(adapter, 'identity', lambda info: (
                info.st_dev, info.st_ino, info.st_size, info.st_mode, info.st_mtime_ns, info.st_nlink))
            identities.start()
            self.addCleanup(identities.stop)
        self.state.mkdir()
        self.backup = self.state/(self.sha+'.official.asar')
        self.backup.write_bytes(self.source)
        self.asar.write_bytes(self.source)

    def planned(self, **variant):
        stream = io.BytesIO(self.source)
        plan, _ = adapter.adaptation_plan(stream, self.sha, **variant)
        return b''.join(adapter.plan_chunks(stream, plan))

    def test_latest_integrity_and_unchanged_members(self):
        latest = self.planned()
        self.assertIn(b'navigation=overlay;', member(latest, 'sidebar.js'))
        self.assertIn(b'catalogSync()', member(latest, 'sidebar.js'))
        self.assertEqual(b'const labels=1;', member(latest, 'summary.js'))
        self.assertEqual(b'preserved', member(latest, 'other.txt'))
        self.assertEqual(self.planned(), latest)

    def test_every_legacy_archive_receipt_and_interrupted_upgrade_admitted(self):
        variants = list(adapter.adaptation_variants(self.descriptor))
        self.assertTrue(all(v['phone_sidebar'] is False for v in variants[1:]))
        latest_record = adapter.inspect_client(self.asar, self.state)[0]
        latest = self.planned()
        for variant in variants[1:]:
            with self.subTest(variant=variant):
                old = self.planned(**variant)
                old_record = {**latest_record, 'adaptedSha256': adapter.digest(old)}
                if not variant.get('running_summary', True):
                    old_record['modifiedModules'] = ['sidebar.js']
                self.asar.write_bytes(old)
                receipt = self.state/'client-adapter.json'
                receipt.write_text(json.dumps(old_record))
                record, _, original, needs_update = adapter.inspect_client(self.asar, self.state)
                self.assertEqual(latest_record, record)
                self.assertFalse(original)
                self.assertTrue(needs_update)
                self.assertEqual(old, self.asar.read_bytes())
                # Crash after archive rename, before publishing latest receipt.
                self.asar.write_bytes(latest)
                self.assertFalse(adapter.inspect_client(self.asar, self.state)[3])
                receipt.write_text(json.dumps(latest_record))
                self.assertFalse(adapter.inspect_client(self.asar, self.state)[3])
                self.assertEqual(self.source, self.backup.read_bytes())

    def test_unscoped_overlay_receipt_requires_upgrade(self):
        old = self.planned()
        receipt = adapter.inspect_client(self.asar, self.state)[0]
        self.asar.write_bytes(old)
        (self.state/'client-adapter.json').write_text(json.dumps(receipt))
        self.descriptor['phoneSidebar'][0]['replacements'].append(dict(
            role='chat-only-slot-cache', before='navigation=overlay;', after='navigation=chat;'))
        self.assertEqual(old, self.planned(chat_only=False))
        self.assertIn(b'navigation=chat;', member(self.planned(), 'sidebar.js'))
        self.assertTrue(adapter.inspect_client(self.asar, self.state)[3])
        self.assertEqual(self.source, self.backup.read_bytes())

    def test_bad_fingerprint_anchor_and_forged_receipt_refused(self):
        config = self.descriptor['phoneSidebar'][0]
        for key, value in [('sha256', '0'*64), ('replacements', [dict(role='missing', before='missing', after='overlay')])]:
            with self.subTest(field=key), patch.dict(config, {key: value}):
                with self.assertRaises(ValueError):
                    self.planned()
        self.asar.write_bytes(self.planned()+b'forged')
        with self.assertRaisesRegex(ValueError, 'not reviewed'):
            adapter.inspect_client(self.asar, self.state)

    def test_clients_without_overlay_keep_identical_legacy_plans(self):
        old = copy.deepcopy(self.descriptor)
        old.pop('phoneSidebar')
        adapter.KNOWN[self.sha] = old
        self.assertEqual(list(adapter.legacy_adaptation_variants(old)), list(adapter.adaptation_variants(old)))
        self.assertEqual(self.planned(phone_sidebar=False), self.planned())

    def test_posix_publication_upgrades_a_shipped_cached_archive(self):
        if os.name != 'posix':
            self.skipTest('Production atomic publisher needs POSIX')
        old = copy.deepcopy(self.descriptor)
        old.pop('phoneSidebar')
        adapter.KNOWN[self.sha] = old
        adapter.install(self.asar, self.state)
        adapter.KNOWN[self.sha] = self.descriptor
        self.assertEqual('upgrade-required', adapter.install(self.asar, self.state, True)['clientState'])
        adapter.install(self.asar, self.state)
        self.assertEqual('current', adapter.install(self.asar, self.state)['status'])
        self.assertEqual(self.source, self.backup.read_bytes())


class ReviewedSidebarComponentTests(unittest.TestCase):
    def test_reviewed_component_state_motion_and_stable_layout(self):
        reviewed = Path(os.environ.get('CODEX_SIDEBAR_REVIEW_MODULE',
            ROOT.parent/'builds/codex-1.0.0.6/review/webview.asar/webview/assets/async/925098.c1572e76a5.js'))
        if not reviewed.is_file() or not shutil.which('node'):
            self.skipTest('Optional read-only reviewed JS and Node required')
        descriptor = adapter.KNOWN['1ef627ecd7080bb367bc83edd5d874430c508c4d20b1983a599d4dff6b7e3723']
        original = reviewed.read_bytes()
        self.assertEqual(descriptor['sha256'], hashlib.sha256(original).hexdigest())
        data = original
        for group in ('androidDesktop', 'phoneSidebar'):
            for config in descriptor[group]:
                self.assertEqual(config['sha256'], adapter.digest(original))
                for anchor in config['replacements']:
                    before = anchor['before'].encode()
                    self.assertEqual(1, data.count(before), anchor['role'])
                    data = data.replace(before, anchor['after'].encode(), 1)
        syntax = subprocess.run(['node', '--input-type=module', '--check'], input=data, capture_output=True)
        self.assertEqual(0, syntax.returncode, syntax.stderr.decode())
        result = subprocess.run(['node', str(ROOT/'tests/sidebar-overlay.test.cjs')], input=data,
            capture_output=True)
        self.assertEqual(0, result.returncode, result.stderr.decode())
        print(result.stdout.decode().strip())


if __name__ == '__main__':
    unittest.main()
