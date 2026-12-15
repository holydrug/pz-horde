#!/bin/bash
# ./pack.sh [jar] -> dist/pz-horde-<дата>-<хеш>.zip
set -e; cd "$(dirname "$(readlink -f "$0")")/.."; J=${1:-build/all/pz-horde.jar}; [ -f "$J" ] || { echo "нет $J"; exit 1; }; mkdir -p dist
python3 -I - "$J" <<'P'
import sys,zipfile,hashlib,time,glob,os
jar=open(sys.argv[1],'rb').read(); h=hashlib.sha256(jar).hexdigest()[:8]
z=zipfile.ZipFile(sys.argv[1]); names=z.namelist()
bad=[n for n in names if not (n.startswith(('pzhorde/','horde/','META-INF/')) )]
if bad or 'horde/hash' not in names: sys.exit(f'в jar лишнее или нет хешей: {bad[:5]}')
mods=z.read('horde/modules').decode().split()
def cmd(a,t): return ('@echo off\r\nchcp 65001 >nul\r\ntitle pz-horde\r\nif not exist "%~dp0pz-horde.ps1" goto unpack\r\npowershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0pz-horde.ps1" '+a+' %*\r\nexit /b %errorlevel%\r\n:unpack\r\necho Сначала распакуйте весь архив в папку и запустите файл оттуда.\r\npause\r\nexit /b 1\r\n').encode()
F={'1 Установить патч.cmd':cmd('install',0),'2 Удалить патч.cmd':cmd('uninstall',0),'3 Включить или выключить.cmd':cmd('toggle',0),
 'pz-horde.jar':jar,'pz-horde.ps1':b'\xef\xbb\xbf'+open('installer/files/pz-horde.ps1',encoding='utf-8').read().replace('\n','\r\n').encode(),
 'ПРОЧТИ.txt':b'\xef\xbb\xbf'+(open('installer/README.md',encoding='utf-8').read().replace('**','').replace('`','').replace('# ','')+f'\nСборка {h}, модули: {", ".join(mods)}\n').replace('\n','\r\n').encode()}
out=f'dist/pz-horde-{time.strftime("%Y%m%d")}-{h}.zip'
with zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED) as o:
  for n,b in F.items(): o.writestr('pz-horde/'+n,b)
print(out,os.path.getsize(out),'байт; модули',mods)
P
