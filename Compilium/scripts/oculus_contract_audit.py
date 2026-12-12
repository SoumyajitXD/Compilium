import argparse
import hashlib
import json
import re
import struct
import zipfile
from pathlib import Path

PREFIXES = ('me/jellysquid/mods/sodium/', 'org/embeddedt/embeddium/')

ACC_PUBLIC = 0x0001
ACC_PRIVATE = 0x0002
ACC_PROTECTED = 0x0004
ACC_STATIC = 0x0008

STATIC_OPCODES = {0xB2, 0xB3, 0xB8}      # getstatic, putstatic, invokestatic
INSTANCE_OPCODES = {0xB4, 0xB5, 0xB6, 0xB7, 0xB9}  # getfield, putfield, invokevirtual, invokespecial, invokeinterface


class Reader:
    def __init__(self, b):
        self.b = b
        self.p = 0

    def take(self, n):
        if self.p + n > len(self.b):
            raise ValueError('unexpected EOF')
        x = self.b[self.p:self.p + n]
        self.p += n
        return x

    def u1(self):
        return self.take(1)[0]

    def u2(self):
        return struct.unpack('>H', self.take(2))[0]

    def u4(self):
        return struct.unpack('>I', self.take(4))[0]


def _parse_annotation(r, utf):
    type_idx = r.u2()
    type_desc = utf(type_idx)
    num_pairs = r.u2()
    pairs = {}
    for _ in range(num_pairs):
        name = utf(r.u2())
        pairs[name] = _parse_element_value(r, utf)
    return {'type': type_desc, 'values': pairs}


def _parse_element_value(r, utf):
    tag = chr(r.u1())
    if tag in ('B', 'C', 'D', 'F', 'I', 'J', 'S', 'Z', 's'):
        idx = r.u2()
        return utf(idx) if tag == 's' else idx
    if tag == 'e':
        type_name = utf(r.u2())
        const_name = utf(r.u2())
        return f"{type_name}.{const_name}"
    if tag == 'c':
        return utf(r.u2())
    if tag == '@':
        return _parse_annotation(r, utf)
    if tag == '[':
        count = r.u2()
        return [_parse_element_value(r, utf) for _ in range(count)]
    raise ValueError(f'unknown annotation element tag {tag}')


def _parse_annotations_attr(data, utf):
    r = Reader(data)
    count = r.u2()
    return [_parse_annotation(r, utf) for _ in range(count)]


def _scan_code_opcodes(code_bytes):
    """Scan JVM bytecode for field/method CP references and whether they are static or instance."""
    refs = []
    i = 0
    n = len(code_bytes)
    while i < n:
        op = code_bytes[i]
        if op in (0xB2, 0xB3, 0xB4, 0xB5, 0xB6, 0xB7, 0xB8):  # 2-byte CP index
            if i + 2 < n:
                cp_idx = (code_bytes[i + 1] << 8) | code_bytes[i + 2]
                refs.append((cp_idx, op in STATIC_OPCODES))
            i += 3
        elif op == 0xB9:  # invokeinterface: 2-byte CP index + count + 0
            if i + 4 < n:
                cp_idx = (code_bytes[i + 1] << 8) | code_bytes[i + 2]
                refs.append((cp_idx, False))
            i += 5
        elif op == 0xBA:  # invokedynamic
            i += 5
        elif op in (0x10, 0x12, 0xBC):  # bipush, ldc, newarray
            i += 2
        elif op in (0x11, 0x13, 0x14, 0x84, 0x99, 0x9A, 0x9B, 0x9C, 0x9D, 0x9E, 0x9F,
                    0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5, 0xA6, 0xA7, 0xA8, 0xBB, 0xBD,
                    0xC0, 0xC1, 0xC6, 0xC7):
            i += 3
        elif op == 0xC5:  # multianewarray
            i += 4
        elif op in (0xC8, 0xC9):  # goto_w, jsr_w
            i += 5
        elif op == 0xC4:  # wide
            if i + 1 < n and code_bytes[i + 1] == 0x84:
                i += 6
            else:
                i += 4
        elif op == 0xAA:  # tableswitch
            pad = (4 - ((i + 1) % 4)) % 4
            p = i + 1 + pad
            if p + 12 <= n:
                low, high = struct.unpack('>ii', code_bytes[p + 4:p + 12])
                i = p + 12 + max(0, (high - low + 1)) * 4
            else:
                break
        elif op == 0xAB:  # lookupswitch
            pad = (4 - ((i + 1) % 4)) % 4
            p = i + 1 + pad
            if p + 8 <= n:
                npairs = struct.unpack('>i', code_bytes[p + 4:p + 8])[0]
                i = p + 8 + max(0, npairs) * 8
            else:
                break
        else:
            i += 1
    return refs


