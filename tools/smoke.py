#!/usr/bin/env python3
"""Smoke-test a fresh, disposable NeoForge server: python3 tools/smoke.py SERVER_DIR."""
import atexit
import os
from pathlib import Path
from queue import Queue, Empty
import re
import subprocess
import sys
from threading import Thread
from time import monotonic, sleep

directory = Path(sys.argv[1]).resolve()
args = list((directory / 'libraries/net/neoforged/neoforge').glob('*/unix_args.txt'))
if len(args) != 1:
    raise SystemExit('Expected exactly one installed NeoForge runtime in the test directory.')
properties_path = directory / 'server.properties'
properties = dict(line.split('=',1) for line in properties_path.read_text().splitlines()
                  if '=' in line and not line.lstrip().startswith('#')) if properties_path.is_file() else {}
if properties.get('server-ip') not in ('127.0.0.1', '::1'):
    raise SystemExit('Set server-ip=127.0.0.1 in the disposable server before running this test.')
if (directory / properties.get('level-name', 'world')).exists():
    raise SystemExit('Use a fresh disposable server directory; this test assembles orbital blocks in the Overworld.')
original_properties = properties_path.read_bytes()
atexit.register(properties_path.write_bytes, original_properties)
properties_path.write_bytes(original_properties + b'\nlevel-type=sable_orbits:planetary\n')
java = os.environ.get('JAVA_HOME', '') + '/bin/java' if os.environ.get('JAVA_HOME') else 'java'
server = subprocess.Popen(
    [java, '-Xms512M', '-Xmx2G',
     '@'+str(args[0].relative_to(directory)), 'nogui'],
    text=True, cwd=directory, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
)
q = Queue()
def read():
    with (directory / 'smoke-console.log').open('w', encoding='utf-8') as log:
        for line in server.stdout:
            log.write(line)
            log.flush()
            q.put(line.strip())
    q.put(None)
Thread(target=read, daemon=True).start()

def wait(pattern, timeout=120):
    end = monotonic()+timeout
    while monotonic() < end:
        try: line=q.get(timeout=min(1, max(0, end-monotonic())))
        except Empty: continue
        if line is None: raise RuntimeError('Server exited; see smoke-console.log')
        if re.search(pattern, line):
            print(line, flush=True)
            return line
        if 'Encountered an unexpected exception' in line or 'Exception in server tick loop' in line:
            raise RuntimeError(line)
    raise TimeoutError(pattern)

def send(command):
    server.stdin.write(command+'\n')
    server.stdin.flush()

success = False
try:
    wait(r'Done \([0-9.]+s\)!', 180)
    send('execute in minecraft:overworld positioned 160000 160 25000 run sableorbit demo')
    start_line = wait(r'DEMO_START.*masses ', 60)
    mass_a, mass_b = map(float, re.search(r'masses ([\d.]+):([\d.]+)', start_line).groups())
    assert abs(mass_a / mass_b - 4) < .01, start_line
    for turn in (1,2):
        line = wait(r'DEMO_ORBIT_COMPLETE', 60)
        m = re.search(r'turns=([\d.]+).*separation ([\d.]+)\.\.([\d.]+).*start ([\d.]+).*max COM drift ([\d.]+)',line)
        assert m, line
        turns, lo, hi, start, drift = map(float,m.groups())
        assert turns >= turn and lo/start > .95 and hi/start < 1.05 and drift < .10, line
    send('execute in minecraft:overworld run forceload add 160128 25000')
    wait(r'Marked chunk')
    sleep(3)
    send('execute in minecraft:overworld run fill 160128 100 25000 160129 100 25000 minecraft:cobblestone')
    wait(r'Successfully filled 2 block')
    send('execute in minecraft:overworld run sableorbit assemble 160129 100 25000 160128 100 25000')
    wait(r'Assembled 2 blocks\. UUID:')
    send('execute in minecraft:overworld if block 160128 100 25000 minecraft:air if block 160129 100 25000 minecraft:air run say ORBIT_SOURCE_CLEARED')
    wait(r'ORBIT_SOURCE_CLEARED')
    send('execute in minecraft:overworld run setblock 160132 100 25000 minecraft:stone')
    wait(r'Changed the block')
    send('execute in minecraft:overworld run setblock 160134 100 25000 minecraft:stone')
    wait(r'Changed the block')
    send('execute in minecraft:overworld run sableorbit assemble 160132 100 25000 160134 100 25000')
    wait(r'Select one face-connected structure')
    send('execute in minecraft:overworld if block 160132 100 25000 minecraft:stone if block 160134 100 25000 minecraft:stone run say ORBIT_REJECT_PRESERVED')
    wait(r'ORBIT_REJECT_PRESERVED')
    success = True
finally:
    if server.poll() is None:
        send('stop')
        try: server.wait(timeout=120)
        except subprocess.TimeoutExpired: server.terminate(); server.wait(timeout=15)
if not success or server.returncode:
    raise SystemExit('Smoke test failed.')
print('SUCCESS: two stable orbits, independent block assembly and clean shutdown.')
