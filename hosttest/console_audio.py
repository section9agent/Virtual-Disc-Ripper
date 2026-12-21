"""Tiny encoders for test files: Sony PS-ADPCM (VAG) and CD-XA ADPCM sectors. Quality is fine for tests."""
import struct

FILT = [(0, 0), (60, 0), (115, -52), (98, -55), (122, -60)]


def _enc_block(x, s1, s2, filters, nshift=12):
    """Closed-loop search for the best filter/shift for 28 samples. Returns (filter, shift, nibbles, s1, s2)."""
    best = None
    for f in filters:
        k0, k1 = FILT[f]
        for shift in range(nshift + 1):
            p1, p2, err, nib = s1, s2, 0, []
            scale = 1 << (12 - shift)
            for v in x:
                pred = (p1 * k0 + p2 * k1 + 32) >> 6
                n = int(round((v - pred) / scale))
                n = max(-8, min(7, n))
                d = max(-32768, min(32767, n * scale + pred))
                err += (d - v) * (d - v)
                nib.append(n & 15)
                p2, p1 = p1, d
                if best is not None and err >= best[0]:
                    break
            else:
                if best is None or err < best[0]:
                    best = (err, f, shift, nib, p1, p2)
    _, f, shift, nib, p1, p2 = best
    return f, shift, nib, p1, p2


def vag(samples, rate, name=b'TEST'):
    """Mono 16-bit samples -> .VAG file bytes."""
    body = bytearray(16)  # leading silent frame
    s1 = s2 = 0
    for i in range(0, len(samples), 28):
        x = list(samples[i:i + 28]) + [0] * (28 - len(samples[i:i + 28]))
        f, sh, nib, s1, s2 = _enc_block(x, s1, s2, (0, 1, 2, 3))
        flag = 1 if i + 28 >= len(samples) else 0
        body += bytes([(f << 4) | sh, flag]) + bytes(nib[j] | (nib[j + 1] << 4) for j in range(0, 28, 2))
    hdr = b'VAGp' + struct.pack('>I', 0x20) + bytes(4) + struct.pack('>I', len(body)) + struct.pack('>I', rate) + bytes(12) + name.ljust(16, b'\0')
    return hdr + bytes(body)


def xa_sectors(left, right, file_no=1, channel=0):
    """Stereo 37.8 kHz 16-bit samples -> list of 2336-byte Mode 2 Form 2 payloads (subheader + 2324 data)."""
    out = []
    st = {'L': [0, 0], 'R': [0, 0]}
    n = len(left)
    per_group = 28 * 4      # 4 sound units per channel per group (8 units, L/R alternating)
    pos = 0
    sector = bytearray()
    groups = 0
    while pos < n:
        params = []
        units = []
        for u in range(4):
            for ch, src in (('L', left), ('R', right)):
                x = list(src[pos + u * 28: pos + u * 28 + 28])
                x += [0] * (28 - len(x))
                f, sh, nib, a, b = _enc_block(x, st[ch][0], st[ch][1], (0, 1, 2, 3))
                st[ch] = [a, b]
                params.append((f << 4) | sh)
                units.append(nib)
        g = bytearray(128)
        g[0:4] = bytes(params[0:4]); g[4:8] = bytes(params[0:4])
        g[8:12] = bytes(params[4:8]); g[12:16] = bytes(params[4:8])
        for w in range(28):
            for j in range(4):
                g[16 + w * 4 + j] = units[2 * j][w] | (units[2 * j + 1][w] << 4)
        sector += g
        groups += 1
        pos += per_group
        if groups == 18 or pos >= n:
            sector += bytes(2304 - len(sector)) if len(sector) < 2304 else b''
            last = pos >= n
            sm = 0x64 | (0x81 if last else 0)   # form 2 + audio + real-time (+ EOR/EOF on the last one)
            sub = bytes([file_no, channel, sm, 0x01]) * 2   # coding: stereo, 37.8 kHz, 4-bit
            out.append(sub + bytes(sector) + bytes(20) + bytes(4))
            sector = bytearray()
            groups = 0
    return out
