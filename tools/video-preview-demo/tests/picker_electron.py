"""Drive the APK's ARM64 Electron page. A separate Java/Android host owns the picker directory and replies."""
import argparse,base64,hashlib,http.client,json,os,secrets,signal,socket,struct,subprocess,tempfile,time,urllib.parse,zipfile
from pathlib import Path

class CDP:
    def __init__(self,url):
        u=urllib.parse.urlsplit(url);assert u.hostname in ('127.0.0.1','localhost')
        self.s=socket.create_connection((u.hostname,u.port),timeout=10);key=base64.b64encode(os.urandom(16)).decode()
        self.s.sendall((f'GET {u.path} HTTP/1.1\r\nHost: 127.0.0.1:{u.port}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n').encode())
        self.f=self.s.makefile('rb');status=self.f.readline();assert b' 101 ' in status,status
        headers=[]
        while (line:=self.f.readline()) not in (b'\r\n',b''):headers.append(line)
        expected=base64.b64encode(hashlib.sha1((key+'258EAFA5-E914-47DA-95CA-C5AB0DC85B11').encode()).digest())
        assert any(expected in line for line in headers);self.i=0
    def send(self,data,op=1):
        mask=os.urandom(4);n=len(data);header=bytes([128|op,128|(n if n<126 else 126 if n<65536 else 127)])
        self.s.sendall(header+(b'' if n<126 else struct.pack('>H',n) if n<65536 else struct.pack('>Q',n))+mask+bytes(b^mask[i%4] for i,b in enumerate(data)))
    def recv(self):
        while True:
            h=self.f.read(2)
            if len(h)!=2:raise EOFError('CDP closed')
            op=h[0]&15;n=h[1]&127
            if n==126:n=struct.unpack('>H',self.f.read(2))[0]
            elif n==127:n=struct.unpack('>Q',self.f.read(8))[0]
            assert n<4*1024*1024 and not h[1]&128
            data=self.f.read(n)
            if op==9:self.send(data,10);continue
            if op==8:raise EOFError('CDP closed')
            if op==1:return json.loads(data)
    def js(self,expr):
        self.i+=1;self.send(json.dumps(dict(id=self.i,method='Runtime.evaluate',params=dict(expression=expr,returnByValue=True,awaitPromise=True))).encode())
        while True:
            r=self.recv()
            if r.get('id')!=self.i:continue
            if 'error' in r or 'exceptionDetails' in r.get('result',{}):raise ValueError(str(r)[:1000])
            return r['result']['result'].get('value')
    def wait(self,expr):
        until=time.monotonic()+25
        while time.monotonic()<until:
            if self.js(expr):return
            time.sleep(.12)
        raise AssertionError((expr,self.js("document.querySelector('#feedback')?.textContent")))

