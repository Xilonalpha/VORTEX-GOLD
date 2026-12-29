import struct, zipfile, hashlib, io, re, json, argparse
from pathlib import Path
def sha(data):return hashlib.sha256(data).hexdigest()
def dex(d):
 u=lambda o:struct.unpack_from('<I',d,o)[0]
 def table(o):return u(o),u(o+4)
 def leb(o):
  v=0;s=0
  while True:
   b=d[o];o+=1;v|=(b&127)<<s;s+=7
   if b<128:return v,o
 ns,so=table(56); nt,to=table(64); nm,mo=table(88); nc,co=table(96)
 strings=[]
 for i in range(ns):
  _,o=leb(u(so+4*i));strings.append(d[o:d.index(b'\0',o)].decode('utf8','replace'))
 types=[strings[u(to+4*i)] for i in range(nt)]
 methods=[(types[struct.unpack_from('<H',d,mo+i*8)[0]],strings[u(mo+i*8+4)]) for i in range(nm)]
 out={}
 for i in range(nc):
  p=co+i*32;name=types[u(p)];off=u(p+24)
  if not re.match(r'L(?:com/chemscanner/omniscient|net/sovereignmesh|com/example/sovereignmesh)/',name):continue
  if '$' in name:continue
  ls=[]
  if off:
   sizes=[]
   for _ in range(4):v,off=leb(off);sizes.append(v)
   for _ in range(sum(sizes[:2])):
    _,off=leb(off);_,off=leb(off)
   for n in sizes[2:]:
    idx=0
    for _ in range(n):
     diff,off=leb(off);idx+=diff;_,off=leb(off);code,off=leb(off)
     ls.append({'method':methods[idx][1], 'code_units':u(code+12) if code else 0})
  out[name]=ls
 return out, len(strings)
def axml(d):
 U=lambda o:struct.unpack_from('<I',d,o)[0]
 H=lambda o:struct.unpack_from('<H',d,o)[0]
 pos=8;ss=[];out=[]
 while pos+8<=len(d):
  t=H(pos);h=H(pos+2);size=U(pos+4)
  if size<8:break
  if t==1:
   n=U(pos+8);flags=U(pos+16);start=U(pos+20)
   def lng8(o):
    b=d[o];return (((b&127)<<8)|d[o+1],o+2) if b&128 else (b,o+1)
   for i in range(n):
    p=pos+start+U(pos+h+i*4)
    if flags&256:
     _,p=lng8(p);l,p=lng8(p);ss.append(d[p:p+l].decode('utf8','replace'))
    else:
     l=H(p);p+=2
     if l&32768:l=((l&32767)<<16)|H(p);p+=2
     ss.append(d[p:p+l*2].decode('utf-16le','replace'))
  if t==0x102:
   tag=ss[U(pos+20)];a0=H(pos+24);asz=H(pos+26);cnt=H(pos+28);attrs={}
   for i in range(cnt):
    p=pos+16+a0+asz*i;name=ss[U(p+4)];raw=U(p+8);typ=d[p+15];data=U(p+16)
    attrs[name]=ss[raw] if raw!=0xffffffff else (ss[data] if typ==3 else data)
   if tag in ('manifest','uses-sdk','uses-permission','activity','service','receiver','application'):out.append([tag,attrs])
  pos+=size
 return out
def apk(z):
 out={'dex':{},'abi':sorted({x.split('/')[1] for x in z.namelist() if x.startswith('lib/') and x.endswith('.so')}),'native':sorted({x.rsplit('/',1)[1] for x in z.namelist() if x.startswith('lib/') and x.endswith('.so')}),'manifest':axml(z.read('AndroidManifest.xml'))}
 for n in z.namelist():
  if re.fullmatch(r'classes\d*\.dex',n):
   data=z.read(n); cls,_=dex(data);out['dex'][n]={'sha256':sha(data),'classes':cls}
 return out
parser=argparse.ArgumentParser(description='Read-only ZIP/APK metadata and DEX class inventory. Keep output private: manifest metadata may contain identifiers.')
parser.add_argument('originals',type=Path)
parser.add_argument('output',type=Path)
args=parser.parse_args()
all={}
for p in sorted(args.originals.rglob('*')):
 if not p.is_file() or p.suffix.lower() not in ('.zip','.apk'):continue
 with zipfile.ZipFile(p) as z:
  v={'bytes':p.stat().st_size,'sha256':hashlib.file_digest(p.open('rb'),'sha256').hexdigest(),'entries':len(z.infolist()),'crc_bad':z.testzip()}
  if p.suffix=='.apk':v['apk']=apk(z)
  elif p.name=='app-debug.zip':
   data=z.read('app-debug.apk');v['nested_sha256']=sha(data);v['apk']=apk(zipfile.ZipFile(io.BytesIO(data)))
  else:
   v['source']={n:sha(z.read(n)) for n in z.namelist() if n.endswith(('.kt','.dart','.rs','.kts','.toml','.xml','.yaml','.cpp','.h','.txt')) and not any(x in n for x in ('/build/','/.gradle/','/.git/','/.dart_tool/','/.idea/','/node_modules/'))}
  v['nested_apks']={n:{'size':z.getinfo(n).file_size,'sha256':sha(z.read(n))} for n in z.namelist() if n.endswith('.apk')}
  if p.name in all: raise ValueError(f'Duplicate input basename: {p.name}')
  all[p.name]=v
args.output.write_text(json.dumps(all,indent=2))
for n,v in all.items():
 if 'apk' not in v: print(n,'source entries',len(v['source']));continue
 a=v['apk'];print('\n',n,'manifest',a['manifest'][:2],'native',a['native'])
 for d,c in a['dex'].items():
  if c['classes']:print(d,[(k.rsplit('/',1)[-1][:-1],len(m)) for k,m in c['classes'].items() if not '/ui/theme/' in k])
