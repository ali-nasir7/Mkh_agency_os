#!/usr/bin/env python3
"""
Offline check of every SQL statement in the backend against the real schema.

Finds each jdbc.sql(...) call in the Java sources, rebuilds its SQL from string literals,
text blocks and same-file `static final String` constants, turns every :named parameter
occurrence into its own $n (as Spring's NamedParameterUtils does for JDBC), and asks
PostgreSQL to PREPARE it. PREPARE parses and type-checks the statement (tables, columns,
operators, parameter types) without running it. Dynamic pieces (method calls such as
Paging.sqlOrder) are replaced by a neutral fragment and reported.

Usage: check.py <postgres-url> <java-src-root> [-v]
Needs psycopg (pip install psycopg[binary]).
"""
import re, sys, pathlib

URL, ROOT = sys.argv[1], pathlib.Path(sys.argv[2])

def java_string(tok):
    if tok.startswith('"""'):
        body = tok[3:-3]
        if body.startswith('\n'): body = body[1:]
        lines = body.split('\n')
        indent = min((len(l) - len(l.lstrip()) for l in lines if l.strip()), default=0)
        last = lines[-1]
        if not last.strip(): indent = min(indent, len(last))
        out = '\n'.join(l[indent:].rstrip(' ') if not l.endswith('\\s') else l[indent:] for l in lines)
        out = out.replace('\\\n', '').replace('\\s', ' ')   # line continuation and \s escape
        return out.replace('\\"', '"')
    return bytes(tok[1:-1], 'utf-8').decode('unicode_escape')

