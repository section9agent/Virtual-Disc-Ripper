#!/usr/bin/env python3
"""Fake game discs (PS1 bin/cue with XA, PS2 ISO, Dreamcast GDI, Sega CD cue) for the game-music scanner test."""
import io, os, struct, subprocess, sys
import pycdlib
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import console_audio

D = sys.argv[1]
pcm = open(os.path.join(D, 'expected.raw'), 'rb').read()
S = 2352
SYNC = bytes([0] + [0xFF] * 10 + [0])

def tone(seconds, f=440):
    import math
    n = int(44100 * seconds)
    return b''.join(struct.pack('<hh', int(9000 * math.sin(2 * math.pi * f * i / 44100)), int(9000 * math.sin(2 * math.pi * f * 1.5 * i / 44100))) for i in range(n))

def ff(args, inp):
    return subprocess.run(['ffmpeg', '-loglevel', 'error', '-f', 's16le', '-ar', '44100', '-ac', '2', '-i', '-'] + args + ['-'],
                          input=inp, capture_output=True, check=True).stdout

def clip(start_s, secs):
    return pcm[int(start_s * 44100) * 4: int((start_s + secs) * 44100) * 4]

def mono_samples(raw_bytes, rate):
    out = ff(['-ar', str(rate), '-ac', '1', '-f', 's16le'], raw_bytes)
    return list(struct.unpack('<%dh' % (len(out) // 2), out))

def stereo_samples(raw_bytes, rate):
    out = ff(['-ar', str(rate), '-ac', '2', '-f', 's16le'], raw_bytes)
    v = struct.unpack('<%dh' % (len(out) // 2), out)
    return list(v[0::2]), list(v[1::2])

def adx(raw_bytes):
    # write to a real file so ffmpeg can fill in the sample count in the header
    import tempfile
    with tempfile.NamedTemporaryFile(suffix='.adx', delete=False) as t:
        path = t.name
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-f', 's16le', '-ar', '44100', '-ac', '2', '-i', '-',
                    '-c:a', 'adpcm_adx', path], input=raw_bytes, check=True)
    data = open(path, 'rb').read()
    os.unlink(path)
    return data

def afs(entries):
    n = len(entries)
    off = 0x800
    table, body = b'', b''
    for e in entries:
        table += struct.pack('<II', off + len(body), len(e))
        body += e + bytes((-len(e)) % 0x800)
    head = b'AFS\0' + struct.pack('<I', n) + table
    return head + bytes(0x800 - len(head)) + body

VAG_TITLE = console_audio.vag(mono_samples(clip(2, 6), 22050), 22050, b'TITLE')
XL, XR = stereo_samples(clip(10, 8), 37800)
XA_PAYLOADS = console_audio.xa_sectors(XL, XR)
print('XA sectors', len(XA_PAYLOADS), 'VAG bytes', len(VAG_TITLE))

def adx_like(size):
    # 0x8000 signature like a real ADX header, rest is filler
    return b'\x80\x00\x00\x20\x03\x12\x04\x02' + bytes(range(256)) * (size // 256)

def build_iso(files, sysarea=None):
    iso = pycdlib.PyCdlib()
    iso.new(interchange_level=1, vol_ident='TESTGAME')
    dirs = set()
    for path, data in files:
        parts = path.split('/')
        for k in range(1, len(parts)):
            d = '/' + '/'.join(parts[:k])
            if d not in dirs:
                iso.add_directory(d)
                dirs.add(d)
        iso.add_fp(io.BytesIO(data), len(data), '/' + path + ';1')
    out = io.BytesIO()
    iso.write_fp(out)
    iso.close()
    b = bytearray(out.getvalue())
    if sysarea:
        b[0:len(sysarea)] = sysarea
    return bytes(b)

def iso_file_extents(img):
    """Returns {path: (lba, size)} by reading the image back."""
    iso = pycdlib.PyCdlib()
    iso.open_fp(io.BytesIO(img))
    res = {}
    for root, dirs, fs in iso.walk(iso_path='/'):
        for f in fs:
            p = (root.rstrip('/') + '/' + f).lstrip('/')
            rec = iso.get_record(iso_path='/' + p)
            res[p.split(';')[0]] = (rec.extent_location(), rec.data_length)
    iso.close()
    return res

def mode2_raw(img, xa_files, payloads=None):
    """Converts a 2048 ISO into raw Mode 2 sectors; sectors of xa_files become Form 2 audio sectors."""
    ext = iso_file_extents(img)
    xa = {}
    for p in xa_files:
        lba, size = ext[p]
        for k in range((size + 2047) // 2048):
            xa[lba + k] = (payloads or {}).get(p, [None] * 100000)[k] if payloads and p in payloads and k < len(payloads[p]) else None
    out = bytearray()
    for i in range(len(img) // 2048):
        m, s, f = (i + 150) // 4500, ((i + 150) // 75) % 60, (i + 150) % 75
        bcd = lambda v: ((v // 10) << 4) | (v % 10)
        hdr = SYNC + bytes([bcd(m), bcd(s), bcd(f), 2])
        if i in xa:
            if xa[i] is not None:
                out += hdr + xa[i]
            else:
                sub = bytes([1, 1, 0x64, 0x01]) * 2   # form 2, audio, real-time
                out += hdr + sub + img[i * 2048:(i + 1) * 2048] + bytes(2324 - 2048) + bytes(4)
        else:
            sub = bytes([0, 0, 0x08, 0]) * 2      # form 1 data
            out += hdr + sub + img[i * 2048:(i + 1) * 2048] + bytes(280)
    return bytes(out)

def mode1_raw(img):
    out = bytearray()
    for i in range(len(img) // 2048):
        out += SYNC + bytes([0, 2, 0, 1]) + img[i * 2048:(i + 1) * 2048] + bytes(288)
    return bytes(out)

audio1 = pcm[300 * S: 1823 * S]  # track 1 of the music test disc

# ---------- PS1: bin/cue, Mode 2 data + 1 audio track
os.makedirs(os.path.join(D, 'ps1'), exist_ok=True)
files = [
    ('SYSTEM.CNF', b'BOOT = cdrom:\\SLUS_012.34;1\r\nTCB = 4\r\nEVENT = 10\r\n'),
    ('SLUS_012.34', bytes(40000)),
    ('MUSIC/BGM01.XA', bytes(2048 * len(XA_PAYLOADS))),
    ('XA/STAGE2.BIN', bytes(range(256)) * 300),
    ('SOUND/TITLE.VAG', VAG_TITLE),
    ('SE/SE01.VAG', b'VAGp' + bytes(5000)),
    ('MOVIE/INTRO.STR', bytes(range(256)) * 400),
    ('SEQ/MAIN.SEQ', b'pQES' + bytes(3000)),
    ('DATA/LEVEL.DAT', bytes(70000)),
]
img = build_iso(files)
raw = mode2_raw(img, ['MUSIC/BGM01.XA', 'XA/STAGE2.BIN', 'MOVIE/INTRO.STR'], {'MUSIC/BGM01.XA': XA_PAYLOADS})
open(os.path.join(D, 'ps1', 'Test Game (Track 1).bin'), 'wb').write(raw)
open(os.path.join(D, 'ps1', 'Test Game (Track 2).bin'), 'wb').write(audio1)
open(os.path.join(D, 'ps1', 'Test Game.cue'), 'w').write(
    'FILE "Test Game (Track 1).bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n'
    'FILE "Test Game (Track 2).bin" BINARY\n  TRACK 02 AUDIO\n    INDEX 00 00:00:00\n    INDEX 01 00:02:00\n')

# ---------- PS2: DVD-style 2048 ISO
os.makedirs(os.path.join(D, 'ps2'), exist_ok=True)
files = [
    ('SYSTEM.CNF', b'BOOT2 = cdrom0:\\SLUS_208.88;1\r\nVER = 1.00\r\nVMODE = NTSC\r\n'),
    ('SLUS_208.88', bytes(50000)),
    ('SOUND/BGM/STAGE1.ADS', b'SShd' + bytes(60000)),
    ('SOUND/BGM/BOSS.VPK', b' KPV' + bytes(40000)),
    ('SOUND/VOICE/V0001.VAG', b'VAGp' + bytes(4000)),
    ('SOUND/SE.HD', bytes(2000)), ('SOUND/SE.BD', bytes(9000)),
    ('MOVIE/OPEN.PSS', bytes(50000)),
]
open(os.path.join(D, 'ps2', 'Test PS2 Game.iso'), 'wb').write(build_iso(files))

# ---------- Dreamcast GDI: track 1 data (low density), track 2 audio, track 3 HD area at LBA 45000
os.makedirs(os.path.join(D, 'dc'), exist_ok=True)
ip = bytearray(0x8000)
ip[0:16] = b'SEGA SEGAKATANA '
ip[0x30:0x38] = b'JUE     '
ip[0x40:0x4A] = b'T-1234N   '
ip[0x80:0x80 + 128] = b'TEST DREAMCAST GAME'.ljust(128)
files = [
    ('1ST_READ.BIN', bytes(80000)),
    ('SOUND/BGMTITLE.ADX', adx(clip(20, 8))),
    ('SOUND/STAGE.AFS', afs([adx(clip(30, 5)), adx(clip(40, 5))])),
    ('SOUND/VOICE.AFS', b'AFS\x00' + bytes(20000)),
    ('SOUND/MAIN.MLT', b'SMLT' + bytes(9000)),
    ('MOVIE/OP.SFD', bytes(40000)),
]
dcimg = bytearray(build_iso(files, sysarea=bytes(ip)))
# make every extent absolute (FAD = 45000 + 150 + logical) like a real GD-ROM
DELTA = 45150
def patch_dirs(b):
    pvd = 16 * 2048
    def fix_record(off):
        e = struct.unpack_from('<I', b, off + 2)[0]
        struct.pack_into('<I', b, off + 2, e + DELTA)
        struct.pack_into('>I', b, off + 6, e + DELTA)
        return e
    seen = set()
    def walk(ext, ln):
        if ext in seen: return
        seen.add(ext)
        p = ext * 2048
        end = p + ln
        while p < end:
            rl = b[p]
            if rl == 0:
                p = (p // 2048 + 1) * 2048
                continue
            e = struct.unpack_from('<I', b, p + 2)[0]
            size = struct.unpack_from('<I', b, p + 10)[0]
            flags = b[p + 25]
            nl = b[p + 32]
            name = b[p + 33:p + 33 + nl]
            fix_record(p)
            if flags & 2 and name not in (b'\x00', b'\x01'):
                walk(e, size)
            p += rl
    root_ext = struct.unpack_from('<I', b, pvd + 156 + 2)[0]
    root_len = struct.unpack_from('<I', b, pvd + 156 + 10)[0]
    walk(root_ext, root_len)
    fix_record(pvd + 156)
patch_dirs(dcimg)
open(os.path.join(D, 'dc', 'track01.bin'), 'wb').write(mode1_raw(build_iso([('README.TXT', b'hi')])))
open(os.path.join(D, 'dc', 'track02.raw'), 'wb').write(bytes(150 * S) + audio1[:600 * S])
open(os.path.join(D, 'dc', 'track03.bin'), 'wb').write(mode1_raw(bytes(dcimg)))
open(os.path.join(D, 'dc', 'disc.gdi'), 'w').write('3\n1 0 4 2352 track01.bin 0\n2 600 0 2352 track02.raw 0\n3 45000 4 2352 track03.bin 0\n')

# ---------- Sega CD: Mode 1 data track starting with SEGADISCSYSTEM + 1 audio track
os.makedirs(os.path.join(D, 'segacd'), exist_ok=True)
hdr = bytearray(0x8000)
hdr[0:16] = b'SEGADISCSYSTEM  '
hdr[0x100:0x110] = b'SEGA MEGA DRIVE '
hdr[0x150:0x180] = b'TEST SEGA CD GAME'.ljust(48)
hdr[0x180:0x18E] = b'GM T-12345 -00'
hdr[0x1F0:0x1F3] = b'U  '
scd = build_iso([('FMV/INTRO.CPK', bytes(30000)), ('PCM/SONG1.PCM', bytes(40000)), ('DATA.BIN', bytes(9000))], sysarea=bytes(hdr))
open(os.path.join(D, 'segacd', 'Test Sega CD.iso'), 'wb').write(scd)
open(os.path.join(D, 'segacd', 'Test Sega CD (Track 2).bin'), 'wb').write(audio1)
open(os.path.join(D, 'segacd', 'Test Sega CD.cue'), 'w').write(
    'FILE "Test Sega CD.iso" BINARY\n  TRACK 01 MODE1/2048\n    INDEX 01 00:00:00\n'
    'FILE "Test Sega CD (Track 2).bin" BINARY\n  TRACK 02 AUDIO\n    PREGAP 00:02:00\n    INDEX 01 00:00:00\n')
print('game images ok')
