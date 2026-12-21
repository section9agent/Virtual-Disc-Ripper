#!/usr/bin/env python3
"""Builds test disc images (all formats) from one PCM stream, so every format must give identical audio."""
import os, struct, sys, wave

D = sys.argv[1]
raw = open(os.path.join(D, 'full.raw'), 'rb').read()
S = 2352

# Layout in sectors, LBA 0 = start of HTOA (track 1 INDEX 00)
HTOA = 300
T = [  # (pregap, length from index1)
    (HTOA, 1523),
    (0, 1177),
    (150, 2340),   # pregap with audio
    (0, 900),
    (75, 1912),
]
tracks = []
lba = 0
for pre, ln in T:
    i0 = lba
    i1 = lba + pre
    tracks.append((i0, i1, i1 + ln))
    lba = i1 + ln
total = lba
pcm = raw[:total * S]
# make the 2nd track's pregap silent-free and track 5 pregap silent
p = bytearray(pcm)
s5 = tracks[4][0]
p[s5 * S:(s5 + 75) * S] = bytes(75 * S)
pcm = bytes(p)
open(os.path.join(D, 'expected.raw'), 'wb').write(pcm)

def msf(n):
    return '%02d:%02d:%02d' % (n // 4500, (n // 75) % 60, n % 75)

titles = ['Neon Boulevard', 'Chrome Sunset', 'Grid Runner', 'Late Night VHS', 'Ocean Drive 1986']

# A) single bin + cue (EAC style, with HTOA)
open(os.path.join(D, 'album.bin'), 'wb').write(pcm)
def cue_single(fname, ftype):
    c = ['REM GENRE "Synthwave"', 'REM DATE 1986', 'PERFORMER "Test Artist"', 'TITLE "Virtual Test Disc"',
         'FILE "%s" %s' % (fname, ftype)]
    for n, (i0, i1, e) in enumerate(tracks, 1):
        c.append('  TRACK %02d AUDIO' % n)
        c.append('    TITLE "%s"' % titles[n - 1])
        c.append('    PERFORMER "Test Artist"')
        if i1 > i0:
            c.append('    INDEX 00 ' + msf(i0))
        c.append('    INDEX 01 ' + msf(i1))
    return '\r\n'.join(c) + '\r\n'
open(os.path.join(D, 'album.cue'), 'w').write(cue_single('album.bin', 'BINARY'))

# B) multi wav, gaps prepended (each file starts at its INDEX 00)
os.makedirs(os.path.join(D, 'multi'), exist_ok=True)
c = ['PERFORMER "Test Artist"', 'TITLE "Virtual Test Disc"']
for n, (i0, i1, e) in enumerate(tracks, 1):
    end = tracks[n][0] if n < len(tracks) else total
    fn = '%02d - %s.wav' % (n, titles[n - 1])
    w = wave.open(os.path.join(D, 'multi', fn), 'wb')
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(44100)
    w.writeframes(pcm[i0 * S:end * S]); w.close()
    c.append('FILE "%s" WAVE' % fn)
    c.append('  TRACK %02d AUDIO' % n)
    c.append('    TITLE "%s"' % titles[n - 1])
    if i1 > i0:
        c.append('    INDEX 00 00:00:00')
    c.append('    INDEX 01 ' + msf(i1 - i0))
open(os.path.join(D, 'multi', 'multi.cue'), 'w').write('\n'.join(c) + '\n')

# C) cue + flac (flac made by the test with ffmpeg)
os.makedirs(os.path.join(D, 'flacimg'), exist_ok=True)
open(os.path.join(D, 'flacimg', 'album.cue'), 'w').write(cue_single('album.flac', 'WAVE'))

# D) CloneCD
os.makedirs(os.path.join(D, 'ccd'), exist_ok=True)
open(os.path.join(D, 'ccd', 'disc.img'), 'wb').write(pcm)
# Note: in a real CloneCD image track 1 index 1 is LBA 0; our HTOA disc has index0=0, index1=300
cc = ['[CloneCD]', 'Version=3', '[Disc]', 'TocEntries=%d' % (len(tracks) + 3), 'Sessions=1', 'DataTracksScrambled=0', 'CDTextLength=0',
      '[Session 1]', 'PreGapMode=0', 'PreGapSubC=0']
e = 0
def entry(point, plba, ctl=0):
    global e
    m = (plba + 150)
    cc.extend(['[Entry %d]' % e, 'Session=1', 'Point=0x%02x' % point, 'ADR=0x01', 'Control=0x%02x' % ctl, 'TrackNo=0',
               'AMin=0', 'ASec=0', 'AFrame=0', 'ALBA=-150', 'Zero=0', 'PMin=%d' % (m // 4500), 'PSec=%d' % ((m // 75) % 60),
               'PFrame=%d' % (m % 75), 'PLBA=%d' % plba])
    e += 1
entry(0xA0, 0); entry(0xA1, 0); entry(0xA2, total)
for n, (i0, i1, en) in enumerate(tracks, 1):
    entry(n, i1)
for n, (i0, i1, en) in enumerate(tracks, 1):
    cc.extend(['[TRACK %d]' % n, 'MODE=0'])
    if i1 > i0: cc.append('INDEX 0=%d' % i0)
    cc.append('INDEX 1=%d' % i1)
open(os.path.join(D, 'ccd', 'disc.ccd'), 'w').write('\r\n'.join(cc) + '\r\n')

# E) cdrdao TOC with big-endian raw audio
os.makedirs(os.path.join(D, 'toc'), exist_ok=True)
be = bytearray(pcm)
be[0::2], be[1::2] = pcm[1::2], pcm[0::2]
open(os.path.join(D, 'toc', 'data.bin'), 'wb').write(bytes(be))
tc = ['CD_DA', '', 'CD_TEXT {', '  LANGUAGE_MAP { 0 : EN }', '  LANGUAGE 0 {', '    TITLE "Virtual Test Disc"', '    PERFORMER "Test Artist"', '  }', '}']
for n, (i0, i1, en) in enumerate(tracks, 1):
    tc.append('')
    tc.append('TRACK AUDIO')
    tc.append('CD_TEXT { LANGUAGE 0 { TITLE "%s" } }' % titles[n - 1])
    length = (tracks[n][0] if n < len(tracks) else total) - i0
    tc.append('FILE "data.bin" %s %s' % (msf(i0), msf(length)))
    if i1 > i0:
        tc.append('START %s' % msf(i1 - i0))
open(os.path.join(D, 'toc', 'data.toc'), 'w').write('\n'.join(tc) + '\n')

# F) Enhanced CD: audio session + data session (2nd session)
os.makedirs(os.path.join(D, 'enh'), exist_ok=True)
open(os.path.join(D, 'enh', 'enh (Track 1).bin'), 'wb').write(pcm[tracks[0][1] * S:])
datasec = bytearray()
sync = bytes([0] + [0xFF] * 10 + [0])
for k in range(3000):
    datasec += sync + bytes([0, 2, 0, 1]) + bytes(2336)
open(os.path.join(D, 'enh', 'enh (Track 6).bin'), 'wb').write(bytes(datasec))
ec = ['REM SESSION 01', 'FILE "enh (Track 1).bin" BINARY']
for n, (i0, i1, en) in enumerate(tracks, 1):
    ec.append('  TRACK %02d AUDIO' % n)
    if n > 1 and i1 > i0: ec.append('    INDEX 00 ' + msf(i0 - tracks[0][1]))
    ec.append('    INDEX 01 ' + msf(i1 - tracks[0][1]))
ec += ['REM LEAD-OUT 01:30:00', 'REM SESSION 02', 'REM LEAD-IN 01:00:00', 'REM PREGAP 00:02:00',
       'FILE "enh (Track 6).bin" BINARY', '  TRACK 06 MODE1/2352', '    INDEX 01 00:00:00']
open(os.path.join(D, 'enh', 'enh.cue'), 'w').write('\n'.join(ec) + '\n')

# G) ISO
os.makedirs(os.path.join(D, 'iso'), exist_ok=True)
iso = bytearray(2048 * 40)
iso[16 * 2048:16 * 2048 + 6] = b'\x01CD001'
open(os.path.join(D, 'iso', 'data.iso'), 'wb').write(bytes(iso))

# H) Nero NRG v2 (DAOX + CUEX), audio after a 300 KB "header" area like Nero does
os.makedirs(os.path.join(D, 'nrg'), exist_ok=True)
base = 307200
body = bytes(base) + pcm
def bcd(n): return ((n // 10) << 4) | (n % 10)
cuex = b''
cuex += struct.pack('>BBBBi', 0x01, 0, 0, 0, -150)
for n, (i0, i1, en) in enumerate(tracks, 1):
    if n == 1:
        cuex += struct.pack('>BBBBi', 0x01, bcd(n), 0, 0, -150)
    elif i1 > i0:
        cuex += struct.pack('>BBBBi', 0x01, bcd(n), 0, 0, i0 - HTOA)
    cuex += struct.pack('>BBBBi', 0x01, bcd(n), 1, 0, i1 - HTOA)
cuex += struct.pack('>BBBBi', 0x01, 0xAA, 1, 0, total - HTOA)
dao = struct.pack('>I', 0) + b'\x00' * 14 + b'\x00\x00' + bytes([1, len(tracks)])
for n, (i0, i1, en) in enumerate(tracks, 1):
    end = tracks[n][0] if n < len(tracks) else total
    dao += b'\x00' * 12 + struct.pack('>HB3x', 2352, 7) + struct.pack('>QQQ', base + i0 * S, base + i1 * S, base + end * S)
chunks = b'CUEX' + struct.pack('>I', len(cuex)) + cuex + b'DAOX' + struct.pack('>I', len(dao)) + dao + b'END!' + struct.pack('>I', 0)
nrg = body + chunks + b'NER5' + struct.pack('>Q', len(body))
open(os.path.join(D, 'nrg', 'disc.nrg'), 'wb').write(nrg)

# I) Alcohol MDS v1.3 + MDF
os.makedirs(os.path.join(D, 'mds'), exist_ok=True)
open(os.path.join(D, 'mds', 'disc.mdf'), 'wb').write(pcm[HTOA * S:])
hdr = bytearray(0x58)
hdr[0:16] = b'MEDIA DESCRIPTOR'; hdr[16] = 1; hdr[17] = 3
struct.pack_into('<H', hdr, 0x14, 1)
struct.pack_into('<I', hdr, 0x50, 0x58)
nt = len(tracks)
sess = bytearray(24)
tb_off = 0x58 + 24
struct.pack_into('<iiHBBHHII', sess, 0, -150, total - HTOA, 1, nt + 3, 3, 1, nt, 0, tb_off)
blocks = bytearray()
extra_off = tb_off + 80 * (nt + 3)
footer_off = extra_off + 8 * nt
name_off = footer_off + 16
for pt in (0xA0, 0xA1, 0xA2):
    b = bytearray(80); b[2] = 0x10; b[4] = pt; blocks += b
for n, (i0, i1, en) in enumerate(tracks, 1):
    b = bytearray(80)
    b[0] = 0xA9; b[1] = 0; b[2] = 0x10; b[4] = n
    struct.pack_into('<I', b, 12, extra_off + 8 * (n - 1))
    struct.pack_into('<H', b, 16, 2352)
    struct.pack_into('<I', b, 36, i1 - HTOA)
    struct.pack_into('<Q', b, 40, (i1 - HTOA) * S)
    struct.pack_into('<I', b, 48, 1)
    struct.pack_into('<I', b, 52, footer_off)
    blocks += b
extras = bytearray()
for n, (i0, i1, en) in enumerate(tracks, 1):
    end = tracks[n][1] if n < len(tracks) else total
    nxt_pre = (tracks[n][1] - tracks[n][0]) if n < len(tracks) else 0
    pre = 0 if n == 1 else i1 - i0
    extras += struct.pack('<II', pre, (tracks[n][0] if n < len(tracks) else total) - i1)
footer = struct.pack('<IIII', name_off, 0, 0, 0)
mds = bytes(hdr) + bytes(sess) + bytes(blocks) + bytes(extras) + footer + b'*.mdf\x00'
open(os.path.join(D, 'mds', 'disc.mds'), 'wb').write(mds)

# expected per-track ranges (gaps appended) for checking
with open(os.path.join(D, 'ranges.txt'), 'w') as f:
    for n, (i0, i1, en) in enumerate(tracks, 1):
        nxt = tracks[n][1] if n < len(tracks) else total
        f.write('%d %d %d %d\n' % (n, i0, i1, nxt))
print('total sectors', total)
