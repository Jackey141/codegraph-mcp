import subprocess, json, sys
JAVA='F:/WWProJect/临时产物/tools/jdk-21.0.13.1+2/bin/java'
JAR='F:/WWProJect/JAVA-MCP/target/codegraph-mcp.jar'
DB='F:/WWProJect/临时产物/scratch/qa-cli/.codegraph/graph.db'
EMPTY='F:/WWProJect/临时产物/scratch/qa-cli/empty.db'
p=subprocess.Popen([JAVA,'-jar',JAR,'mcp','--db',DB],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
def send(o):
    p.stdin.write((json.dumps(o,ensure_ascii=False)+'\n').encode('utf-8')); p.stdin.flush()
def recv():
    line=p.stdout.readline()
    if not line: return None
    try: return json.loads(line.decode('utf-8'))
    except Exception: return {'RAW':line[:200].decode('utf-8','replace')}
send({'jsonrpc':'2.0','id':1,'method':'initialize','params':{'protocolVersion':'2025-06-18','capabilities':{},'clientInfo':{'name':'qa','version':'1'}}})
print('init', recv().get('result',{}).get('serverInfo'))
send({'jsonrpc':'2.0','method':'notifications/initialized'})
cases=[
 ('unknown-tool',{'name':'nope_tool','arguments':{}}),
 ('explore-missing-query',{'name':'explore','arguments':{}}),
 ('callers-missing-symbol',{'name':'callers','arguments':{}}),
 ('callers-unknown-symbol',{'name':'callers','arguments':{'symbol':'no_such_symbol_xyz'}}),
 ('explore-maxTokens-0',{'name':'explore','arguments':{'query':'placeOrder','maxTokens':0}}),
 ('explore-maxTokens-neg',{'name':'explore','arguments':{'query':'placeOrder','maxTokens':-100}}),
 ('affected-bad-coverage',{'name':'affected-tests','arguments':{'symbol':'com.acme.shop.service.OrderService#placeOrder(String,double)','coverage':'F:/no_such_jacoco.xml'}}),
 ('change-context-no-args',{'name':'change-context','arguments':{}}),
 ('overview-empty-db',{'name':'overview','arguments':{}}),
]
for i,(label,params) in enumerate(cases,10):
    send({'jsonrpc':'2.0','id':i,'method':'tools/call','params':params})
    r=recv()
    res=r.get('result') or {}
    text=' '.join(c.get('text','') for c in res.get('content',[]) if c.get('type')=='text')
    print(f"{label:26s} isError={res.get('isError')} len={len(text)} head={text[:180].replace(chr(10),' ')}")
send({'jsonrpc':'2.0','id':99,'method':'resources/read','params':{'uri':'codegraph://skill'}})
r=recv(); c=(r.get('result') or {}).get('contents',[])
print('resource', len(c), [x.get('uri') for x in c], 'textlen', len(c[0].get('text','')) if c else 0)
p.stdin.close()
try: p.wait(timeout=8)
except Exception: p.kill()
err=p.stderr.read().decode('utf-8','replace')
print('stderr tail:', err[-400:].replace('\r',' ').replace('\n',' | '))
