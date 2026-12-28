import hashlib
import os
import sys
import zipfile

DIST = r"f:\WWProJect\dist"
ZIPS = ["codegraph-mcp-0.8.1.zip", "codegraph-mcp-0.8.1-jre.zip"]
DISK_JAR = r"f:\WWProJect\JAVA-MCP\target\codegraph-mcp.jar"

ok = True


def md5(data):
    return hashlib.md5(data).hexdigest()


with open(DISK_JAR, "rb") as f:
    disk_jar_md5 = md5(f.read())
print("disk jar md5:", disk_jar_md5, os.path.getsize(DISK_JAR))

for name in ZIPS:
    path = os.path.join(DIST, name)
    with open(path, "rb") as f:
        digest = hashlib.sha256(f.read()).hexdigest()
    print(f"\n{name} bytes={os.path.getsize(path)} sha256={digest}")
    with open(path + ".sha256", "w", encoding="utf-8", newline="\n") as f:
        f.write(f"{digest} *{name}\n")
    with zipfile.ZipFile(path) as z:
        bad = z.testzip()
        print("  testzip:", bad)
        ok &= bad is None
        names = z.namelist()
        print("  entries:", len(names))
        flag_ok = True
        for n in names:
            if any(ord(c) > 127 for c in n):
                info = z.getinfo(n)
                flagged = bool(info.flag_bits & 0x800)
                print(f"  utf8 name: {n} (flag={flagged})")
                flag_ok &= flagged
        ok &= flag_ok
        jars = [n for n in names if n.endswith("/JAVA-MCP/target/codegraph-mcp.jar")]
        if jars:
            jar_md5 = md5(z.read(jars[0]))
            print("  inner jar md5:", jar_md5, "match=", jar_md5 == disk_jar_md5)
            ok &= jar_md5 == disk_jar_md5

print("\nRESULT:", "OK" if ok else "FAIL")
sys.exit(0 if ok else 1)