TOKEN = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|[A-Za-z_][\w.]*\s*\(|[A-Za-z_][\w]*|\+|\(|\)|,|\S', re.M)

def parse_expr(src, i, consts, locals_at=None):
    """Parses a + concatenation starting at src[i]; returns (sql, end_index, dynamic_parts)."""
    parts, dyn, depth = [], [], 0
    pos = i
    while pos < len(src):
        m = TOKEN.search(src, pos)
        if not m: break
        t = m.group(0); pos = m.end()
        if t.startswith('"'): parts.append(java_string(t))
        elif t == '+': continue
        elif t.endswith('('):
            # method call: skip balanced parentheses
            d = 1
            while d and pos < len(src):
                c = src[pos]
                if c == '"':
                    mm = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"').match(src, pos); pos = mm.end(); continue
                d += c == '('; d -= c == ')'; pos += 1
            name = t[:-1].strip()
            base, _, meth = name.rpartition('.')
            if meth == 'replace' and base in consts:
                lits = [java_string(x) for x in re.findall(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"', src[m.end():pos - 1])]
                if len(lits) == 2: parts.append(consts[base].replace(lits[0], lits[1]))
                else: dyn.append(name)
            else:
                body = method_fragment(src, meth or name, consts) if t.strip() else None
                if body is not None: parts.append(body)
                else: dyn.append(name); parts.append(placeholder(parts))
        elif t == '.':
            # chained call on previous literal/constant, e.g. SELECT.replace(...)
            mm = re.compile(r'(\w+)\s*\(').match(src, pos)
            if mm:
                pos = mm.end(); d = 1; start = pos
                while d and pos < len(src):
                    c = src[pos]
                    if c == '"':
                        m2 = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"').match(src, pos); pos = m2.end(); continue
                    d += c == '('; d -= c == ')'; pos += 1
                args = src[start:pos - 1]
                if mm.group(1) == 'replace':
                    lits = [java_string(x) for x in re.findall(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"', args)]
                    if len(lits) == 2 and parts: parts[-1] = parts[-1].replace(lits[0], lits[1])
                    else: dyn.append('replace?')
                else: dyn.append(mm.group(1))
        elif re.fullmatch(r'[A-Za-z_]\w*', t):
            if t in consts: parts.append(consts[t])
            elif locals_at is not None and (val := local(src, t, locals_at, consts)) is not None: parts.append(val)
            else: dyn.append(t); parts.append(placeholder(parts))
        elif t in (')', ',', ';'):
            return ''.join(parts), m.start(), dyn
        else:
            dyn.append(t)
    return ''.join(parts), pos, dyn

def method_fragment(src, name, consts):
    """SQL from a same-file `String name(...)` helper that builds WHERE clauses: every fragment it can produce, combined."""
    m = re.search(r'\bString\s+' + re.escape(name) + r'\s*\([^)]*\)\s*\{', src)
    if not m: return None
    d, pos = 1, m.end()
    while d and pos < len(src):
        d += src[pos] == '{'; d -= src[pos] == '}'; pos += 1
    body = src[m.end():pos]
    lits = [java_string(x) for x in re.findall(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"', body)]
    lits = [l for l in lits if l.strip()]
    if not lits or not all(re.match(r'\s*(WHERE|AND)\b', l) for l in lits): return None
    return ''.join(' ' + l.strip() if not l.startswith(' ') else l for l in lits)

def placeholder(parts):
    """Stand-in for a dynamic SQL piece: a sort column after ORDER BY / a comma, otherwise nothing (dynamic WHERE builders)."""
    tail = ''.join(parts).rstrip().upper()
    if tail.endswith(('FROM', 'UPDATE', 'INTO')): return ' lead_source '   # dynamic reference-data table (SettingsController)
    return ' 1 ' if tail.endswith(('ORDER BY', ',', 'SELECT')) else ' '

def local(src, name, before, consts):
    """Value of the last `String name = ...;` / `var name = ...;` before position `before` (string expressions only)."""
    last = None
    for m in re.finditer(r'\b(?:String|var)\s+' + re.escape(name) + r'\s*=\s*', src[:before]):
        last = m
    sb = None
    for m in re.finditer(r'\bStringBuilder\s+' + re.escape(name) + r'\s*=\s*new StringBuilder\(', src[:before]):
        sb = m
    if sb and (not last or sb.start() > last.start()):
        # every append in between, conditional or not, so all optional clauses are checked together
        init, _, _ = parse_expr(src, sb.end(), consts)
        region = src[sb.end():before]
        extra = [parse_expr(region, a.end(), consts)[0] for a in re.finditer(r'\b' + re.escape(name) + r'\.append\(', region)]
        return init + ''.join(extra)
    if not last: return None
    stmt = src[last.end():src.index(';', last.end())]
    if '?' in stmt or 'switch' in stmt:   # conditional: check the first alternative
        if 'switch' in stmt: stmt = stmt[stmt.index('->') + 2:]
        lit = re.search(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"', stmt)
        return java_string(lit.group(0)) if lit else None
    val, _, _ = parse_expr(src, last.end(), consts)
    return val if val.strip() else None

def constants(src):
    consts = {}
    for _ in range(3):  # constants built from other constants
        for m in re.finditer(r'static final String (\w+)\s*=\s*', src):
            sql, _, dyn = parse_expr(src, m.end(), consts)
            consts[m.group(1)] = sql
    return consts

PARAM = re.compile(r"(?<![:\w]):([A-Za-z_]\w*)")

def to_positional(sql):
    out, n, i = [], 0, 0
    in_str = False
    while i < len(sql):
        c = sql[i]
        if c == "'":
            in_str = not in_str; out.append(c); i += 1; continue
        if not in_str:
            m = PARAM.match(sql, i)
            if m and (i == 0 or sql[i-1] != ':'):
                n += 1; out.append(f'${n}'); i = m.end(); continue
        out.append(c); i += 1
    return ''.join(out), n

stmts = []
for f in sorted(ROOT.rglob('*.java')):
    src = f.read_text()
    if 'jdbc.sql(' not in src and 'static final String' not in src: continue
    consts = constants(src)
    for m in re.finditer(r'jdbc\.sql\(', src):
        sql, _, dyn = parse_expr(src, m.end(), consts, m.start())
        line = src.count('\n', 0, m.start()) + 1
        stmts.append((f.relative_to(ROOT), line, sql, dyn))
    # SQL literals passed to helpers (count(...), find(kind, ...), tasks(...)) rather than straight to jdbc.sql
    seen = {m.end() for m in re.finditer(r'jdbc\.sql\(', src)}
    for m in re.finditer(r'[(,]\s*(?="""\s*(?:SELECT|WITH|UPDATE|INSERT|DELETE)\b|"(?:SELECT|WITH|UPDATE|INSERT|DELETE) )', src):
        if m.end() in seen or src[m.start()] == '(' and src[max(0, m.start() - 8):m.start()] == 'jdbc.sql': continue
        before = src[max(0, m.start() - 40):m.start()]
        if 'static final String' in before or re.search(r'String\s+\w+\s*=\s*$', before): continue
        sql, _, dyn = parse_expr(src, m.end(), consts, m.start())
        line = src.count('\n', 0, m.start()) + 1
        stmts.append((f.relative_to(ROOT), line, sql, dyn + ['helper-arg']))
    # constants that are full statements used through helpers (e.g. FinanceReportService.amount(SQL, ...))
    for name, sql in consts.items():
        if re.match(r'\s*(SELECT|WITH|UPDATE|INSERT|DELETE)\b', sql, re.I) and not sql.rstrip().endswith(('WHERE', 'AND')):
            line = src.count('\n', 0, src.index('static final String ' + name)) + 1
            stmts.append((f.relative_to(ROOT), line, sql, ['const ' + name]))

if '--dump' in sys.argv:
    want = sys.argv[sys.argv.index('--dump') + 1]
    for f, line, sql, dyn in stmts:
        if f"{f}:{line}".endswith(want): print(sql)
    sys.exit(0)
import psycopg
conn = psycopg.connect(URL, autocommit=True)
errors = []
for k, (f, line, sql, dyn) in enumerate(stmts):
    if len(sql) > 20000:
        errors.append((f, line, 'checker could not delimit this statement (parse ran away)', dyn, sql[:400])); continue
    pos_sql, n = to_positional(sql)
    try:
        conn.execute(f'PREPARE s{k} AS {pos_sql}', prepare=False)
        conn.execute(f'DEALLOCATE s{k}', prepare=False)
    except psycopg.Error as e:
        if dyn and dyn[0].startswith('const ') and 'at end of input' in str(e): continue   # fragment constant (e.g. a CTE prefix)
        if not sql.strip(): continue   # statement passed in as a variable; its constants are checked on their own
        errors.append((f, line, str(e).strip().split('\n')[0], dyn, sql))
print(f"{len(stmts)} statements checked, {len(errors)} failed")
for f, line, err, dyn, sql in errors:
    print(f"\n{f}:{line}: {err}")
    if dyn: print(f"   dynamic parts: {dyn}")
    if '-v' in sys.argv: print('   ' + sql.replace('\n', '\n   '))
sys.exit(1 if errors else 0)
