#!/usr/bin/env python3
"""Build a clean Minecraft Java 1.21.1 Flight Lab save. Python 3.10+, no dependencies."""
from pathlib import Path
import gzip
import json
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[2]
DATA_VERSION = 3955
FOLDER = 'Sable Orbits Flight Lab'
DEST = ROOT / 'examples/Sable-Orbits-Flight-Lab.zip'


def string(text):
    raw = text.encode('ascii')
    return struct.pack('>H', len(raw)) + raw


def nbt(value):
    if isinstance(value, bool):
        return 1, bytes([int(value)])
    if isinstance(value, int):
        return 3, struct.pack('>i', value)
    if isinstance(value, tuple):
        return value
    if isinstance(value, str):
        return 8, string(value)
    if isinstance(value, list):
        tags = [nbt(item) for item in value]
        kind = tags[0][0] if tags else 0
        assert all(item[0] == kind for item in tags)
        return 9, struct.pack('>Bi', kind, len(tags)) + b''.join(item[1] for item in tags)
    if isinstance(value, dict):
        fields = []
        for key, item in value.items():
            kind, data = nbt(item)
            fields.append(bytes([kind]) + string(key) + data)
        return 10, b''.join(fields) + b'\0'
    raise TypeError(value)


def dat(tag):
    return gzip.compress(b'\x0a\0\0' + nbt(tag)[1], mtime=0)


def level():
    preset = ROOT / 'src/main/resources/data/sable_orbits/worldgen/world_preset/flight_lab.json'
    dimensions = json.loads(preset.read_text(encoding='utf-8'))['dimensions']
    return {'Data': {
        'LevelName': FOLDER, 'DataVersion': DATA_VERSION, 'version': 19133,
        'Version': {'Name': '1.21.1', 'Id': DATA_VERSION, 'Snapshot': False, 'Series': 'main'},
        'DragonFight': {'NeedsStateScanning': False, 'DragonKilled': False, 'PreviouslyKilled': False},
        'GameType': 1, 'hardcore': False, 'allowCommands': True, 'initialized': True,
        'SpawnX': 0, 'SpawnY': -60, 'SpawnZ': 3, 'SpawnAngle': (5, struct.pack('>f', 180)),
        'Time': (4, struct.pack('>q', 0)), 'DayTime': (4, struct.pack('>q', 5000)),
        'LastPlayed': (4, struct.pack('>q', 1722902400000)),
        'GameRules': {'spawnRadius': '0', 'doDaylightCycle': 'false', 'doWeatherCycle': 'false',
                      'doMobSpawning': 'false', 'doFireTick': 'false'},
        'DataPacks': {'Disabled': [], 'Enabled': ['vanilla', 'mod_data']},
        'enabled_features': ['minecraft:vanilla'], 'WasModded': True,
        'WorldGenSettings': {'seed': (4, struct.pack('>q', 12619)), 'generate_features': False,
                             'bonus_chest': False, 'dimensions': dimensions},
    }}


def main():
    DEST.parent.mkdir(exist_ok=True)
    with zipfile.ZipFile(DEST, 'w') as archive:
        archive.writestr(zipfile.ZipInfo(FOLDER + '/level.dat'), dat(level()))
    print(DEST)


if __name__ == '__main__':
    main()
