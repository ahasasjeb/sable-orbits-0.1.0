#!/usr/bin/env python3
"""Build the dedicated-server JAR. Use Gradle for the universal JAR with client rendering."""
import hashlib
import json
import os
from urllib.request import urlopen
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile

project = Path(__file__).resolve().parents[1]
runtime = Path(sys.argv[1]).resolve()
jdk = Path(os.environ['JAVA_HOME']) / 'bin' if 'JAVA_HOME' in os.environ else None
tool = lambda name: str(jdk / name) if jdk else name
libs = runtime / 'libraries'
neo = libs / 'net/neoforged/neoforge/21.1.265'
mc = libs / 'net/minecraft/server/1.21.1-20240808.144430'
def mod_jar(mod_id, entry):
    for jar in (runtime / 'mods').glob('*.jar'):
        with ZipFile(jar) as archive:
            if entry in archive.namelist():
                return jar
    raise SystemExit(f'Missing server mod: {mod_id}')

mods = [mod_jar('sable', 'dev/ryanhcode/sable/Sable.class'),
        mod_jar('create', 'com/simibubi/create/Create.class')]
first = [neo/'neoforge-21.1.265-server.jar', mc/'server-1.21.1-20240808.144430-srg.jar',
         neo/'neoforge-21.1.265-universal.jar', *mods]
for path in first:
    if not path.is_file():
        raise SystemExit(f'Missing server dependency: {path.name}')
out = project/'build/libs/sable-orbits-neoforge-1.21.1-0.1.0.jar'
out.parent.mkdir(parents=True,exist_ok=True)
with TemporaryDirectory() as scratch:
    scratch = Path(scratch)
    # Match the Gradle compile-only API. Only its MIT-licensed Cobalt runtime is packaged.
    cc = next((runtime / 'mods').glob('cc-tweaked-1.21.1-forge-1.123.0.jar'), None)
    if cc is None:
        cc = scratch/'cc.jar'
        with urlopen('https://cdn.modrinth.com/data/gu7yAYhd/versions/1fBwB1Up/cc-tweaked-1.21.1-forge-1.123.0.jar',
                     timeout=60) as source:
            cc.write_bytes(source.read())
    if hashlib.sha256(cc.read_bytes()).hexdigest() != 'b4157771140d48a2451850204b32df1bf72aed76d13890b4b33fe2c1c1406004':
        raise SystemExit('Unexpected CC: Tweaked API checksum')
    with ZipFile(cc) as z:
        cobalt = scratch/'classes/META-INF/jarjar/cobalt-0.9.10.jar'
        cobalt.parent.mkdir(parents=True)
        cobalt.write_bytes(z.read('META-INF/jarjar/cobalt-0.9.10.jar'))
        (cobalt.parent/'metadata.json').write_text(json.dumps({'jars': [{
            'identifier': {'group': 'cc.tweaked', 'artifact': 'cobalt'},
            'version': {'range': '[0.9.10,0.10)', 'artifactVersion': '0.9.10'},
            'path': 'META-INF/jarjar/cobalt-0.9.10.jar', 'isObfuscated': False
        }]}))
    nested = [cc, cobalt]
    for mod in mods:
        with ZipFile(mod) as z:
            for name in z.namelist():
                if name.startswith('META-INF/jarjar/') and name.endswith('.jar'):
                    f = scratch/Path(name).name
                    f.write_bytes(z.read(name))
                    nested.append(f)
    rest = sorted(f for f in libs.rglob('*.jar') if not f.name.endswith(
        ('-unpacked.jar','-slim.jar','-srg.jar','-extra.jar','-fatjar.jar')) and f.name != 'server-1.21.1.jar')
    cp = os.pathsep.join(map(str, dict.fromkeys([*first,*nested,*rest])))
    classes = scratch/'classes'
    source = project / 'src/main/java/dev/sableorbits'
    client_mixins = {'SpaceFlightMixin.java', 'TerminalWidgetMixin.java'}
    client_suffixes = ('Screen.java', 'Renderer.java', 'Client.java', 'Ponder.java')
    common = [str(path) for path in sorted(source.rglob('*.java'))
              if 'client' not in path.relative_to(source).parts
              and path.name not in client_mixins and not path.name.endswith(client_suffixes)]
    subprocess.run([tool('javac'), '--release', '21', '-proc:none', '-encoding', 'UTF-8',
                    '-cp', cp, '-d', str(classes), *common], check=True)
    subprocess.run([tool('jar'),'--create','--file',str(out),'-C',str(classes),'.',
        '-C',str(project/'src/main/resources'),'.','-C',str(project),'LICENSE'],check=True)
print(out.name)
