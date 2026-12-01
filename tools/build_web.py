#!/usr/bin/env python3
"""Build Cinderwatch XR single-file HTML bundle into app/src/main/assets/cinderwatch/index.html.

Merges pristine upstream reference-cinderwatch/src/*.js with XR overrides/additions from web-src/*.js
and inlines vendor/three.module.min.js using the exact upstream classic wrapper.
"""
import glob
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REF_DIR = os.path.join(ROOT, 'reference-cinderwatch')
WEB_SRC = os.path.join(ROOT, 'web-src')
OUT_HTML = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'cinderwatch', 'index.html')


def three_classic():
    src = open(os.path.join(REF_DIR, 'vendor', 'three.module.min.js'), encoding='utf-8').read()
    i = src.rfind('export{')
    j = src.rfind('}')
    body, names = src[:i], src[i + 7:j]
    pairs = []
    for item in names.split(','):
        item = item.strip()
        if not item:
            continue
        if ' as ' in item:
            local, public = item.split(' as ')
            pairs.append('%s:%s' % (public.strip(), local.strip()))
        else:
            pairs.append('%s:%s' % (item, item))
    out = 'var THREE=(function(){' + body + '\nreturn {' + ','.join(pairs) + '};})();'
    assert '</script' not in out
    return out


def game():
    files = {}
    for path in glob.glob(os.path.join(REF_DIR, 'src', '*.js')):
        files[os.path.basename(path)] = path
    for path in glob.glob(os.path.join(WEB_SRC, '*.js')):
        files[os.path.basename(path)] = path

    parts = []
    for name in sorted(files.keys()):
        src_path = files[name]
        rel = os.path.relpath(src_path, ROOT)
        parts.append('// === ' + rel + ' ===\n' + open(src_path, encoding='utf-8').read())

    code = "(function(){\n'use strict';\n" + '\n'.join(parts) + '\n})();'
    assert '</script' not in code
    return code


def main():
    shell_path = os.path.join(WEB_SRC, 'shell.html')
    if not os.path.exists(shell_path):
        shell_path = os.path.join(REF_DIR, 'src', 'shell.html')
    shell = open(shell_path, encoding='utf-8').read()
    html = shell.replace('/*__THREE__*/', three_classic()).replace('/*__GAME__*/', game())
    os.makedirs(os.path.dirname(OUT_HTML), exist_ok=True)
    with open(OUT_HTML, 'w', encoding='utf-8') as f:
        f.write(html)
    print('Built Cinderwatch XR bundle: %d bytes -> %s' % (len(html), OUT_HTML))


if __name__ == '__main__':
    main()