def parse(b):
    r = Reader(b)
    if r.u4() != 0xCAFEBABE:
        raise ValueError('invalid class')
    r.take(4)
    n = r.u2()
    cp = [None] * n
    i = 1
    while i < n:
        t = r.u1()
        if t == 1:
            cp[i] = (t, r.take(r.u2()).decode('utf-8', 'replace'))
        elif t in (3, 4):
            cp[i] = (t, r.take(4))
        elif t in (5, 6):
            cp[i] = (t, r.take(8))
            i += 1
        elif t in (7, 8, 16, 19, 20):
            cp[i] = (t, r.u2())
        elif t in (9, 10, 11, 12, 17, 18):
            cp[i] = (t, r.u2(), r.u2())
        elif t == 15:
            cp[i] = (t, r.u1(), r.u2())
        else:
            raise ValueError('unknown constant pool tag ' + str(t))
        i += 1

    def utf(idx):
        return cp[idx][1]

    def cls(idx):
        return utf(cp[idx][1]) if idx else None

    class_access = r.u2()
    name = cls(r.u2())
    sup = cls(r.u2())
    interfaces = [cls(r.u2()) for _ in range(r.u2())]

    bytecode_refs = []  # (owner, name, desc, kind, is_static_call)

    def read_attrs(collect_code=False):
        annotations = []
        for _ in range(r.u2()):
            aname = utf(r.u2())
            alen = r.u4()
            adata = r.take(alen)
            if aname in ('RuntimeVisibleAnnotations', 'RuntimeInvisibleAnnotations'):
                try:
                    annotations.extend(_parse_annotations_attr(adata, utf))
                except Exception:
                    pass
            elif collect_code and aname == 'Code' and len(adata) >= 8:
                code_len = struct.unpack('>I', adata[4:8])[0]
                code_bytes = adata[8:8 + code_len]
                for cp_idx, is_static_call in _scan_code_opcodes(code_bytes):
                    if 1 <= cp_idx < len(cp) and cp[cp_idx] and cp[cp_idx][0] in (9, 10, 11):
                        e = cp[cp_idx]
                        owner = cls(e[1])
                        nt = cp[e[2]]
                        if owner and owner.startswith(PREFIXES):
                            bytecode_refs.append((
                                owner, utf(nt[1]), utf(nt[2]),
                                'field' if e[0] == 9 else 'method',
                                is_static_call
                            ))
        return annotations

    fields = []
    for _ in range(r.u2()):
        access = r.u2()
        nm = utf(r.u2())
        desc = utf(r.u2())
        ann = read_attrs(collect_code=False)
        fields.append((nm, desc, access, ann))

    methods = []
    for _ in range(r.u2()):
        access = r.u2()
        nm = utf(r.u2())
        desc = utf(r.u2())
        ann = read_attrs(collect_code=True)
        methods.append((nm, desc, access, ann))

    class_annotations = read_attrs(collect_code=False)

    refs = []
    classes = set()
    strings = []
    for e in cp:
        if not e:
            continue
        if e[0] == 7:
            c = utf(e[1])
            classes.update(re.findall(r'(?:me/jellysquid/mods/sodium|org/embeddedt/embeddium)/[A-Za-z0-9_$/]+', c))
        elif e[0] in (9, 10, 11):
            owner = cls(e[1])
            nt = cp[e[2]]
            if owner and owner.startswith(PREFIXES):
                refs.append((owner, utf(nt[1]), utf(nt[2]), 'field' if e[0] == 9 else 'method'))
        elif e[0] == 1:
            s = e[1]
            if 'me.jellysquid.mods.sodium' in s or 'org.embeddedt.embeddium' in s:
                strings.append(s)
            classes.update(re.findall(r'(?:me/jellysquid/mods/sodium|org/embeddedt/embeddium)/[A-Za-z0-9_$/]+', s))

    return dict(
        name=name,
        access=class_access,
        super=sup,
        interfaces=interfaces,
        fields=[(n, d, a) for n, d, a, _ in fields],
        methods=[(n, d, a) for n, d, a, _ in methods],
        field_annotations={f"{n}:{d}": ann for n, d, _, ann in fields if ann},
        method_annotations={f"{n}:{d}": ann for n, d, _, ann in methods if ann},
        class_annotations=class_annotations,
        refs=refs,
        bytecode_refs=bytecode_refs,
        classes=sorted(classes),
        strings=sorted(set(strings)),
    )


def readjar(path):
    with zipfile.ZipFile(path) as z:
        return {x[:-6]: parse(z.read(x)) for x in z.namelist() if x.endswith('.class')}


