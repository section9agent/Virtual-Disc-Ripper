#!/usr/bin/env python3
"""Prints small contact sheets of the screenshots into the log as base64 JPEG. Usage: preview.py dir"""
import base64, glob, io, sys
from PIL import Image
files = sorted(glob.glob(sys.argv[1] + '/*.png'))
for k in range(0, len(files), 5):
    group = files[k:k + 5]
    sheet = Image.new('RGB', (5 * 420, 900))
    for i, f in enumerate(group):
        try: sheet.paste(Image.open(f).convert('RGB').resize((412, 893)), (i * 420, 0))
        except Exception as e: print('skip', f, e)
    b = io.BytesIO(); sheet.save(b, 'JPEG', quality=70)
    print(f'::group::Sheet {k // 5 + 1}: ' + ', '.join(f.split('/')[-1] for f in group))
    d = base64.b64encode(b.getvalue()).decode()
    for j in range(0, len(d), 4000): print(f'SHEET{k // 5 + 1}:' + d[j:j + 4000])
    print('::endgroup::')
