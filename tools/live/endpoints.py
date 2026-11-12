"""Extracts every HTTP endpoint and its declared permission(s) from the controllers (for the live access matrix)."""
import re, pathlib, json, sys
ROOT = pathlib.Path(__file__).resolve().parents[2] / 'backend/src/main/java'
PERM = re.compile(r'Perm\.HAS \+ Perm\.([A-Z_]+) \+ Perm\.END')
ANY = re.compile(r"hasAnyAuthority\(\"?'?\" \+ Perm\.([A-Z_]+) \+ \"'?,'?\" \+ Perm\.([A-Z_]+)")
MAP = re.compile(r'@(Get|Post|Put|Patch|Delete)Mapping(?:\((?:(?:value|path)\s*=\s*)?"?([^",)]*)"?[^)]*\))?')
def perms(text):
    m = PERM.search(text)
    if m: return [m.group(1)]
    m = ANY.search(text)
    if m: return [m.group(1), m.group(2)]
    return None
def scan():
    out = []
    for f in ROOT.rglob('*Controller.java'):
        src = f.read_text()
        cls = re.search(r'^(?:public\s+)?(?:final\s+)?class\s+\w+', src, re.M)
        head = src[:cls.end()] if cls else ''
        base = re.search(r'@RequestMapping\("([^"]+)"\)', head)
        base = base.group(1) if base else ''
        cperm = perms(head)
        body = src[cls.end():] if cls else src
        for m in MAP.finditer(body):
            ann_start = body.rfind('\n\n', 0, m.start())
            seg_end = body.find('{', m.end())
            seg = body[max(0, ann_start):seg_end]
            sig = body[m.end():seg_end]
            name = re.search(r'(\w+)\s*\(', sig.split('\n')[-1] if '(' in sig.split('\n')[-1] else sig)
            mp = perms(seg)
            out.append({'method': m.group(1).upper(), 'path': base + (m.group(2) or ''), 'perms': mp or cperm, 'file': f.name,
                        'pathPerm': mp is not None, 'multipart': 'multipart/form-data' in m.group(0)})
    return sorted(out, key=lambda e: (e['path'], e['method']))
if __name__ == '__main__':
    eps = scan()
    json.dump(eps, sys.stdout, indent=1)
