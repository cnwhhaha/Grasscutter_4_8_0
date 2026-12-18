"""Enumerate every native 4.8 CMDID and audit the compiled server's real routing and layouts."""
import argparse
import csv
import hashlib
import json
import re
from collections import Counter, defaultdict
from pathlib import Path

from common import REPO, Schema, obfuscated


def run(export, out):
    mapping = json.loads((REPO / 'protocol/4.8/mapping.json').read_bytes())
    commands = json.loads((REPO / 'protocol/4.8/cmdids.json').read_bytes())
    runtime = json.loads((REPO / 'src/main/resources/proto48/runtime.json').read_bytes())['messages']
    registry = json.loads((export / 'registry.json').read_bytes())
    native = Schema(REPO / 'protocol/4.8/4.8.descriptor.pb')
    model = Schema(export / 'model.pb')
    model_nodes = {n.name.removeprefix('proto.'): n for n in model.nodes.values()}
    # java_package is independent of the protobuf package; normalize the actual package.
    for n in model.nodes.values():
        for package in {f.package for f in model.fds.file if f.package}:
            if n.name.startswith(package + '.'):
                model_nodes[n.name[len(package) + 1:]] = n
    aliases = defaultdict(set)
    for raw, name in mapping['type_names'].items():
        if not obfuscated(name.split('.')[-1]): aliases[raw].add(name)
    for name, rule in runtime.items():
        if rule.get('raw'): aliases[rule['raw']].add(name)
    handlers = {r['name']: r for r in registry['handlers']}
    handlers.pop('', None)
    native_evidence = json.loads((REPO / 'protocol/4.8/cmdid-v78-native-evidence.json').read_bytes())['commands']
    native_direction = {}
    sender_refs = defaultdict(list)
    for raw, row in native_evidence.items():
        native_direction[raw] = row['direction']
        sender_refs[raw] = row['android_sender']
    ids = {r['original']: r['cmdid'] for r in commands}
    issues = []
    private_fields = {(r['message'], r['source_tag'], r['native_tag']) for r in
                      json.loads((REPO / 'protocol/4.8/cmdid-v78-private-model-fields.json').read_bytes())['fields']}
    private_checked = []
    def issue(kind, name, **details): issues.append(dict(kind=kind, message=name, **details))
    for name, rule in runtime.items():
        raw = rule.get('raw', '')
        if raw in ids and rule['opcode'] != ids[raw]: issue('opcode_mismatch', name, actual=rule['opcode'], expected=ids[raw])
        node = native.nodes.get(mapping['type_names'].get(raw, raw))
        source = model_nodes.get(name)
        if node is None:
            issue('native_message_missing', name, raw=raw)
            continue
        targets = Counter(f['to'] for f in rule['fields'].values())
        for target, count in targets.items():
            if count > 1: issue('duplicate_target_field', name, native_tag=target)
        for tag, field in rule['fields'].items():
            f = next((f for f in node.fields if f.number == field['to']), None)
            s = next((f for f in source.fields if f.number == int(tag)), None) if source else None
            if f is None:
                issue('native_field_missing', name, source_tag=int(tag), native_tag=field['to'])
                continue
            native_type = f.types[-1]
            child = native.nodes.get(native_type)
            expected_wire = (2 if f.kind == 'map' or child and child.kind == 'message' or native_type in ('bytes', 'string')
                             else 5 if native_type in ('float', 'fixed32', 'sfixed32')
                             else 1 if native_type in ('double', 'fixed64', 'sfixed64') else 0)
            if field['wire'] != expected_wire:
                issue('wire_type_mismatch', name, source_tag=int(tag), native_tag=f.number, actual=field['wire'], expected=expected_wire)
            if s is None:
                if (name, int(tag), f.number) in private_fields:
                    private_checked.append(dict(message=name, source_tag=int(tag), native_tag=f.number))
                else:
                    issue('model_field_missing', name, source_tag=int(tag), native_tag=f.number)
            elif s.kind != f.kind:
                issue('collection_mismatch', name, source_tag=int(tag), native_tag=f.number, actual=s.kind, expected=f.kind)
            if s and not field['child']:
                def scalar_type(t, schema):
                    return 'enum' if t in schema.nodes and schema.nodes[t].kind == 'enum' else t
                source_types = tuple(scalar_type(t, model) for t in s.types)
                target_types = tuple(scalar_type(t, native) for t in f.types)
                if source_types != target_types:
                    issue('scalar_type_mismatch', name, source_tag=int(tag), native_tag=f.number, actual=source_types, expected=target_types)
            if bool(field['map']) != (f.kind == 'map'):
                issue('map_flag_mismatch', name, source_tag=int(tag), native_tag=f.number)
            if field['child']:
                child_rule = runtime.get(field['child'])
                if child_rule is None:
                    issue('child_rule_missing', name, source_tag=int(tag), child=field['child'])
                elif mapping['type_names'].get(child_rule.get('raw'), child_rule.get('raw')) != native_type:
                    issue('child_type_mismatch', name, source_tag=int(tag), child=field['child'], expected=native_type)
    for name, handler in handlers.items():
        if not handler['registered'] or name not in runtime or name in ['GetPlayerTokenReq','PlayerLoginReq']: continue
        node = model_nodes.get(name)
        path = REPO / ('src/main/java/' + handler['class'].replace('.', '/') + '.java')
        if node is None or not path.exists(): continue
        text = path.read_text('utf-8')
        for field in node.fields:
            getter = 'get' + ''.join(s[:1].upper() + s[1:] for s in field.name.split('_'))
            if getter in text and str(field.number) not in runtime[name]['fields']:
                issue('consumed_request_field_unmapped', name, field=field.name, source_tag=field.number)
    rows = []
    for cmd in commands:
        names = sorted(aliases[cmd['original']])
        handler_rows = [r for r in handlers.values() if r['wire_opcode'] == cmd['cmdid']]
        registered = [r['name'] for r in handler_rows if r['registered']]
        names = sorted(set(names) | set(registered))
        kinds = sorted({suffix for n in names for suffix in ['Req', 'Rsp', 'Notify'] if n.endswith(suffix)})
        direction = native_direction.get(cmd['original'], 'unknown')
        if sender_refs[cmd['original']]: direction = 'client_to_server'
        rows.append(dict(cmdid=cmd['cmdid'], raw=cmd['original'], names=';'.join(names),
                         semantic_kind=';'.join(kinds) or 'unresolved', direction=direction,
                         registered_handlers=';'.join(registered),
                         handler_status=('registered' if registered else 'disabled' if any(r['disabled'] for r in handler_rows)
                                         else 'unmapped_handler' if handler_rows else 'no_handler' if 'Req' in kinds else 'not_classified_as_request'),
                         bridge_messages=';'.join(n for n in names if n in runtime),
                         native_sender_evidence=json.dumps(sender_refs[cmd['original']],ensure_ascii=False,separators=(',',':'))))
        if direction == 'client_to_server' and not registered:
            rows[-1]['handler_status'] = 'client_command_without_handler'
        if cmd['cmdid'] in [2166,22854,3164]: rows[-1]['handler_status'] = 'scene_handshake_route'
    missing = [r for r in registry['handlers'] if not r['disabled'] and not r['registered']]
    direct_replies = []
    senders_without_route = []
    for name, handler in handlers.items():
        if not handler['registered']: continue
        source = REPO / ('src/main/java/' + handler['class'].replace('.', '/') + '.java')
        if not source.is_file(): continue
        for reply in sorted(set(re.findall(r'new Packet(\w+)\(', source.read_text('utf-8')))):
            if runtime.get(reply, {}).get('opcode', 0) <= 1 and registry['opcodes'].get(reply, 0) <= 1:
                direct_replies.append(dict(request=name, response=reply,
                    status='unresolved_or_custom_codec_requires_review'))
    for path in sorted((REPO / 'src/main/java/emu/grasscutter/server/packet/send').glob('Packet*.java')):
        name = path.stem[6:]
        if runtime.get(name, {}).get('opcode', 0) <= 1 and registry['opcodes'].get(name, 0) <= 1:
            senders_without_route.append(name)
    counts = dict(native_cmdids=len(commands), unique_cmdids=len({c['cmdid'] for c in commands}),
                  named_requests=sum(r['semantic_kind'] == 'Req' for r in rows),
                  direction_counts=dict(Counter(r['direction'] for r in rows)),
                  semantic_names_unresolved=sum(not r['names'] for r in rows),
                  client_commands_without_handler=sum(r['handler_status']=='client_command_without_handler' for r in rows),
                  compiled_handlers=len(handlers), registered_handlers=registry['registered_handlers'],
                  enabled_unregistered_handlers=len(missing), bridge_messages=len(runtime),
                  private_model_extensions=len(private_checked),
                  sender_classes_without_named_route=len(senders_without_route),
                  direct_reply_gaps=len(direct_replies),
                  structural_issues=dict(Counter(i['kind'] for i in issues)))
    report = dict(scope='Every verified native CMDID; actual compiled registry and bridge field structure. Business behavior and client UI require separate tests.',
                  artifact=registry['artifact'], artifact_sha256=registry.get('artifact_sha256'),
                  counts=counts, enabled_unregistered_handlers=missing, issues=issues, private_model_fields=private_checked, commands=rows,
                  direct_reply_review=direct_replies, sender_classes_without_named_route=senders_without_route,
                  inputs={str(p.relative_to(REPO)): hashlib.sha256(p.read_bytes()).hexdigest() for p in [
                      REPO / 'protocol/4.8/cmdids.json', REPO / 'protocol/4.8/4.8.descriptor.pb',
                      REPO / 'src/main/resources/proto48/runtime.json']}, live_client_tested=False)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', 'utf-8')
    with out.with_suffix('.csv').open('w', encoding='utf-8-sig', newline='') as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    print(json.dumps(counts, indent=2))
    print('Unregistered handler details and all command rows:', out)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--runtime-export', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    run(args.runtime_export, args.out)
