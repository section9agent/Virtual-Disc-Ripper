#!/usr/bin/env python3
"""Taps through the real APK on an emulator and fails if the app crashes. Usage: smoke.py app.apk outdir"""
import math, os, re, struct, subprocess, sys, tempfile, time
import xml.etree.ElementTree as ET

APK, OUT = sys.argv[1], sys.argv[2]
PKG = 'com.section9agent.vdr'
os.makedirs(OUT, exist_ok=True)
fails = []; shot_no = 0

def adb(*a, binary=False):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=120)
    return r.stdout if binary else (r.stdout + r.stderr).decode('utf-8', 'replace')
sh = lambda c: adb('shell', c)

def shot(name):
    global shot_no
    shot_no += 1
    open(f'{OUT}/{shot_no:02d}-{name}.png', 'wb').write(adb('exec-out', 'screencap', '-p', binary=True))

def nodes():
    for _ in range(4):
        sh('rm -f /sdcard/ui.xml'); sh('uiautomator dump /sdcard/ui.xml')
        try: root = ET.fromstring(sh('cat /sdcard/ui.xml'))
        except ET.ParseError: time.sleep(1); continue
        return [(n.get('text') or '', n.get('content-desc') or '',
                 tuple(map(int, re.findall(r'\d+', n.get('bounds'))))) for n in root.iter('node')]
    return []

def find(label, tries=8, last=False):
    for _ in range(tries):
        hit = [b for t, d, b in nodes() if label in (t, d)] or [b for t, d, b in nodes() if t.startswith(label)]
        if hit:
            x1, y1, x2, y2 = hit[-1 if last else 0]
            return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(1)
    return None

def scroll(label, times):
    for _ in range(times):
        p = find(label, tries=1)
        if p and p[1] < 1950: return p
        sh('input swipe 540 1500 540 900 500'); time.sleep(1)
    return None

def tap(p): sh(f'input tap {p[0]} {p[1]}'); time.sleep(2)

def launch(): sh(f'am start -W -n {PKG}/.MainActivity'); time.sleep(4)

def alive(what):
    log = adb('logcat', '-b', 'crash', '-d')
    if PKG in log or not sh(f'pidof {PKG}').strip():
        shot('CRASH-' + re.sub(r'\W+', '-', what))
        fails.append(f'CRASH: {what}'); print(f'FAIL  {what} crashed\n{log[:3500]}', flush=True)
        adb('logcat', '-b', 'crash', '-c'); launch()
        return False
    print('ok   ', what, flush=True)
    return True

def check(cond, what):
    print('ok   ' if cond else 'FAIL ', what, flush=True)
    if not cond:
        fails.append(what); shot('FAIL-' + re.sub(r'\W+', '-', what))
        print('      on screen:', [t or d for t, d, b in nodes() if t or d][:40], flush=True)

def go(label, what=None, **k):
    p = find(label, **k)
    if not p: check(False, f'find "{label}"'); return None
    tap(p); alive(what or f'tap {label}')
    return p

def playing():
    uid = re.search(r'(?:userId|uid)[=:](\d+)', sh(f'dumpsys package {PKG}')).group(1)
    return any('state:started' in l for l in sh('dumpsys audio').splitlines() if f'u/pid:{uid}/' in l)

# --- a small test disc in Downloads
tmp = tempfile.mkdtemp(); S = 75 * 20
with open(f'{tmp}/smoke.bin', 'wb') as f:
    for hz in (220, 330, 440):
        f.write(b''.join(struct.pack('<hh', *(int(6000 * math.sin(2 * math.pi * hz * i / 44100)),) * 2) for i in range(S * 588)))
cue = 'PERFORMER "Smoke Artist"\nTITLE "Chrono Trigger Original Sound Version"\nFILE "smoke.bin" BINARY\n'
for i, n in enumerate(('Alpha song', 'Beta song', 'Gamma song')):
    cue += f'  TRACK {i+1:02d} AUDIO\n    TITLE "{n}"\n    INDEX 01 00:{20*i:02d}:00\n'
open(f'{tmp}/smoke.cue', 'w').write(cue)
sh('mkdir -p /sdcard/Download/SmokeTest')
for f in ('smoke.bin', 'smoke.cue'): adb('push', f'{tmp}/{f}', f'/sdcard/Download/SmokeTest/{f}')

import zipfile
zipfile.ZipFile(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'xatest.zip')).extractall(tmp)  # XA files with 5 songs each
for f in ('xatest.bin', 'xatest.cue'): adb('push', f'{tmp}/{f}', f'/sdcard/Download/SmokeTest/{f}')

sh('wm size 1080x2340'); sh('wm density 450')   # Galaxy S Ultra default resolution
sh('settings put global hidden_api_policy 1')
print(adb('install', '-r', APK))
sh(f'pm grant {PKG} android.permission.POST_NOTIFICATIONS')
sh(f'appops set {PKG} MANAGE_EXTERNAL_STORAGE allow')
sh('cmd uimode night yes'); adb('logcat', '-b', 'crash', '-c')

launch(); alive('launch'); shot('library-empty-dark')
if go('Settings', last=True):
    shot('settings-dark')
    for i in range(7):
        sh('input swipe 540 1700 540 500 400'); time.sleep(1)
        shot(f'settings-dark-{i+2}')
    alive('scroll all of Settings')
go('Library', last=True)
go('Add Downloads'); time.sleep(3); shot('library-dark')
go('smoke', 'mount a disc'); time.sleep(25); shot('drive-dark')
for _ in range(4): sh('input swipe 540 600 540 1900 200')
if go('Edit', 'open album editor'): shot('edit-album'); go('Cancel')
hide = scroll('Hide matches', 8)
if hide: tap(hide)
row = scroll('01', 6)
check(bool(row), 'track list shown')
if row:
    row = (row[0] + 230, row[1])   # the title, not the number
    tap(row)
    if alive('tap a track'):
        shot('track-tapped'); check(playing(), 'tapping a track plays it')
        tap(row); alive('tap the track again'); check(not playing(), 'tapping it again stops it')
        if go('Edit track'):
            shot('edit-track'); go('Cancel')
go('Game Music', last=True); go('Scan disc for music'); time.sleep(3); shot('game-music-dark')
row = find('Track 02')
if row:
    tap(row); alive('tap a game music item'); check(playing(), 'game music item plays'); shot('game-music-playing')
    tap(row); alive('stop game music'); check(not playing(), 'game music item stops')

go('Library', last=True); go('xatest', 'mount the XA disc'); time.sleep(4)
go('Game Music', last=True); go('B: xatest'); go('Scan disc for music'); time.sleep(3)
lst = scroll('▸ Show 5 songs', 5)
check(bool(lst), 'XA file lists its 5 songs')
if lst:
    tap(lst); alive('open the song list'); shot('xa-songs')
    song = scroll('Song 2', 4)
    check(bool(song), 'songs shown')
    if song:
        tap(song); alive('tap a song'); check(playing(), 'the chosen XA song plays'); shot('xa-song-playing')
        time.sleep(5); check(not playing(), 'it stops at its end')

sh('cmd uimode night no'); time.sleep(3); alive('switch to light mode')
shot('game-music-light')
go('Settings', last=True); shot('settings-light')
go('Library', last=True); shot('library-light')
go('Drives', last=True); shot('drive-light')
sh('input swipe 540 1700 540 400 400'); time.sleep(1); shot('drive-light-bottom')
alive('end of test')
print('\nRESULT:', 'PASS' if not fails else f'{len(fails)} problem(s): ' + '; '.join(fails))
sys.exit(1 if fails else 0)
