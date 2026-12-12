"""Read-only inputs, isolated real-ASAR upgrade rehearsal; no build/deploy."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import shutil
import tempfile


def load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--previous-adapter', type=Path, required=True)
    parser.add_argument('--official-app', type=Path, required=True)
    parser.add_argument('--official-webview', type=Path, required=True)
    args = parser.parse_args()
    previous = load('sidebar_previous', args.previous_adapter)
    current = load('sidebar_current', Path(__file__).with_name('install-workspace-provider.py'))
    webview_sha = '1ef627ecd7080bb367bc83edd5d874430c508c4d20b1983a599d4dff6b7e3723'
    # Assert that the real shipped Android recipe itself is retained unchanged.
    assert previous.KNOWN[webview_sha]['androidDesktop'] == current.KNOWN[webview_sha]['androidDesktop']
    with tempfile.TemporaryDirectory(prefix='codex-sidebar-migration-') as temporary:
        root = Path(temporary)
        app, webview, state = root/'app.asar', root/'webview.asar', root/'state'
        shutil.copyfile(args.official_app, app)
        shutil.copyfile(args.official_webview, webview)
        old_result = previous.install(app, state)
        old_receipt = (state/'webview/client-adapter.json').read_bytes()
        before = current.install(app, state, True)
        assert before['clientState'] == 'upgrade-required'
        assert before['webview']['clientState'] == 'upgrade-required'
        assert old_receipt == (state/'webview/client-adapter.json').read_bytes()
        result = current.install(app, state)
        after = current.install(app, state, True)
        assert after['clientState'] == after['webview']['clientState'] == 'adapted'
        assert current.install(app, state)['status'] == 'current'
        backup = state/'webview'/f'{webview_sha}.official.asar'
        with backup.open('rb') as stream:
            assert current.stream_digest(stream) == webview_sha
        print(json.dumps(dict(
            previousWebview=old_result['webview']['adaptedSha256'],
            currentWebview=result['webview']['adaptedSha256'],
            officialBackup=webview_sha, oldReceiptAdmitted=True,
            preflight=before['webview']['clientState'], final=after['webview']['clientState'],
            secondInstall='current', isolated=True), indent=2))


if __name__ == '__main__':
    main()
