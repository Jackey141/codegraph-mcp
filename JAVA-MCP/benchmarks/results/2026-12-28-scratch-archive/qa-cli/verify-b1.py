import subprocess, json, os, time, urllib.request, urllib.error, io

ROOT='F:/WWProJect'
JAVA=ROOT+'/临时产物/tools/jdk-21.0.13.1+2/bin/java'
JAR=ROOT+'/JAVA-MCP/target/codegraph-mcp.jar'
BASE=ROOT+'/临时产物/scratch/qa-cli'
DB=BASE+'/.codegraph/graph.db'

def cli(*cmd, cwd=BASE):
    p=subprocess.run([JAVA,'-jar',JAR,*cmd],cwd=cwd,capture_output=True,timeout=90)
    def dec(b):
        try: return b.decode('utf-8')
        except UnicodeDecodeError: return b.decode('gbk','replace')
    return p.returncode, dec(p.stdout), dec(p.stderr)

def check(name, cond, detail=''):
    print(('PASS' if cond else 'FAIL'), name, detail[:160].replace('\n',' | '))
    return bool(cond)

ok=[]
# P2-1 / M-13
rc,o,e=cli('stats','--bogus'); ok.append(check('P2-1 unknown option rc=2', rc==2 and '未知选项 --bogus' in e, e))
rc,o,e=cli('explore','a','--max-tokens','0'); ok.append(check('P2-1 max-tokens 0 rc=2', rc==2 and '100..100000' in e, e))
rc,o,e=cli('callers','a','--depth','-1'); ok.append(check('P2-1 depth -1 rc=2', rc==2 and '0..10' in e, e))
rc,o,e=cli('explore','--help'); ok.append(check('M-13 subcommand help', rc==0 and 'explore <query>' in o, o[:120]))
# P2-2 CLI
rc,o,e=cli('callers','nonexistent_xyz_999'); ok.append(check('P2-2 CLI unknown symbol rc=1', rc==1 and '未找到符号' in o, o[:120]))
rc,o,e=cli('change','--base','no_such_ref_999'); ok.append(check('P2-2 CLI bad ref rc=1', rc==1 and 'error' in o, o[:120]))
# P2-3
rc,o,e=cli('stats','--db',BASE+'/corrupt.db'); ok.append(check('P2-3 corrupt db friendly', rc==2 and '重新执行 codegraph index' in e and 'IllegalStateException' not in e, e))
# P2-10 / M-8
rc,o,e=cli('doctor','--repo',BASE+'/empty-repo','--db',BASE+'/empty-repo/.codegraph/graph.db')
try:
    j=json.loads(o); cov=[c for c in j['checks'] if c['name']=='coverageData']
    ok.append(check('P2-10 empty graph doctor ok=false', j['ok'] is False, str(j['summary'])))
    ok.append(check('M-8 coverageData check', len(cov)==1 and cov[0]['level']=='warn', str(cov)))
except Exception as ex: ok.append(check('P2-10/M-8 parse', False, str(ex)))
rc,o,e=cli('coverage','import',ROOT+'/JAVA-MCP/src/test/resources/jacoco/jacoco.xml')
rc,o,e=cli('doctor','--repo',BASE)
try:
    j=json.loads(o); cov=[c for c in j['checks'] if c['name']=='coverageData'][0]
    ok.append(check('M-8 coverageData ok after import', cov['level']=='ok', str(cov)))
except Exception as ex: ok.append(check('M-8 coverageData after import', False, str(ex)))
# P2-11
rc,o,e=cli('watch','--interval','50','--max-polls','2')
ok.append(check('P2-11 watch events', rc==0 and '"watch-start"' in o and '"watch-stop"' in o, o[:200]))
# P2-12
p=BASE+'/src/main/java/com/acme/shop/service/OrderService.java'
with open(p,'a',encoding='utf-8') as f: f.write('\n// b1 verify line\n')
rc,o,e=cli('change','--markdown')
ok.append(check('P2-12 markdown L-line', rc==0 and '[[' not in o and 'L33' in o, o[:300].replace('\n',' | ')))
# P2-14
rc,o,e=cli('explore','anything','--db',BASE+'/empty-repo/.codegraph/graph.db')
try:
    j=json.loads(o); ok.append(check('P2-14 empty explore nextSteps', 'codegraph index' in str(j['nextSteps'][0]), str(j['nextSteps'])))