def resolve_member(classes, owner, name, desc, kind, seen=None):
    seen = seen or set()
    if owner in seen or owner not in classes:
        return None
    seen.add(owner)
    c = classes[owner]
    for n, d, access in c[kind + 's']:
        if n == name and d == desc:
            return {'owner': owner, 'access': access, 'static': bool(access & ACC_STATIC)}
    if name == '<init>':
        return None
    for p in [c['super'], *c['interfaces']]:
        if p:
            found = resolve_member(classes, p, name, desc, kind, seen)
            if found is not None:
                return found
    return None


def resolve(classes, owner, name, desc, kind, seen=None):
    return resolve_member(classes, owner, name, desc, kind, seen) is not None


def check_access_compatible(user_class, member_info):
    access = member_info['access']
    if access & ACC_PUBLIC:
        return True
    if access & ACC_PRIVATE:
        return user_class == member_info['owner']
    if access & ACC_PROTECTED:
        return True  # subclass or same package (conservatively allowed for audit)
    # Package-private: same package required
    user_pkg = user_class.rsplit('/', 1)[0] if '/' in user_class else ''
    owner_pkg = member_info['owner'].rsplit('/', 1)[0] if '/' in member_info['owner'] else ''
    return user_pkg == owner_pkg


def audit_mixins(source, target, config, refmap):
    pkg = config.get('package', '').replace('.', '/')
    entries = [pkg + '/' + v.replace('.', '/') for key in ('mixins', 'client', 'server') for v in config.get(key, [])]
    mappings = refmap.get('mappings', {}) if refmap else {}

    mixin_reports = []
    broken_contracts = []

    for cls_name in entries:
        c = source.get(cls_name)
        if not c:
            broken_contracts.append({'mixin': cls_name, 'issue': 'missing_mixin_class'})
            continue

        targets = []
        for ann in c.get('class_annotations', []):
            if ann['type'] == 'Lorg/spongepowered/asm/mixin/Mixin;':
                vals = ann['values']
                for v in vals.get('value', []):
                    if isinstance(v, str) and v.startswith('L') and v.endswith(';'):
                        targets.append(v[1:-1])
                for t in vals.get('targets', []):
                    if isinstance(t, str):
                        targets.append(t.replace('.', '/'))

        sodium_targets = [t for t in targets if t.startswith(PREFIXES)]
        missing_targets = [t for t in sodium_targets if t not in target]
        for mt in missing_targets:
            broken_contracts.append({'mixin': cls_name, 'issue': 'missing_mixin_target', 'target': mt})

        # Check @Shadow fields and methods
        shadow_checks = []
        for fd_key, anns in c.get('field_annotations', {}).items():
            if any(a['type'] == 'Lorg/spongepowered/asm/mixin/Shadow;' for a in anns):
                fname, fdesc = fd_key.split(':', 1)
                resolved = any(resolve(target, t, fname, fdesc, 'field') for t in sodium_targets)
                shadow_checks.append({'kind': 'field', 'name': fname, 'desc': fdesc, 'resolved': resolved})
                if sodium_targets and not resolved:
                    broken_contracts.append({'mixin': cls_name, 'issue': 'unresolved_shadow_field', 'member': fd_key})

        for md_key, anns in c.get('method_annotations', {}).items():
            mname, mdesc = md_key.split(':', 1)
            if any(a['type'] == 'Lorg/spongepowered/asm/mixin/Shadow;' for a in anns):
                resolved = any(resolve(target, t, mname, mdesc, 'method') for t in sodium_targets)
                shadow_checks.append({'kind': 'method', 'name': mname, 'desc': mdesc, 'resolved': resolved})
                if sodium_targets and not resolved:
                    broken_contracts.append({'mixin': cls_name, 'issue': 'unresolved_shadow_method', 'member': md_key})

            # Check @Accessor / @Invoker
            for a in anns:
                if a['type'] == 'Lorg/spongepowered/asm/mixin/gen/Accessor;':
                    val = a['values'].get('value')
                    if isinstance(val, str) and sodium_targets:
                        found = any(any(fn == val for fn, _, _ in target[t]['fields']) for t in sodium_targets if t in target)
                        if not found:
                            broken_contracts.append({'mixin': cls_name, 'issue': 'unresolved_accessor', 'target_field': val})
                elif a['type'] == 'Lorg/spongepowered/asm/mixin/gen/Invoker;':
                    val = a['values'].get('value')
                    if isinstance(val, str) and sodium_targets:
                        found = any(any(mn == val for mn, _, _ in target[t]['methods']) for t in sodium_targets if t in target)
                        if not found:
                            broken_contracts.append({'mixin': cls_name, 'issue': 'unresolved_invoker', 'target_method': val})

        mixin_reports.append({
            'mixin': cls_name,
            'targets': targets,
            'missing_targets': missing_targets,
            'refmap_present': cls_name in mappings,
            'shadows': shadow_checks,
        })

    return mixin_reports, broken_contracts


