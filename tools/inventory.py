#!/usr/bin/env python3
"""Read only input files; report hashes, archive CRC and actual DEX class definitions."""
import sys, pathlib, hashlib, zipfile, re, struct, io, json
from collections import defaultdict
root=pathlib.Path(sys.argv[1])
def dex_classes(b):
    def u32(o):return struct.unpack_from('<I',b,o)[0]
    def string(i):
        p=u32(u32(60)+4*i)
        while b[p]&128:p+=1
        p+=1
        return b[p:b.index(0,p)].decode('utf8','replace')
    type_off=u32(68)
    return {string(u32(type_off+u32(u32(100)+32*i)*4)) for i in range(u32(96))}
def apk(z):
    ns=z.namelist(); dex=[n for n in ns if re.fullmatch(r'classes\d*\.dex',n)]
    defined=set(); markers=set()
    terms=['VORTEX-GOLD','SmartTransportRouter','BluetoothMeshService','LoRaService','XSonicService','XKineticService','LiFiService','SovereignSatelliteUplink','SovereignStarlinkDirect','SovereignGhostService','SovereignInputShield','QuantumGrpcService','TorManager','SovereignVpnService','SovereignP2PEngine','SovereignLensService','LocalNeuralEngine','MLKEMGenerator','DilithiumSigner','PQDoubleRatchet','AcousticSteganography','WifiDirectTransport','BleMeshTransport','SovereignCryptoEngine']
    for n in dex:
        b=z.read(n); defined.update(dex_classes(b))
        markers.update(t for t in terms if t.encode() in b)
    classes=sorted(c for c in defined if c.startswith(('Lcom/chemscanner/omniscient/','Lnet/sovereignmesh/')) and '$' not in c)
    notices=[n for n in ns if re.search(r'(license|notice|copyright|\.version$|pom\.properties$)',n,re.I) and not re.search('drawable|layout',n,re.I)]
    return dict(entries=len(ns),crc_ok=z.testzip() is None,dex_count=len(dex),native=[n for n in ns if n.endswith('.so')],defined_classes=classes,markers=sorted(markers),notice_entries=notices)
data={}
for p in sorted(root.iterdir()):
    if not p.is_file():continue
    print('Inspect',p.name,flush=True)
    b=p.read_bytes(); z=zipfile.ZipFile(io.BytesIO(b))
    entry={'bytes':len(b),'sha256':hashlib.sha256(b).hexdigest(),'entries':len(z.infolist()),'crc_ok':z.testzip() is None}
    if p.suffix=='.apk':entry['apk']=apk(z)
    elif p.name=='app-debug.zip':
        x=z.read(next(n for n in z.namelist() if n.endswith('.apk')))
        entry['embedded_apk_sha256']=hashlib.sha256(x).hexdigest()
        entry['apk']=apk(zipfile.ZipFile(io.BytesIO(x)))
    else:
        entry['sources']=[n for n in z.namelist() if n.endswith(('.kt','.java','.rs','.dart','.cpp')) and '/build/' not in n and '/.dart_tool/' not in n]
        entry['build_files']=[n for n in z.namelist() if n.endswith(('Cargo.toml','pubspec.yaml','gradlew','build.gradle.kts','settings.gradle.kts'))]
    data[p.name]=entry
def kt(p):
    z=zipfile.ZipFile(root/p)
    return {pathlib.PurePosixPath(n).name:z.read(n) for n in z.namelist() if n.endswith('.kt') and '/build/' not in n}
a,b=kt('src(1).zip'),kt('asovergei2.zip')
comparison={'same':sorted(n for n in a.keys()&b.keys() if a[n]==b[n]),'different':sorted(n for n in a.keys()&b.keys() if a[n]!=b[n]),'gold_only':sorted(a.keys()-b.keys()),'alternative_only':sorted(b.keys()-a.keys())}
def zip_map(p):
    z=zipfile.ZipFile(root/p);return {i.filename:(i.file_size,i.CRC) for i in z.infolist()}
a1,b1=zip_map('chaat.apk'),zip_map('VERS.apk')
comparison['chaat_vers_changed']=sorted(n for n in a1.keys()&b1.keys() if a1[n]!=b1[n])
comparison['chaat_vers_same']=sum(a1[n]==b1[n] for n in a1.keys()&b1.keys())
pathlib.Path('evidence/input-inventory.json').write_text(json.dumps({'files':data,'comparison':comparison},indent=2))
print('COMPLETE',len(data),'files; CRC pass',sum(x['crc_ok'] for x in data.values()))
