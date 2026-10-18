import struct
def read_dbf(path):
    f=open(path,'rb'); h=f.read(32)
    n,hl,rl=struct.unpack('<IHH',h[4:12]); fields=[]
    while True:
        b=f.read(32)
        if b[0]==0x0D: break
        fields.append((b[:11].split(b'\0')[0].decode(),chr(b[11]),b[16]))
    f.seek(hl); out=[]
    for _ in range(n):
        r=f.read(rl); pos=1; d={}
        for nm,t,ln in fields:
            v=r[pos:pos+ln].decode('utf-8','replace').strip(); pos+=ln
            d[nm]=v
        out.append(d)
    return out
def read_shp(path):
    f=open(path,'rb').read(); pos=100; shapes=[]
    while pos<len(f):
        num,clen=struct.unpack('>II',f[pos:pos+8]); pos+=8; c=f[pos:pos+clen*2]; pos+=clen*2
        st=struct.unpack('<i',c[:4])[0]
        if st in (5,15,25):
            bbox=struct.unpack('<4d',c[4:36]); np_,npt=struct.unpack('<ii',c[36:44])
            parts=list(struct.unpack('<%di'%np_,c[44:44+4*np_])); o=44+4*np_
            pts=[struct.unpack('<2d',c[o+16*i:o+16*i+16]) for i in range(npt)]
            parts.append(npt); rings=[pts[parts[i]:parts[i+1]] for i in range(np_)]
            shapes.append(('poly',bbox,rings))
        elif st in (1,11,21):
            shapes.append(('point',None,struct.unpack('<2d',c[4:20])))
        else: shapes.append((None,None,None))
    return shapes
