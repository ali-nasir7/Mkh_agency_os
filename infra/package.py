"""Builds a clean release archive for uploading to the VPS without GitHub (run from Windows or Linux).

    python infra/package.py            -> ../mkh-agency-os-release-<UTC stamp>.tar.gz

Contains exactly the files git would track (.gitignore excludes .env, .env.prod, application-local.yml,
node_modules, build output), text files converted to LF so scripts run on Linux, plus a RELEASE stamp.
Refuses to finish if the archive contains a secret file or any secret value from .env.prod / local config.
"""
import io, os, re, subprocess, sys, tarfile, time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEXT = re.compile(r'(\.(sh|py|yml|yaml|json|ts|tsx|js|mjs|cjs|css|html|md|sql|java|xml|txt|properties|svg|example)|Dockerfile|Caddyfile|\.gitignore|\.gitattributes|\.dockerignore)$')
FORBIDDEN_NAMES = re.compile(r'(^|/)(\.env|\.env\.prod|\.env\.local|application-local\.yml)$')

def files():
    out = subprocess.run(['git', 'ls-files', '--cached', '--others', '--exclude-standard', '-z'], cwd=ROOT, capture_output=True, check=True).stdout
    return sorted(f for f in out.decode('utf-8').split('\0') if f and os.path.isfile(os.path.join(ROOT, f)))

def secret_values():
    vals = set()
    pairs = [('.env.prod', r'^([A-Z_]+)=(.*)$'), ('.env', r'^([A-Z_]+)=(.*)$'), ('backend/.env', r'^([A-Z_]+)=(.*)$'),
             ('backend/config/application-local.yml', r"^([A-Z_]+): '(.*)'$")]
    for path, pat in pairs:
        p = os.path.join(ROOT, path)
        if not os.path.exists(p):
            continue
        for line in open(p, encoding='utf-8'):
            m = re.match(pat, line.strip())
            if m and re.search(r'PASSWORD|SECRET|KEY', m.group(1)):
                v = re.sub(r'\s+#.*$', '', m.group(2)).strip().replace("''", "'")
                if len(v) >= 8:
                    vals.add(v)
    return vals

def main():
    names = files()
    bad = [f for f in names if FORBIDDEN_NAMES.search(f)]
    if bad:
        sys.exit(f'REFUSED: secret files would be packaged: {bad}')
    secrets = secret_values()
    stamp = time.strftime('%Y%m%dT%H%M%SZ', time.gmtime())
    target = os.path.join(os.path.dirname(ROOT), f'mkh-agency-os-release-{stamp}.tar.gz')
    converted = 0
    with tarfile.open(target, 'w:gz') as tar:
        for f in names:
            data = open(os.path.join(ROOT, f), 'rb').read()
            if TEXT.search(f) and b'\r\n' in data:
                data = data.replace(b'\r\n', b'\n'); converted += 1
            text = data.decode('utf-8', 'ignore')
            leaked = [s for s in secrets if s in text]
            if leaked:
                tar.close(); os.remove(target)
                sys.exit(f'REFUSED: {f} contains a secret value from your local configuration. Nothing was packaged.')
            info = tarfile.TarInfo('mkh-agency-os/' + f)
            info.size = len(data); info.mtime = int(time.time())
            info.mode = 0o755 if f.endswith('.sh') else 0o644
            tar.addfile(info, io.BytesIO(data))
        rel = f'release {stamp}\n'.encode()
        info = tarfile.TarInfo('mkh-agency-os/RELEASE'); info.size = len(rel); info.mtime = int(time.time())
        tar.addfile(info, io.BytesIO(rel))
    print(f'{target}\n{len(names)} files, {converted} converted to LF, scanned against {len(secrets)} secret values: clean')
    print('Upload:  scp "%s" root@<VPS_IP>:/srv/' % os.path.basename(target))

if __name__ == '__main__':
    main()
