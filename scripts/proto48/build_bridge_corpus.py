"""Build independent field vectors from original descriptors for every runtime bridge rule."""
import base64
import json
import re
from pathlib import Path
from common import REPO, WORK
from google.protobuf import descriptor_pb2, descriptor_pool, message_factory

def pool(path):
    result=descriptor_pool.DescriptorPool()
    files=list(descriptor_pb2.FileDescriptorSet.FromString(path.read_bytes()).file)
    while files:
        pending=[]
        for f in files:
            try:result.Add(f)
            except Exception:pending.append(f)
        if len(pending)==len(files):raise ValueError('Unresolved descriptor dependencies')
        files=pending
    return result

def scalar(field,variant):
    if field.type==field.TYPE_BOOL:return True
    if field.type==field.TYPE_STRING:return 'CMDID 4.8 校验'
    if field.type==field.TYPE_BYTES:return b'\x08\x96\x01\x12\x03abc'
    if field.type in [field.TYPE_FLOAT,field.TYPE_DOUBLE]:return 1.25 if variant==0 else -2.5
    if field.type==field.TYPE_ENUM:return next((v.number for v in field.enum_type.values if v.number!=0),0)
    if variant==0:return 123456
    if field.type in [field.TYPE_INT32,field.TYPE_SINT32,field.TYPE_SFIXED32]:return -234567
    if field.type in [field.TYPE_INT64,field.TYPE_SINT64,field.TYPE_SFIXED64]:return -0x123456789abc
    if field.type in [field.TYPE_UINT64,field.TYPE_FIXED64]:return 0xfedcba9876543210
    return 0xfedcba98

def fill(message,field,variant):
    value=getattr(message,field.name)
    if field.type==field.TYPE_MESSAGE:
        if field.message_type.GetOptions().map_entry:
            key,val=field.message_type.fields
            k=scalar(key,variant)
            if val.type==val.TYPE_MESSAGE:value[k].SetInParent()
            else:value[k]=scalar(val,variant)
        elif field.is_repeated:value.add().SetInParent()
        else:value.SetInParent()
    elif field.is_repeated:
        value.append(scalar(field,variant))
        if field.type!=field.TYPE_ENUM:value.append(scalar(field,1-variant))
    else:setattr(message,field.name,scalar(field,variant))

def main():
    native=pool(WORK/'raw.pb')
    model=pool(REPO/'analysis/jar-build/cmdid-v78/model.pb')
    rules=json.loads((REPO/'src/main/resources/proto48/runtime.json').read_bytes())['messages']
    rows=[];synthetic=[];native_bypass=[]
    bypass={'GetPlayerTokenReq','GetPlayerTokenRsp','PlayerLoginReq','PlayerLoginRsp',
            'ActivityStartClientPlayReq','ActivityStartClientPlayRsp','ActivityEndClientPlayReq','ActivityEndClientPlayRsp',
            'RoleCombatEnterRestRoomReq'}
    for helper in ['FairyTalesCombatMessages48','FairyTalesToyMessages48','MatchMessages48','ProfileMessages48','ClientPlayMessages48','ExpeditionMessages53']:
        text=(REPO/f'src/main/java/emu/grasscutter/net/proto48/{helper}.java').read_text('utf8')
        bypass.update(re.findall(r'"(\w+(?:Req|Rsp|Notify))"',text))
    for name,rule in rules.items():
        if name in bypass:
            native_bypass.append(name);continue
        try:source=model.FindMessageTypeByName(name)
        except KeyError:source=None
        target=native.FindMessageTypeByName(rule['raw'])
        for tag,field in rule['fields'].items():
            s=source.fields_by_number.get(int(tag)) if source else None
            t=target.fields_by_number[field['to']]
            if s is None:
                synthetic.append(dict(message=name,source_tag=int(tag),native_tag=field['to']))
                # These private model fields are intentionally built with UnknownFieldSet.
                from google.protobuf.internal.decoder import _DecodeVarint
                from google.protobuf.internal.encoder import _VarintBytes
                for variant in [0,1]:
                    b=message_factory.GetMessageClass(target)();fill(b,t,variant)
                    native_bytes=b.SerializeToString();wire_tag,end=_DecodeVarint(native_bytes,0)
                    source_bytes=_VarintBytes((int(tag)<<3)|(wire_tag&7))+native_bytes[end:]
                    rows.append(dict(message=name,source_tag=int(tag),native_tag=t.number,variant=variant,
                                     model=base64.b64encode(source_bytes).decode(),native=base64.b64encode(native_bytes).decode(),synthetic=True))
                continue
            for variant in [0,1]:
                a=message_factory.GetMessageClass(source)();b=message_factory.GetMessageClass(target)()
                fill(a,s,variant);fill(b,t,variant)
                # Values are generated independently from the original native and compiled Java descriptors.
                rows.append(dict(message=name,source_tag=int(tag),native_tag=t.number,variant=variant,
                                 model=base64.b64encode(a.SerializeToString()).decode(),
                                 native=base64.b64encode(b.SerializeToString()).decode()))
    target=REPO/'src/test/resources/protocol48/bridge-all-v78.json'
    target.write_text(json.dumps(dict(vectors=rows,synthetic_fields=synthetic,native_codec_exclusions=native_bypass),ensure_ascii=False,separators=(',',':'))+'\n','utf8')
    (target.parent/'all-native-v78.pb').write_bytes((WORK/'raw.pb').read_bytes())
    (target.parent/'all-model-v78.pb').write_bytes((REPO/'analysis/jar-build/cmdid-v78/model.pb').read_bytes())
    print('Vectors',len(rows),'messages',len({r['message'] for r in rows}),'synthetic fields',len(synthetic))

if __name__=='__main__':main()
