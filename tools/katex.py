"""Extract only KaTeX's browser distribution, WOFF2 fonts and license from Maven Central."""
import os
import re
import sys
from pathlib import Path
from zipfile import ZipFile

from pack import fetch

VERSION = '0.18.11'
JAR = f'katex-{VERSION}.jar'
URL = f'https://repo.maven.apache.org/maven2/org/webjars/npm/katex/{VERSION}/{JAR}'
SHA256 = '1e75c3298531e09896fa81098ad1262c740a178ecee04f681f31a018d9d2e214'


def prepare(assets):
    jar = fetch(JAR, URL, SHA256, os.environ.get('OMP_POCKET_OFFLINE') == 'true')
    base = f'META-INF/resources/webjars/katex/{VERSION}/'
    katex = assets / 'katex'
    notices = assets / 'notices'
    (katex / 'fonts').mkdir(parents=True, exist_ok=True)
    notices.mkdir(exist_ok=True)
    with ZipFile(jar) as archive:
        (notices / 'KaTeX.txt').write_bytes(archive.read(base + 'LICENSE'))
        (katex / 'katex.min.js').write_bytes(archive.read(base + 'dist/katex.min.js'))
        css = archive.read(base + 'dist/katex.min.css').decode('utf-8')
        for font in re.findall(r'url\((fonts/KaTeX_[\w-]+\.woff2)\)', css):
            (katex / font).write_bytes(archive.read(base + 'dist/' + font))
        (katex / 'katex.min.css').write_text(css, encoding='utf-8')


if __name__ == '__main__':
    prepare(Path(sys.argv[1]))
