import subprocess, json, os, sys, time, io

ROOT = 'F:/WWProJect'
JAR = ROOT + '/JAVA-MCP/target/codegraph-mcp.jar'
JAVA = ROOT + '/临时产物/tools/jdk-21.0.13.1+2/bin/java'
CWD = ROOT + '/临时产物/scratch/qa-cli'
JACOCO = ROOT + '/JAVA-MCP/src/test/resources/jacoco/jacoco.xml'
PERTEST = ROOT + '/JAVA-MCP/src/test/resources/jacoco/per-test'
TASKS = ROOT + '/JAVA-MCP/benchmarks/tasks/shop.json'

def run(cmd, cwd=CWD, timeout=120):
    t = time.time()
    p = subprocess.run([JAVA, '-jar', JAR] + cmd, cwd=cwd, capture_output=True, timeout=timeout)
    ms = int((time.time() - t) * 1000)
    def dec(b):
        try: return b.decode('utf-8')
        except UnicodeDecodeError: return b.decode('gbk', 'replace')
    out, err = dec(p.stdout), dec(p.stderr)
    parsed = None
    try: parsed = json.loads(out)
    except Exception: pass
    return dict(cmd=' '.join(cmd), rc=p.returncode, ms=ms, stdout=out[:4000], stderr=err[:1200],
                is_json=parsed is not None, json_keys=(list(parsed.keys())[:14] if isinstance(parsed, dict) else None),
                out_len=len(out))

SYM = 'com.acme.shop.service.OrderService#placeOrder(String,double)'
ca = [
 ['version'], ['--help'],
 ['index', '.', '--full'], ['stats'], ['status'],
 ['explore', 'placeOrder'], ['explore', 'place order', '--detail', 'full', '--compact', '--max-tokens', '400', '--no-source'],
 ['explore', 'OrderService', '--limit', '5', '--detail', 'brief'],
 ['callers', SYM], ['callers', SYM, '--depth', '3', '--compact'], ['callers', SYM, '--no-implementations'],
 ['impact', SYM], ['impact', SYM, '--depth', '2', '--compact'],
 ['affected-tests', SYM], ['affected-tests', SYM, '--coverage', JACOCO],
 ['affected-tests', SYM, '--coverage', PERTEST, '--shadow'],
 ['coverage', 'show'], ['coverage', 'import', JACOCO, '--test', 'OrderServiceTest'],
 ['coverage', 'show'], ['coverage', 'clear'], ['coverage', 'show'],
 ['test-impact', 'select', SYM, '--coverage', PERTEST, '--shadow'],
 ['test-impact', 'publish', JACOCO, '--test', 'OrderServiceTest'], ['coverage', 'show'], ['coverage', 'clear'],
 ['cycles'], ['cycles', '--kind', 'types'], ['dead-code'], ['dead-code', '--include-public'],
 ['hotspots'], ['coupling'], ['complexity'], ['overview'],
 ['report'], ['report', '--json'], ['report', '--check'], ['report', '--out', CWD + '/qa-report.md', '--limit', '20'],
 ['bench', '--tasks', TASKS, '--runs', '2', '--compact'],
 ['install', '--dry-run'], ['install', '--client', 'vscode', '--write-rules', '--dry-run'], ['doctor'],
 ['sync'], ['watch', '--interval', '300', '--max-polls', '2'],
]
res = []
for c in ca:
    try:
        r = run(c)
    except subprocess.TimeoutExpired:
        r = dict(cmd=' '.join(c), rc='TIMEOUT', ms=120000, stdout='', stderr='', is_json=False, json_keys=None, out_len=0)
    res.append(r)
    print(f"[{r['rc']}] {r['ms']:6d}ms json={str(r['is_json']):5s} len={r['out_len']:6d}  {' '.join(c)[:110]}")
    if r['rc'] != 0 or (r['stderr'] and 'ERROR' in r['stderr'].upper()):
        print('   STDERR:', r['stderr'][:300].replace('\n', ' | '))
json.dump(res, open(CWD + '/cli-results.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
print('saved', len(res))
