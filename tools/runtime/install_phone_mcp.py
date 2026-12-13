"""Register APK-owned Android MCP servers through the official config editor."""
import json
import os
import re
from pathlib import Path, PurePosixPath
import tomllib
from codex_phone_profile import write_official_config

DESKTOP_REPL = re.compile(
    r'/usr/(?:lib/chatgpt|local/lib/codex/desktops/[0-9]+(?:\.[0-9]+)+-[0-9a-f]{16})'
    r'/resources/cua_node/bin/node_repl')
SHARE=PurePosixPath('/usr/local/share/codex')
PLUGIN=PurePosixPath('plugins/codex-android')
DEVICE_SCRIPT=PLUGIN/'scripts/server.py'
RELAY=str(SHARE/PLUGIN/'scripts/phone_relay.py')
SKILL=str(SHARE/PLUGIN/'skills/phone/SKILL.md')
SERVER={'command':'/usr/bin/python3','args':['-I','-B',RELAY],
        'startup_timeout_sec':15,'tool_timeout_sec':660,'enabled':True}

def server_for(env):
    tools=env.get('CODEX_TOOLS_DIR')
    if not tools: return SERVER
    root=Path(tools)
    if env.get('CODEX_TERMUX') == '1':
        prefix=Path(env['CODEX_TERMUX_PREFIX'])
        if not prefix.is_absolute() or not (prefix/'bin/python3').is_file():
            raise ValueError('Embedded Termux Python is unavailable')
        physical=root.parent/'debian'
        return {**SERVER, 'command':str(prefix/'bin/python3'),
                'args':['-I','-B',str(physical/RELAY.lstrip('/')),str(root/'phone-bridge.json')],
                'cwd':str(root), 'env':{'PYTHONDONTWRITEBYTECODE':'1'}}
    raise ValueError('Android MCP requires the embedded Termux runtime')

def prepare(env=None):
    env=dict(os.environ if env is None else env)
    home=Path(env.get('CODEX_HOME') or str(Path(env['HOME'])/'.codex'))
    home.mkdir(parents=True,exist_ok=True)
    path=home/'config.toml'
    before=tomllib.loads(path.read_text(encoding='utf-8')) if path.exists() else {}
    phone=server_for(env)
    tools=env.get('CODEX_TOOLS_DIR')
    native_share=(PurePosixPath(tools).parent/'debian'/SHARE.relative_to('/')) if tools else SHARE
    device_share=SHARE
    if phone['command'] != SERVER['command']:
        device_share=native_share
    device={**phone, 'args':['-I','-B',str(device_share/DEVICE_SCRIPT),
                            str(device_share/'android-bridge.json')], 'tool_timeout_sec':165}
    servers=before.get('mcp_servers',{})
    expected_servers={**servers, 'phone':phone}
    # Only remove registrations pointing into an APK-managed desktop. The
    # normal artifact_session override is transient and needs no config edit.
    if env.get('CODEX_TERMUX') == '1':
        for name in ('node_repl', 'artifact_session'):
            command = servers.get(name, {}).get('command')
            if isinstance(command, str) and DESKTOP_REPL.fullmatch(command):
                expected_servers.pop(name, None)
    existing=servers.get('codex_android')
    managed_scripts={str(share/DEVICE_SCRIPT) for share in (SHARE,native_share)}
    if existing is None or any(path in managed_scripts for path in existing.get('args', [])):
        if existing is not None and existing.get('enabled') is False:
            device['enabled']=False
        expected_servers['codex_android']=device
    edits=[{'keyPath':'mcp_servers.'+name,'value':expected_servers.get(name),'mergeStrategy':'replace'}
           for name in sorted(servers.keys() | expected_servers.keys())
           if servers.get(name) != expected_servers.get(name)]
    if edits:
        write_official_config(None,executable=env.get('CODEX_CLI_PATH', '/usr/lib/chatgpt/resources/codex'),env=env,edits=edits)
        after=tomllib.loads(path.read_text(encoding='utf-8'))
        expected={**before,'mcp_servers':expected_servers}
        if after != expected: raise RuntimeError('Android MCP config write changed unrelated settings')
    target=home/'skills/codex-phone/SKILL.md'
    contents=Path(SKILL).read_bytes()
    target.parent.mkdir(parents=True,exist_ok=True)
    if not target.exists() or target.read_bytes()!=contents:
        temp=target.with_suffix('.next');temp.write_bytes(contents);temp.replace(target)
    return {'phoneMcp':'registered','androidMcp':'registered','skill':'installed'}

if __name__=='__main__': print(json.dumps(prepare()))
