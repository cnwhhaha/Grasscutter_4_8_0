"""Verify and install the v76 scene resource archive without replacing existing files."""
import argparse
import hashlib
import json
import zipfile
from pathlib import Path


def main():
    root = Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--archive', type=Path, default=root / 'scene-resources-v76.zip')
    parser.add_argument('--resources', type=Path, default=root / 'resources')
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()
    target_root = args.resources.resolve()
    pending = []
    present = 0
    with zipfile.ZipFile(args.archive) as archive:
        manifest = json.loads(archive.read('v76-resources-manifest.json'))
        seen = set()
        for row in manifest['files']:
            relative = row['path']
            target = (target_root / relative).resolve()
            if not target.is_relative_to(target_root) or target == target_root or relative in seen:
                raise ValueError(f'Invalid archive path: {relative}')
            seen.add(relative)
            data = archive.read(relative)
            if hashlib.sha256(data).hexdigest() != row['sha256']:
                raise ValueError(f'Archive hash mismatch: {relative}')
            if target.exists():
                if hashlib.sha256(target.read_bytes()).hexdigest() != row['sha256']:
                    raise ValueError(f'Existing file differs; no files installed: {target}')
                present += 1
            else:
                pending.append((target, data))
    if not args.dry_run:
        for target, data in pending:
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open('xb') as stream:
                stream.write(data)
    print(json.dumps(dict(verified=len(seen), already_present=present,
                          missing=len(pending), installed=0 if args.dry_run else len(pending),
                          dry_run=args.dry_run), indent=2))


if __name__ == '__main__':
    main()
