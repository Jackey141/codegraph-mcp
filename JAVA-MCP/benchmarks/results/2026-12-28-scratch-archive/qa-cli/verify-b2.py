import subprocess, json, time, urllib.request, urllib.error
ROOT='F:/WWProJect'; JAVA=ROOT+'/临时产物/tools/jdk-21.0.13.1+2/bin/java'
JAR=ROOT+'/JAVA-MCP/target/codegraph-mcp.jar'; BASE=ROOT+'/临时产物/scratch/qa-cli'
DB=BASE+'/.codegraph/graph.db'

def cli(*cmd, cwd=BASE):
    p=subprocess.run([JAVA,'-jar',JAR,*cmd],cwd=cwd,capture_output=True,timeout=90)
    return p.returncode, p.stdout.decode('utf-8','replace'), p.stderr.decode('utf-8','replace')
def check(name, cond, detail=''):
    print(('PASS' if cond else 'FAIL'), name, detail[:180].replace('\n',' | '))
    return bool(cond)
ok=[]
# P2-4 UTF-8
rc,o,e=cli('install','--repo',BASE,'--write-rules','--dry-run')
ok.append(check('P2-4 UTF-8 中文路径回显', rc==0 and '临时产物' in o and '\ufffd' not in o, o[:160]))
rc,o,e=cli('callers','nonexistent_xyz_999')
ok.append(check('P2-4 UTF-8 中文错误', rc==1 and '未找到符号' in o and '\ufffd' not in o, o[:160]))
# P2-13 change --files 评分
p=BASE+'/src/main/java/com/acme/shop/service/OrderService.java'
with open(p,'a',encoding='utf-8') as f: f.write('\n// b2 verify scoring line\n')
rc,o,e=cli('change','--files','src/main/java/com/acme/shop/service/OrderService.java')
try:
    j=json.loads(o); syms=j['changedSymbols']
    ok.append(check('P2-13 --files 评分与口径', rc==0 and len(syms)>0 and any(s['score']>0 for s in syms)
                    and any('整文件模式' in str(s['reasons']) or 'git diff' in str(s['reasons']) for s in syms),
                    str([(s['name'],s['score']) for s in syms])))
except Exception as ex: ok.append(check('P2-13 parse',False,str(ex)+o[:200]))
# M-12 HTTP
srv=subprocess.Popen([JAVA,'-jar',JAR,'serve','--db',DB,'--port','7860','--host','127.0.0.1'],
                     cwd=ROOT+'/JAVA-MCP',stdout=subprocess.PIPE,stderr=subprocess.PIPE)
try:
    time.sleep(2.0)
    def req(path, method='GET'):
        r=urllib.request.Request('http://127.0.0.1:7860'+path,method=method)
        try:
            with urllib.request.urlopen(r,timeout=8) as resp: return resp.status, resp.read().decode('utf-8','replace')
        except urllib.error.HTTPError as e: return e.code, e.read().decode('utf-8','replace')
    for ep in ['/api/coverage','/api/doctor','/api/analysis/coupling','/api/report?format=json','/api/report',
               '/api/change-context?files=src/main/java/com/acme/shop/service/OrderService.java',
               '/api/test-impact?symbol=placeOrder&coverage=@stored']:
        st,b=req(ep); ok.append(check('M-12 '+ep, st==200 and len(b)>20, b[:100]))
    st,b=req('/api/test-impact?symbol=placeOrder&coverage=/etc/passwd')
    ok.append(check('M-12 coverage path rejected', st==400 and '@stored' in b, b[:120]))
finally:
    srv.kill(); srv.wait(timeout=5)
print('SUMMARY', sum(ok),'/',len(ok),'PASS')