def main():
    arg=argparse.ArgumentParser();arg.add_argument('case',type=Path);args=arg.parse_args()
    work=args.case.resolve();cfg=json.loads((work/'fixture.json').read_text())
    local=Path(cfg['root']).resolve();wire=Path(cfg['wire']).resolve()
    root=Path(os.environ['PICKER_ROOTFS']);apk=Path(os.environ['PICKER_TEST_APK']);session=work/'session';session.mkdir()
    tmp=work/'tmp';tmp.mkdir()
    for n in ('home','xdg','shm','picker-rpc'):(tmp/n).mkdir(mode=0o700)
    projection=work/'root';projection.mkdir();mounts=[]
    with zipfile.ZipFile(apk) as z:
        for n in ('preview.asar','session.py','picker.html','picker-page.js'):(session/n).write_bytes(z.read('assets/'+n))
        for line in z.read('assets/engine-paths.txt').decode().splitlines():
            name,arrow,target=line.partition(' -> ');src=root/name;dest=projection/name;dest.parent.mkdir(parents=True,exist_ok=True)
            if arrow:dest.symlink_to(target)
            else:
                assert src.exists(),name
                if src.is_dir():dest.mkdir(exist_ok=True)
                else:dest.touch()
                mounts+=['--ro-bind',str(src),'/'+name]
    for n in ('dev','proc','sys','tmp','preview','home','run','var/lib/dbus','usr/lib/chatgpt/resources',str(local).lstrip('/')):
        (projection/n).mkdir(parents=True,exist_ok=True)
    (projection/'usr/lib/chatgpt/resources/app.asar').touch()
    display=next(f':{d}' for d in range(95,150) if not Path(f'/tmp/.X11-unix/X{d}').exists())
    auth=work/'xauth';auth.touch(mode=0o600);subprocess.run(['xauth','-f',auth,'add',display,'MIT-MAGIC-COOKIE-1',secrets.token_hex(16)],check=True)
    with socket.socket() as bound:bound.bind(('127.0.0.1',0));port=bound.getsockname()[1]
    display_server=subprocess.Popen(['Xvfb',display,'-screen','0','600x920x24','-nolisten','tcp','-auth',str(auth)],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    child=None
    try:
        # Use the packaged launcher arguments; the loopback control port exists only in this host test.
        entry="import sys,os;sys.path.insert(0,'/preview');from session import launch_args;a,e=launch_args('-','picker');os.execve(a[0],a+['--remote-debugging-address=127.0.0.1','--remote-debugging-port="+str(port)+"'],e)"
        cmd=['bwrap','--die-with-parent','--unshare-user','--uid','0','--gid','0','--unshare-pid','--ro-bind',str(projection),'/',*mounts,
             '--dev','/dev','--proc','/proc','--ro-bind','/sys','/sys','--bind',str(tmp),'/tmp','--bind',str(tmp/'shm'),'/dev/shm',
             '--ro-bind','/tmp/.X11-unix','/tmp/.X11-unix','--ro-bind',str(auth),'/tmp/auth','--bind',str(wire),'/tmp/picker-rpc',
             '--bind',str(local),str(local),'--bind',str(session),'/preview','--ro-bind',str(session/'preview.asar'),'/usr/lib/chatgpt/resources/app.asar',
             '--chdir','/tmp','/usr/bin/env','-i','PATH=/usr/bin:/bin','DISPLAY='+display,'XAUTHORITY=/tmp/auth','HOME=/tmp/home','TMPDIR=/tmp',
             'XDG_RUNTIME_DIR=/tmp/xdg','LANG=C.UTF-8','QEMU_CPU=cortex-a76','PICKER_ROOTS='+json.dumps([str(local)]),
             '/usr/bin/dbus-run-session','--','/usr/bin/python3','-B','-c',entry]
        with (work/'electron.log').open('w') as log:
            child=subprocess.Popen(cmd,stdout=log,stderr=subprocess.STDOUT,start_new_session=True)
            end=time.monotonic()+140;tab=None
            while time.monotonic()<end and child.poll() is None:
                try:
                    h=http.client.HTTPConnection('127.0.0.1',port,timeout=2);h.request('GET','/json/list')
                    targets=json.loads(h.getresponse().read());h.close()
                    tab=next((x for x in targets if x.get('type')=='page' and x.get('url')=='file:///preview/picker.html'),None)
                    if tab and (session/'ready').exists():break
                except (OSError,ValueError):pass
                if (session/'error.txt').exists():raise RuntimeError((session/'error.txt').read_text())
                time.sleep(.3)
            if not tab or not (session/'ready').exists():
                raise RuntimeError('Electron picker did not get ready: '+(work/'electron.log').read_text(errors='replace')[-1600:])
            c=CDP(tab['webSocketDebuggerUrl']);c.wait("typeof window.pickerDemo?.project==='function'")
            tag=lambda i:"document.getElementById('"+i+"')"
            click=lambda i:c.js(tag(i)+'.click()')
            c.js(tag('draft')+".value='保留这段草稿 + abc';"+tag('draft')+".dispatchEvent(new Event('input'));true")
            click('project');c.wait(tag('projectName')+".textContent==='示例项目' && !"+tag('project')+'.disabled')
            project=c.js(tag('projectPath')+'.textContent');assert project==str(local/'示例项目'),project
            click('plus');click('pickRefs');c.wait("document.querySelectorAll('.chip').length===2")
            refs=c.js("Array.from(document.querySelectorAll('.chip'),n=>[n.dataset.kind,n.dataset.path])")
            assert sorted(refs)==sorted([['file',project+'/README.md'],['folder',project+'/src']]),refs
            click('plus');click('pickRefs');c.wait(tag('feedback')+".textContent.includes('草稿和引用已保留')")
            click('project');c.wait(tag('feedback')+".textContent.includes('项目保持原样')")
            assert c.js(tag('draft')+'.value')=='保留这段草稿 + abc'
            assert c.js(tag('projectPath')+'.textContent')==project and c.js("document.querySelectorAll('.chip').length")==2
            click('verify');c.wait(tag('feedback')+".textContent.includes('Android 已从项目原目录读回')")
            proof=list((local/'示例项目').glob('Codex-Demo-*.txt'));assert len(proof)==1
            assert proof[0].read_text()=='Codex Demo\n'+proof[0].stem.removeprefix('Codex-Demo-')+'\n'
            result=dict(apkSha256=hashlib.sha256(apk.read_bytes()).hexdigest(),electron='shipped ARM64 executable under QEMU/X11',
                        host=cfg['host'],projectDirectory=True,mixedKinds=[x[0] for x in refs],draftPreserved=True,
                        cancelProject=True,cancelReferences=True,originalWriteReadBack=True)
            (work/'passed.json').write_text(json.dumps(result,indent=2)+'\n');print(json.dumps(result),flush=True)
    finally:
        if child and child.poll() is None:
            os.killpg(child.pid,signal.SIGTERM)
            try:child.wait(6)
            except subprocess.TimeoutExpired:os.killpg(child.pid,signal.SIGKILL);child.wait()
        display_server.terminate();display_server.wait(5)
if __name__=='__main__':main()
