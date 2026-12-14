import os,re,sys
from PIL import Image
PARAM=re.compile(r'^\s*#pragma\s+parameter\s+(\w+)\s+"([^"]*)"\s+(\S+)\s+(\S+)\s+(\S+)(?:\s+(\S+))?')
def read(path,depth=0):
    merged={};own={}
    for raw in open(path,errors='ignore'):
        m=re.match(r'^\s*#reference\s+"?([^"]+)"?\s*$',raw)
        if m:
            merged.update(read(os.path.normpath(os.path.join(os.path.dirname(path),m.group(1).strip().replace('\\','/'))),depth+1));continue
        line=raw;q=False
        for i,c in enumerate(line):
            if c=='"': q=not q
            elif not q and (c=='#' or line[i:i+2]=='//'): line=line[:i];break
        line=line.strip()
        if '=' not in line or line.index('=')==0: continue
        k,v=line.split('=',1);own[k.strip()]=v.strip().strip('"').strip()
    for k in list(own):
        if re.fullmatch(r'shader\d+',k): own[k]=os.path.normpath(os.path.join(os.path.dirname(path),own[k].replace('\\','/')))
    for n in [x.strip() for x in own.get('textures','').split(';') if x.strip()]:
        if n in own: own[n]=os.path.normpath(os.path.join(os.path.dirname(path),own[n].replace('\\','/')))
    merged.update(own);return merged
def b(v):
    if v is None: return None
    v=v.lower(); return True if v in('true','1') else False if v in('false','0') else None
def st(v): return {'source':0,'viewport':1,'absolute':2}.get((v or '').lower(),-1)
def wr(v): return {'repeat':1,'mirrored_repeat':2}.get((v or '').lower(),0)
def fnum(v,d):
    try: return float(v)
    except: return d
preset=sys.argv[1]; out=sys.argv[2]; overrides=dict(a.split('=') for a in sys.argv[3:])
k=read(preset); n=int(k['shaders']); lines=[]; files=[]
for i in range(n):
    f=k['shader%d'%i]; files.append(f)
    flt=b(k.get('filter_linear%d'%i)); flt=-1 if flt is None else int(flt)
    stype=k.get('scale_type%d'%i); sc=fnum(k.get('scale%d'%i),None)
    sx=fnum(k.get('scale_x%d'%i), sc if sc is not None else 1.0); sy=fnum(k.get('scale_y%d'%i), sc if sc is not None else 1.0)
    lines.append('pass\t%s\t%d %d %d %f %f %d %d %d %d %d %s'%(f,flt,st(k.get('scale_type_x%d'%i) or stype),st(k.get('scale_type_y%d'%i) or stype),sx,sy,wr(k.get('wrap_mode%d'%i)),int(bool(b(k.get('float_framebuffer%d'%i)))),int(bool(b(k.get('srgb_framebuffer%d'%i)))),int(bool(b(k.get('mipmap_input%d'%i)))),int(k.get('frame_count_mod%d'%i,0) or 0),k.get('alias%d'%i) or '-'))
for i,name in enumerate([x.strip() for x in k.get('textures','').split(';') if x.strip()]):
    im=Image.open(k[name]).convert('RGBA'); raw='' + os.path.join(os.path.dirname(os.path.abspath(out)), 'lut') + '%d.raw'%i; open(raw,'wb').write(im.tobytes())
    lines.append('lut\t%s\t%d %d %d %d %d %s'%(name,im.width,im.height,int(bool(b(k.get(name+'_linear')))),int(bool(b(k.get(name+'_mipmap')))),wr(k.get(name+'_wrap_mode')),raw))
seen=set()
for f in files:
    for l in open(f,errors='ignore'):
        m=PARAM.match(l)
        if m and m.group(1) not in seen:
            seen.add(m.group(1)); v=overrides.get(m.group(1), k.get(m.group(1), m.group(3)))
            lines.append('param\t%s\t%s'%(m.group(1),v))
fl=b(k.get('filter_linear%d'%n)); lines.append('final\t%d'%(-1 if fl is None else int(fl)))
lines.append('feedback\t%s'%k.get('feedback_pass','-1'))
open(out,'w').write('\n'.join(lines)+'\n')
