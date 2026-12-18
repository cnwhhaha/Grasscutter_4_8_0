"""Restore verified 4.8 scene-100 client data; never overwrite existing resource files."""
import argparse
import hashlib
import json
import urllib.request
from pathlib import Path

REVISION = '411376ae92931a04d41ae5a9386d45c0d2deb8a8'
BASE = f'https://raw.githubusercontent.com/DimbreathBot/AnimeGameData/{REVISION}/'
FILES = {
    'BinOutput/Scene/LevelLayout/scene100_levelLayout.json': '8373180289aed56417d04b8b7bafcb6bf5369a9b0fc2ee9542af212df97a4d6f',
    'BinOutput/Scene/SceneNpcBornNoGroup/scene100_npcborn_nogroup.json': '74d442abf055cc559f65b3055ff57f74819f34e48ebd6086c6ec59ca7f511d29',
    'BinOutput/Scene/WorldArea/scene100_worldArea.json': '1414011f5e5947626010aad90fd87ab7f175e36cf3bf857e200dd0954ee3e150',
    'BinOutput/LevelDesign/Routes/scene100_-1_-1_routes.json': '74493895bde6c6092e46301cf8a0fb08870bee0d594f3c4099c47c1b2325e271',
    'BinOutput/LevelDesign/Routes/scene100_-1_0_routes.json': '6c3c6d93bc42ece453a63b4daf24c4d643b46372a89597bf5d4d8ce88a3b1f02',
    'BinOutput/LevelDesign/Routes/scene100_0_-1_routes.json': 'e56b7bc53b321bbd4e6db6dad52f090c941c33d8950de2b15161c93da437d548',
    'BinOutput/LevelDesign/Routes/scene100_0_0_routes.json': 'e74053c87c610631a15b5a417010a0d0556f392978edca8dd79c89ed64110152',
    'BinOutput/LevelDesign/Routes/scene100_1_0_routes.json': 'eccb949200882af1151674c50e71238605a6e16d1bded6dc66216a465554c254',
}


def main():
    root = Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--resources', type=Path, default=root / 'resources')
    parser.add_argument('--cache', type=Path, default=root / 'analysis/jar-build/scene100-source-audit/exact48')
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()
    pending = []
    report = dict(revision=REVISION, resources=str(args.resources.resolve()), files=[],
                  original_group_scripts_recovered=False)
    for relative, expected in FILES.items():
        target = args.resources / relative
        cached = args.cache / relative
        if target.exists():
            data = target.read_bytes()
            state = 'already_present'
        elif cached.exists():
            data = cached.read_bytes()
            state = 'add'
        else:
            request = urllib.request.Request(BASE + relative, headers={'User-Agent': 'LunaGC-Scene100-Recovery'})
            with urllib.request.urlopen(request, timeout=30) as response:
                data = response.read()
            state = 'add'
        actual = hashlib.sha256(data).hexdigest()
        if actual != expected:
            raise ValueError(f'{relative}: SHA256 mismatch; existing files will not be overwritten')
        json.loads(data)
        report['files'].append(dict(path=relative, sha256=actual, bytes=len(data), action=state))
        if state == 'add':
            pending.append((target, data))
    if not args.dry_run:
        for target, data in pending:
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open('xb') as output:
                output.write(data)
        report_path = root / 'analysis/jar-build/scene100-resource-recovery.json'
        report_path.parent.mkdir(parents=True, exist_ok=True)
        report_path.write_text(json.dumps(report, indent=2) + '\n', 'utf-8')
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
