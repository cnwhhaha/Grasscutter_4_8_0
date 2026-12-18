"""Reproduce the complete static 4.8 deobfuscation and validation pipeline."""
from pathlib import Path
import hashlib
import subprocess
import sys
import urllib.request

REPO = Path(__file__).resolve().parents[2]
WORK = REPO / 'analysis/proto48'
SCRIPTS = REPO / 'scripts/proto48'
LUNA_COMMIT = 'ee3f92990e0ff4576715b821bcba284e87096149'
ARCHIVE_COMMIT = '37fe73cfb83e7636531c54513656be6c5c044b55'


def run(*args):
    subprocess.run(list(args), cwd=REPO, check=True)


def main():
    sources = WORK / 'sources'
    sources.mkdir(parents=True, exist_ok=True)
    if not (WORK / 'tools/python-libs/grpc_tools').exists():
        run(sys.executable, '-m', 'pip', 'install', '--target', str(WORK / 'tools/python-libs'), '-r', str(SCRIPTS / 'requirements.txt'))
    original = sources / '4.8-archive.proto'
    if not original.exists():
        # The expected SHA-256 is recorded in protocol/4.8/source-manifest.json.
        original.write_bytes(urllib.request.urlopen(f'https://raw.githubusercontent.com/Auscobe/Anime-Game-Proto-Archive/{ARCHIVE_COMMIT}/4.8.proto', timeout=60).read())
    import json
    manifest_path = REPO / 'protocol/4.8/source-manifest.json'
    if manifest_path.exists():
        manifest = json.loads(manifest_path.read_text(encoding='utf-8'))
        expected = manifest['archive_proto']['sha256']
        actual = hashlib.sha256(original.read_bytes()).hexdigest()
        if actual != expected:
            raise RuntimeError('The downloaded 4.8 archive changed; review the source manifest before updating it.')
    luna = sources / 'LunaGC_Proto_5.0.0'
    if not luna.exists():
        run('git', '-c', 'http.sslBackend=openssl', 'clone', '--depth', '1', 'https://github.com/Kei-Luna/LunaGC_Proto_5.0.0.git', str(luna))
    head = subprocess.check_output(['git', '-C', str(luna), 'rev-parse', 'HEAD'], cwd=REPO, text=True).strip()
    if head != LUNA_COMMIT:
        raise RuntimeError(f'Expected Luna reference {LUNA_COMMIT}, found {head}. Use the pinned reference revision.')
    def stage(name, *args):
        run(sys.executable, '-X', 'utf8', str(SCRIPTS / (name + '.py')), *args)
    stage('prepare')
    stage('inspect_dump')
    stage('match', '--output', 'matches-java.json')
    stage('match', '--reference', 'reference-5.0.0.pb', '--seeds', 'matches-java.json', '--output', 'matches-5.0.json')
    stage('match', '--seeds', 'matches-5.0.json', '--output', 'matches.json')
    stage('combine')
    stage('match', '--reference', 'reference-5.0.0.pb', '--seeds', 'combined-seeds.json', '--output', 'matches-5.0.json')
    stage('match', '--seeds', 'combined-seeds.json', '--seeds', 'matches-5.0.json', '--output', 'matches.json')
    stage('combine')
    stage('export')
    stage('validate')


if __name__ == '__main__':
    main()
