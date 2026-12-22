# PS1-style disc: SONGS.XA holds 5 songs: channels 0-3 interleaved, and channel 0 starts a second song after an EOF
import sys,math,io,os,struct
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); import console_audio as ca
import pycdlib
def tone(hz,sec):
    n=int(37800*sec); v=[int(9000*math.sin(2*math.pi*hz*i/37800)*min(1,i/500,(n-i)/500)) for i in range(n)]; return v,v
def song(hz,sec,ch): return ca.xa_sectors(*tone(hz,sec),file_no=1,channel=ch)
ch=[song(262,2.5,0)+song(523,1.5,0),song(330,4,1),song(392,3,2),song(494,2,3)]
L=max(map(len,ch)); null=bytes([1,0xFF,0x20,0])*2+bytes(2328)
sec=[c[k] if k<len(c) else null for k in range(L) for c in ch]
print('sectors',[len(c) for c in ch])
files=[('SYSTEM.CNF',b'BOOT = cdrom:\\SLUS_000.99;1\r\n'),('SLUS_000.99',bytes(4096)),('SONGS.XA',bytes(2048*len(sec))),('BGM.BIN',bytes(2048*len(sec)))]
iso=pycdlib.PyCdlib(); iso.new(interchange_level=1,vol_ident='XATEST')
for n,d in files: iso.add_fp(io.BytesIO(d),len(d),'/'+n+';1')
o=io.BytesIO(); iso.write_fp(o); img=o.getvalue()
at={iso.get_record(iso_path='/'+n+';1').extent_location()+k:sec[k] for n in('SONGS.XA','BGM.BIN') for k in range(len(sec))}
out=bytearray(); bcd=lambda v:((v//10)<<4)|v%10
for i in range(len(img)//2048):
    a=i+150; h=bytes([0]+[255]*10+[0,bcd(a//4500),bcd(a//75%60),bcd(a%75),2])
    out+=h+(at[i] if i in at else bytes([0,0,8,0])*2+img[i*2048:i*2048+2048]+bytes(280))
d=sys.argv[1]; os.makedirs(d,exist_ok=True)
open(d+'/xatest.bin','wb').write(out); open(d+'/xatest.cue','w').write('FILE "xatest.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n'); print(len(out))
