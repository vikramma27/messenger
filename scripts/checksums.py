"""Adds the checksums of the parts Gradle fetches only on Windows and on a Mac to android/gradle/verification-metadata.xml.

The workflow Repro writes that file on Linux ("metadata"), so it knows only the Linux build of such a tool (aapt2). Without the others the
app could not be built on any other computer. They come from Google's own repository, over https, as Gradle would fetch them."""
import hashlib, re, sys, urllib.request

FILE = 'android/gradle/verification-metadata.xml'
SHOP = 'https://dl.google.com/dl/android/maven2/'

s = open(FILE, encoding='utf-8').read()
part = re.compile(r'(<component group="([^"]+)" name="([^"]+)" version="([^"]+)">)(.*?)(\n\s*</component>)', re.S)
added = []


def more(m):
    head, group, name, version, body, end = m.groups()
    for system in ('windows', 'osx'):
        jar = f'{name}-{version}-{system}.jar'
        if f'{name}-{version}-linux.jar"' not in body or jar in body:
            continue
        with urllib.request.urlopen(f'{SHOP}{group.replace(".", "/")}/{name}/{version}/{jar}', timeout=60) as r:
            sum_ = hashlib.sha256(r.read()).hexdigest()
        body += f'\n         <artifact name="{jar}">\n            <sha256 value="{sum_}" origin="scripts/checksums.py"/>\n         </artifact>'
        added.append(jar)
    return head + body + end


s = part.sub(more, s)
open(FILE, 'w', encoding='utf-8', newline='\n').write(s)
print('added', ', '.join(added) or 'nothing')
sys.exit(0 if s.count('-linux.jar"') * 2 == s.count('-windows.jar"') + s.count('-osx.jar"') else 1)
