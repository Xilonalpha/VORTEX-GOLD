#!/usr/bin/env python3
"""Offline issuer CLI. The private key must stay outside the app/package."""
import argparse, base64, pathlib, re, subprocess, time, os
def run(*a, data=None): return subprocess.check_output(a,input=data)
def url(b):return base64.urlsafe_b64encode(b).rstrip(b'=').decode()
p=argparse.ArgumentParser()
p.add_argument('action',choices=['create','public','issue'])
p.add_argument('private_key',type=pathlib.Path)
p.add_argument('--customer')
p.add_argument('--days',type=int,default=365)
a=p.parse_args()
key=a.private_key.resolve()
if key.is_relative_to(pathlib.Path(__file__).resolve().parents[1]):p.error('Keep private key outside source tree')
if a.action=='create':
    if key.exists():p.error('Refusing to overwrite key')
    os.umask(0o077)
    run('openssl','genpkey','-algorithm','EC','-pkeyopt','ec_paramgen_curve:prime256v1','-out',str(key))
    print('Private issuer key created; keep it secret and backed up.')
elif a.action=='public':
    print(base64.b64encode(run('openssl','pkey','-in',str(key),'-pubout','-outform','DER')).decode())
else:
    if not a.customer or not re.fullmatch('[A-Za-z0-9_-]{8,64}',a.customer) or not 1<=a.days<=3650:p.error('Invalid customer or validity')
    payload=f'VORTEX-GOLD-CE|{a.customer}|{int(time.time())+a.days*86400}'.encode()
    sig=run('openssl','dgst','-sha256','-sign',str(key),data=payload)
    print(f'VG1.{url(payload)}.{url(sig)}')
