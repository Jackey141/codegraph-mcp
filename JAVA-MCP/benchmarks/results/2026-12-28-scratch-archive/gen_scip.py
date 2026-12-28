import sqlite3, sys, os

def varint(n):
    out = bytearray()
    while True:
        b = n & 0x7f
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            break
    return bytes(out)

def tag(field, wire): return varint((field << 3) | wire)
def s_field(field, val):
    b = val.encode('utf-8'); return tag(field, 2) + varint(len(b)) + b
def m_field(field, payload): return tag(field, 2) + varint(len(payload)) + payload

def descriptor(key):
    if '#' in key:
        typ, rest = key.split('#', 1)
        m = rest.split('(', 1)[0]
        parts = typ.split('.')
        # package + outer class (assume last part is class)
        owner = '/'.join(parts[:-1]) + ('/' if len(parts) > 1 else '') + parts[-1]
        return owner + '#' + m + '().'
    parts = key.split('.')
    return '/'.join(parts) + '#'

db, out = sys.argv[1], sys.argv[2]
c = sqlite3.connect(db)
docs = {}
for src, dst, line, path in c.execute("select src_key,dst_key,line,file_path from edges where kind='CALLS' order by file_path, line"):
    sym = 'semanticdb maven . . ' + descriptor(dst)
    l0 = line - 1
    rng = tag(1, 2) + varint(len(varint(l0) + varint(0) + varint(1))) + varint(l0) + varint(0) + varint(1)
    occ = rng + s_field(2, sym) + tag(3, 0) + varint(0)
    docs.setdefault(path, []).append(occ)
data = bytearray()
for path, occs in docs.items():
    doc = s_field(1, path) + b''.join(m_field(2, o) for o in occs) + s_field(4, 'java')
    data += m_field(2, doc)
open(out, 'wb').write(bytes(data))
print('docs', len(docs), 'occs', sum(len(v) for v in docs.values()), 'bytes', len(data))