except Exception as ex: ok.append(check('P2-14 parse', False, str(ex)))
# P2-15
rc,o,e=cli('coverage','import',BASE+'/bad-coverage.xml')
ok.append(check('P2-15 bad XML hint', rc==2 and 'bad-coverage.xml' in e and 'mvn jacoco:report' in e, e))
# P2-18 start.cmd
r=subprocess.run(['cmd.exe','/c',ROOT.replace('/','\\')+'\\Start\\start.cmd','install','--dry-run'],cwd=BASE,capture_output=True)
out=r.stdout.decode('gbk','replace')
ok.append(check('P2-18 start.cmd install no-arg', r.returncode==0 and '"dryRun": true' in out, out[:150]))
r=subprocess.run(['cmd.exe','/c',ROOT.replace('/','\\')+'\\Start\\start.cmd','index',BASE.replace('/','\\')+'\\repo with space','--full','--resolver','auto','--classpath','x','--scip','none.scip'],cwd=BASE,capture_output=True)
out=(r.stdout+r.stderr).decode('gbk','replace')
ok.append(check('P2-18 start.cmd >7 params', r.returncode==0 and '"filesIndexed": 1' in out, out[:220]))
# C-9
s=subprocess.run(['bash','-c','cd '+ROOT+'/dist && for f in *.sha256; do sha256sum -c "$f" >/dev/null || exit 1; done'],capture_output=True)
ok.append(check('C-9 all sha256 relative & valid', s.returncode==0, s.stderr.decode('utf-8','replace')))

# HTTP + Web (P2-5/6/2-HTTP/9)
srv=subprocess.Popen([JAVA,'-jar',JAR,'serve','--db',DB,'--web',ROOT+'/web','--port','7860','--host','127.0.0.1'],
                     cwd=ROOT+'/JAVA-MCP',stdout=subprocess.PIPE,stderr=subprocess.PIPE)
try:
    time.sleep(2.0)
    def req(path, method='GET'):
        r=urllib.request.Request('http://127.0.0.1:7860'+path,method=method)
        try:
            with urllib.request.urlopen(r,timeout=8) as resp: return resp.status, resp.headers, resp.read().decode('utf-8','replace')
        except urllib.error.HTTPError as e: return e.code, e.headers, e.read().decode('utf-8','replace')
    st,h,b=req('/api/stats','OPTIONS'); ok.append(check('P2-5 OPTIONS CORS', st==204 and h.get('Access-Control-Allow-Origin')=='*', str(st)))
    st,h,b=req('/api/stats','POST'); ok.append(check('P2-5 405 CORS', st==405 and h.get('Access-Control-Allow-Origin')=='*', str(st)))
    st,h,b=req('/api/health','HEAD'); ok.append(check('P2-5 HEAD 200', st==200 and b=='', str(st)))
    st,h,b=req('/api/graph?q=placeOrder&depth=-1'); ok.append(check('P2-6 depth -1 -> 400', st==400 and 'depth' in b, b[:120]))
    st,h,b=req('/api/graph?q=placeOrder&limit=999999'); ok.append(check('P2-6 limit 999999 -> 400', st==400 and 'limit' in b, b[:120]))
    st,h,b=req('/api/callers?symbol=nonexistent_xyz_999'); ok.append(check('P2-2 HTTP unknown symbol -> 404', st==404 and '未找到符号' in b and 'hint' in b, b[:160]))
finally:
    srv.kill(); srv.wait(timeout=5)
print('SUMMARY', sum(ok), '/', len(ok), 'PASS')
