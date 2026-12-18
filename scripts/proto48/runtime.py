"""Generate the runtime bridge from named fields, never from equal cross-version tags.

Inputs are produced by the existing proto48 extraction pipeline. The generated
resource is checked in so normal Java builds do not need the dump or Python.
"""
import json
import re
from collections import Counter
from pathlib import Path
from common import REPO, WORK, Schema, obfuscated


def generate():
    old = Schema(WORK / 'reference-java.pb')
    new = Schema(WORK / 'raw.pb')
    mapping = json.loads((REPO / 'protocol/4.8/mapping.json').read_text('utf-8'))
    override = json.loads((REPO / 'protocol/4.8/runtime-overrides.json').read_text('utf-8'))
    pairs = {name: raw for raw, name in mapping['type_names'].items()
             if name != raw and name in old.nodes and raw in new.nodes}
    pairs.update(override['types'])
    commands = json.loads((REPO / 'protocol/4.8/cmdids.json').read_text('utf-8'))
    ids = {row['original']: row['cmdid'] for row in commands if row['cmdid_verified']}
    counts = Counter(row['cmdid'] for row in commands)
    constants = dict((name, int(value)) for name, value in re.findall(
        r'public static final int (\w+) = (\d+);',
        (REPO / 'src/main/java/emu/grasscutter/net/packet/PacketOpcodes.java').read_text('utf-8')))
    rules = {}
    for name, raw in sorted(pairs.items()):
        a, b = old.nodes.get(name), new.nodes.get(raw)
        if not a or not b or a.kind != 'message' or b.kind != 'message':
            continue
        fields = {}
        for f in b.fields:
            field_overrides = override.get('fields', {}).get(name, {})
            explicit = str(f.number) in field_overrides
            semantic = field_overrides.get(str(f.number))
            if semantic is None:
                semantic = mapping['field_names'].get(raw, {}).get(str(f.number), {}).get('name', f.name)
            # A verified override may preserve an opaque field from the reference schema.
            if obfuscated(semantic) and not explicit:
                continue
            source = next((x for x in a.fields if x.name == semantic), None)
            if source is None or source.kind != f.kind:
                continue
            if tuple(pairs.get(t, t) for t in source.types) != f.types:
                continue
            child = source.types[-1] if source.types[-1] in old.nodes and old.nodes[source.types[-1]].kind == 'message' else ''
            wire_type = 2 if f.kind == 'map' or child or f.types[-1] in ('bytes', 'string') else (
                5 if f.types[-1] in ('float', 'fixed32', 'sfixed32') else
                1 if f.types[-1] in ('double', 'fixed64', 'sfixed64') else 0)
            # A few bundled Java protos use different tags from the reference descriptor.
            source_number = override.get('source_fields', {}).get(name, {}).get(source.name, source.number)
            fields[str(source_number)] = {'to': f.number, 'child': child,
                                          'map': f.kind == 'map', 'wire': wire_type,
                                          'packed': f.kind == 'repeated' and wire_type != 2}
        opcode = ids.get(raw, 0)
        if opcode and counts[opcode] != 1:
            opcode = 0
        rules[name] = {'raw': raw, 'opcode': opcode, 'oldOpcode': constants.get(name, 0), 'fields': fields}
    # A nested message without a translation must never be sent in the old layout.
    for rule in rules.values():
        for key, field in list(rule['fields'].items()):
            if field['child'] and field['child'] not in rules:
                del rule['fields'][key]
    # Retain explicitly audited bridge rules whose legacy API has no descriptor
    # equivalent (including the private model fields used by older Java sources).
    rules.update(override.get('runtime_rules', {}))
    target = REPO / 'src/main/resources/proto48/runtime.json'
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps({'messages': rules}, separators=(',', ':')) + '\n', 'utf-8')
    print(f'Generated {len(rules)} message rules, {sum(bool(r["opcode"]) for r in rules.values())} command ids')


if __name__ == '__main__':
    generate()
