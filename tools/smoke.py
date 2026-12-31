"""Offline developer test. Runs OMP from alpine.opm under qemu-aarch64 on Linux.
Does not emulate the Android platform, its security policy or PRoot.
"""
import gzip
import hashlib
import json
import os
import socket
from pathlib import Path
import subprocess
import struct
import tempfile
import threading
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer

assets=Path(__file__).resolve().parents[1]/'app/src/main/assets'

def unpack(root):
    sha=hashlib.sha256()
    with (assets/'alpine.opm').open('rb') as f:
        for buf in iter(lambda:f.read(1024*1024),b''):
            sha.update(buf)
    assert sha.hexdigest()==(assets/'image.sha256').read_text().strip()
    links=[]
    with gzip.open(assets/'alpine.opm','rb') as f:
        magic,count,remaining=struct.unpack('>IIQ',f.read(16))
        assert magic==0x4f4d5031 and 0<count<100000
        for _ in range(count):
            kind,n,size=struct.unpack('>cHI',f.read(7))
            name=Path(f.read(n).decode())
            assert not name.is_absolute() and '..' not in name.parts
            out=root/name
            out.parent.mkdir(parents=True,exist_ok=True)
            remaining-=size
            if kind==b'L':
                links.append((out,f.read(size).decode()))
            elif kind==b'D':
                out.mkdir(exist_ok=True)
            else:
                assert kind in (b'F',b'X')
                with out.open('wb') as h:
                    while size:
                        data=f.read(min(131072,size))
                        if not data:
                            raise EOFError
                        h.write(data)
                        size-=len(data)
                if kind==b'X':
                    out.chmod(0o755)
        assert not remaining
    for dest,target in links:
        if target.startswith('/'):
            target=os.path.relpath(root/target[1:],dest.parent)
        assert os.path.commonpath([root,os.path.abspath(dest.parent/target)])==str(root)
        dest.symlink_to(target)

class Provider(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header('Content-type','application/json')
        self.end_headers()
        self.wfile.write(b'{"data":[{"id":"pocket-test","object":"model"}]}')

    def do_POST(self):
        self.server.requests+=1
        body=json.loads(self.rfile.read(int(self.headers['content-length'])))
        done=body['messages'][-1].get('role')=='tool'
        if done and not self.server.reset:
            # Drop the connection after the approved write. OMP must retry only
            # this provider call, with the original tool result still in context.
            self.server.reset=body['messages']
            self.connection.setsockopt(socket.SOL_SOCKET,socket.SO_LINGER,struct.pack("ii",1,0))
            self.close_connection=True
            return
        if self.server.reset:
            self.server.recovered=body['messages']==self.server.reset
        self.send_response(200)
        self.send_header('Content-Type','text/event-stream')
        self.end_headers()
        fn={'name':'write','arguments':json.dumps({'path':'hello.txt','content':'Hello world'})}
        delta={'role':'assistant','content':'Done'} if done else {
            'role':'assistant','tool_calls':[{'index':0,'id':'call_demo','type':'function','function':fn}]}
        choice={'index':0,'delta':delta,'finish_reason':None}
        chunk={'id':'chatcmpl-demo','object':'chat.completion.chunk','created':1711123221,
               'model':'pocket-test','choices':[choice]}
        self.wfile.write(('data: '+json.dumps(chunk)+'\n\n').encode())
        choice.update(delta={},finish_reason='stop' if done else 'tool_calls')
        self.wfile.write(('data: '+json.dumps(chunk)+'\n\ndata: [DONE]\n\n').encode())

def run(temp,server):
    root,home,work=temp/'root',temp/'home',temp/'work'
    home.mkdir()
    work.mkdir()
    unpack(root)
    prefix=[os.environ.get('QEMU','qemu-aarch64'),'-L',str(root)]
    provider={'auth':'none','api':'openai-completions','baseUrl':'http://127.0.0.1:%s/v1'%server.server_port,
              'models':[{'id':'pocket-test','name':'pocket-test','reasoning':False,'contextWindow':65536,'maxTokens':8192}]}
    cfg=home/'.omp/agent'
    cfg.mkdir(parents=True)
    (cfg/'models.yml').write_text(json.dumps({'providers':{'pocket-local':provider}}))
    session=home/'chats/one'
    session.mkdir(parents=True)
    env={'HOME':str(home),'PATH':'/usr/bin:/bin','LANG':'C.UTF-8','PI_DISABLE_WARM_PYTHON':'1'}
    args=['--mode','rpc-ui','--no-title','--offline','--no-extensions','--no-lsp','--no-pty','--no-context-files',
          '--no-rules','--session-id','a7b25dbe-b43a-4b68-a64a-6e9a1f347d01','--session-dir',str(session),
          '--model','pocket-local/pocket-test','--no-tools','--tools','read,grep,glob,ask,write,edit,bash',
          '--approval-mode','always-ask']
    server.requests=0
    server.reset=None
    server.recovered=False
    proc=subprocess.Popen([*prefix,str(root/'usr/local/bin/omp'),*args],cwd=work,env=env,
                          stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
    timer=threading.Timer(240,proc.kill)
    timer.start()
    def send(data):
        proc.stdin.write(json.dumps(data)+'\n')
        proc.stdin.flush()
    approved=completed=False
    writes=0
    try:
        for raw in proc.stdout:
            a=json.loads(raw)
            t=a.get('type')
            if t=='ready':
                send({'type':'prompt','id':'turn','message':'Write hello.txt'})
            elif t=='response':
                assert a['success'],a
            elif t=='extension_ui_request':
                assert not (work/'hello.txt').exists()
                assert a.get('approval') and a['method']=='select' and 'Approve' in a['options']
                assert 'hello.txt' in a['title'] and 'Hello world' in a['title']
                send({'type':'extension_ui_response','id':a['id'],'value':'Approve'})
                approved=True
            elif t=='tool_execution_start' and a['toolName']=='write':
                writes+=1
            elif t=='prompt_result':
                assert a['status']=='completed'
                completed=True
                if a.get('sessionSettled'):
                    proc.stdin.close()
            elif t=='session_settled' and not proc.stdin.closed:
                proc.stdin.close()
        assert proc.wait()==0 and approved and completed
        assert server.requests==3 and server.recovered and writes==1,(server.requests,server.recovered,writes)
        assert (work/'hello.txt').read_text()=='Hello world'
        assert list(session.rglob('*.jsonl'))
        print('OK: ARM64 OMP, approval, one write, provider reconnect, session, exit')
    finally:
        timer.cancel()
        if proc.poll() is None:
            proc.kill()
            proc.wait()

if __name__=='__main__':
    with tempfile.TemporaryDirectory() as t,ThreadingHTTPServer(('127.0.0.1',0),Provider) as server:
        threading.Thread(target=server.serve_forever,daemon=True).start()
        run(Path(t),server)
        server.shutdown()