def main():
    p = argparse.ArgumentParser()
    p.add_argument('oculus')
    p.add_argument('compilium')
    p.add_argument('--output', required=True)
    a = p.parse_args()

    source = readjar(a.oculus)
    target = readjar(a.compilium)
    refs = {}
    static_mismatches = []
    access_warnings = []
    class_users = {}
    strings = {}

    for c in source.values():
        for x in c['refs']:
            refs.setdefault(x, []).append(c['name'])
        for owner, mname, mdesc, kind, is_static_call in c.get('bytecode_refs', []):
            info = resolve_member(target, owner, mname, mdesc, kind)
            if info is not None:
                if info['static'] != is_static_call:
                    static_mismatches.append({
                        'user': c['name'], 'owner': owner, 'name': mname, 'descriptor': mdesc,
                        'kind': kind, 'expected_static': is_static_call, 'actual_static': info['static']
                    })
                if not check_access_compatible(c['name'], info):
                    access_warnings.append({
                        'user': c['name'], 'owner': owner, 'name': mname, 'descriptor': mdesc,
                        'kind': kind, 'access': info['access']
                    })
        for x in c['classes']:
            class_users.setdefault(x, []).append(c['name'])
        if c['strings']:
            strings[c['name']] = c['strings']

    classes = [{'name': k, 'present': k in target, 'users': v} for k, v in sorted(class_users.items())]
    members = []
    for k, users in sorted(refs.items()):
        info = resolve_member(target, *k)
        members.append({
            'owner': k[0], 'name': k[1], 'descriptor': k[2], 'kind': k[3],
            'resolved': info is not None,
            'access': info['access'] if info else None,
            'static': info['static'] if info else None,
            'users': users
        })

    with zipfile.ZipFile(a.oculus) as z:
        config = json.loads(z.read('mixins.oculus.compat.sodium.json'))
        entries = [(config['package'] + '.' + v).replace('.', '/') for key in ('mixins', 'client', 'server') for v in config.get(key, [])]
        refmap_name = config.get('refmap')
        refmap_present = refmap_name in z.namelist()
        refmap = json.loads(z.read(refmap_name)) if refmap_present else {}
        mixin_metadata = {
            'configured_classes': len(entries),
            'missing_classes': [v for v in entries if v not in source],
            'plugin': config.get('plugin'),
            'plugin_present': config.get('plugin', '').replace('.', '/') in source,
            'refmap': refmap_name,
            'refmap_present': refmap_present,
            'required': config.get('required'),
            'default_require': config.get('injectors', {}).get('defaultRequire'),
        }

    mixin_reports, broken_contracts = audit_mixins(source, target, config, refmap)

    out = {
        'mixin_config': mixin_metadata,
        'oculus_sha256': hashlib.sha256(Path(a.oculus).read_bytes()).hexdigest(),
        'compilium_sha256': hashlib.sha256(Path(a.compilium).read_bytes()).hexdigest(),
        'classes': classes,
        'members': members,
        'static_mismatches': static_mismatches,
        'access_warnings': access_warnings,
        'mixin_audit': mixin_reports,
        'broken_contracts': broken_contracts,
        'reflection_candidates': strings,
        'limitations': [
            'Static bytecode, Mixin annotation, and refmap audit only; does not execute SpongePowered Mixin transformation at runtime.',
            'Injection point (@At) bytecode instruction selectors inside target methods are not matched by this offline tool.',
            'Minecraft and Forge classes outside the supplied Compilium JAR are not included in target hierarchy resolution.',
        ],
    }
    Path(a.output).write_text(json.dumps(out, indent=2), encoding='utf-8')
    print(
        'classes', len(classes), 'missing', sum(not x['present'] for x in classes),
        'members', len(members), 'unresolved', sum(not x['resolved'] for x in members),
        'static_mismatches', len(static_mismatches),
        'broken_mixin_contracts', len(broken_contracts),
        'reflection_candidate_classes', len(strings)
    )
    if (any(not x['present'] for x in classes)
            or any(not x['resolved'] for x in members)
            or mixin_metadata['missing_classes']
            or not mixin_metadata['plugin_present']
            or not mixin_metadata['refmap_present']
            or static_mismatches
            or broken_contracts):
        raise SystemExit(1)


if __name__ == '__main__':
    main()
