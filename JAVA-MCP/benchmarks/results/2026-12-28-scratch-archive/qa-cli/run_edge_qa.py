import subprocess, json, os, shutil, time
ROOT='F:/WWProJect'; JAR=ROOT+'/JAVA-MCP/target/codegraph-mcp.jar'
JAVA=ROOT+'/临时产物/tools/jdk-21.0.13.1+2/bin/java'
BASE=ROOT+'/临时产物/scratch/qa-cli'
DB=BASE+'/.codegraph/graph.db'
SYM='com.acme.shop.service.OrderService#placeOrder(String,double)'

# 准备隔离场景目录
EMPTY=BASE+'/empty-repo'; os.makedirs(EMPTY+'/src',exist_ok=True)
SPACE=BASE+'/repo with space'; os.makedirs(SPACE+'/src/demo',exist_ok=True)
BROKEN=BASE+'/broken-repo'; os.makedirs(BROKEN+'/src/demo',exist_ok=True)
open(SPACE+'/src/demo/Hello.java','w',encoding='utf-8').write('package demo; public class Hello { public void hi(){} public void caller(){ hi(); } }\n')
open(BROKEN+'/src/demo/Bad.java','w',encoding='utf-8').write('package demo; public class Bad { void oops( { }\n')
open(BASE+'/corrupt.db','wb').write(b'not a sqlite database at all')
open(BASE+'/bad-coverage.xml','w',encoding='utf-8').write('<report><invalid')

def run(cmd, cwd=BASE, timeout=90):
    t=time.time()
    try:
        p=subprocess.run([JAVA,'-jar',JAR]+cmd,cwd=cwd,capture_output=True,timeout=timeout)
        ms=int((time.time()-t)*1000)
        def dec(b):
            try: return b.decode('utf-8')
            except UnicodeDecodeError: return b.decode('gbk','replace')
        return dict(cmd=' '.join(cmd),cwd=os.path.basename(cwd),rc=p.returncode,ms=ms,out=dec(p.stdout)[:1500],err=dec(p.stderr)[:600])
    except subprocess.TimeoutExpired:
        return dict(cmd=' '.join(cmd),cwd=os.path.basename(cwd),rc='TIMEOUT',ms=timeout*1000,out='',err='')

cases=[
 ([], BASE), (['bogus-cmd'], BASE), (['stats','--bogus'], BASE),
 (['explore','placeOrder','--db',BASE+'/nodb/none.db'], BASE),
 (['stats','--db',BASE+'/corrupt.db'], BASE),
 (['index','--resolver','bogus',EMPTY], BASE),
 (['index',EMPTY,'--db',EMPTY+'/.codegraph/graph.db'], BASE),
 (['stats','--db',EMPTY+'/.codegraph/graph.db'], BASE),
 (['explore','anything','--db',EMPTY+'/.codegraph/graph.db'], BASE),
 (['sync','--db',EMPTY+'/.codegraph/graph.db'], BASE),
 (['doctor','--repo',EMPTY,'--db',EMPTY+'/.codegraph/graph.db'], BASE),
 (['report','--db',EMPTY+'/.codegraph/graph.db'], BASE),
 (['index',SPACE,'--db',SPACE+'/.codegraph/graph.db'], BASE),
 (['explore','hi','--db',SPACE+'/.codegraph/graph.db'], BASE),
 (['index',BROKEN,'--db',BROKEN+'/.codegraph/graph.db'], BASE),
 (['stats','--db',BROKEN+'/.codegraph/graph.db'], BASE),
 (['explore','placeOrder','--detail','bogus'], BASE),
 (['explore','placeOrder','--max-tokens','0'], BASE),
 (['explore','placeOrder','--max-tokens','-5'], BASE),
 (['callers',SYM,'--depth','-1'], BASE),
 (['impact',SYM,'--depth','0'], BASE),
 (['cycles','--kind','bogus'], BASE),
 (['install','--client','bogus','--dry-run'], BASE),
 (['report','--check','--min-exact-ratio','2.0'], BASE),
 (['report','--check','--max-unresolved','0'], BASE),
 (['coverage','import',BASE+'/bad-coverage.xml'], BASE),
 (['affected-tests',SYM,'--coverage','@stored'], BASE),
 (['change','--base','no_such_ref_999'], BASE),
]
res=[]
for cmd,cwd in cases:
    r=run(cmd,cwd); res.append(r)
    out=(r['out'] or r['err']).strip().replace('\r',' ').replace('\n',' | ')[:180]
    print(f"[{str(r['rc']):7s}] {r['ms']:5d}ms {r['cwd']:12s} {' '.join(cmd)[:70]:72s} -> {out}")
json.dump(res,open(BASE+'/edge-results.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
print('saved',len(res))
