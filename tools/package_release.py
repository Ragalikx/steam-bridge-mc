"""Lay out a finished build as release folders: one folder per Minecraft version with the
mod jar, its Linux runtime and checksums, plus a flat list of files for release assets.

usage: python tools/package_release.py 1.4
"""
import hashlib
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LOADERS = {'forge': 'Forge', 'neoforge': 'NeoForge', 'fabric': 'Fabric'}


def _ver(text):
    return tuple(int(part) for part in text.split('.'))


def runtime_for(variant, version):
    """the linux runtime whose minecraft range (in its file name) covers this variant"""
    mc = variant.split('-', 1)[1]
    mc = '26.1' if mc == '26.x' else mc
    for jar in sorted((ROOT / 'dist/addons').glob('steambridge-linux-runtime-*-' + version + '.jar')):
        span = jar.name[len('steambridge-linux-runtime-'):-len('-' + version + '.jar')]
        low, _, high = span.partition('-')
        if _ver(low) <= _ver(mc) <= _ver(high or low):
            return jar
    return None


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main(version):
    version = version.lstrip('v')
    built = sorted((ROOT / 'dist/windows-x64').glob('steambridge-*-' + version + '.jar'))
    if not built:
        raise SystemExit('No jars for version ' + version + ' in dist/windows-x64, run tools/build.py --version ' + version)
    out = ROOT / 'dist' / ('SteamBridge ' + version)
    flat = ROOT / 'dist' / 'release-assets'
    for folder in (out, flat):
        if folder.exists():
            shutil.rmtree(folder)
        folder.mkdir(parents=True)
    for jar in built:
        variant = jar.name[len('steambridge-'):-len('-' + version + '.jar')]
        loader, mc = variant.split('-', 1)
        label = '26.1-26.4' if mc == '26.x' else mc
        folder = out / ('SteamBridge ' + version + ' - ' + LOADERS[loader] + ' ' + label)
        (folder / 'linux').mkdir(parents=True)
        files = [(jar, folder)]
        runtime = runtime_for(variant, version)
        if runtime is None:
            raise SystemExit('No Linux runtime found for ' + variant)
        files.append((runtime, folder / 'linux'))
        for source, target in files:
            shutil.copy2(source, target / source.name)
            (target / (source.name + '.sha256')).write_text(sha256(source) + '  ' + source.name + '\n', encoding='utf-8')
            if not (flat / source.name).exists():
                shutil.copy2(source, flat / source.name)
    sums = sorted(p for p in flat.iterdir() if p.suffix == '.jar')
    (flat / 'SHA256SUMS').write_text(''.join(sha256(p) + '  ' + p.name + '\n' for p in sums), encoding='utf-8')
    archive = flat / ('SteamBridge-' + version + '-all.zip')
    with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED) as bundle:
        for path in sorted(out.rglob('*')):
            if path.is_file():
                bundle.write(path, Path(out.name) / path.relative_to(out))
    print('Release folders: ' + str(out))
    print('Release assets: ' + str(flat))
    for path in sorted(flat.iterdir()):
        print('  ' + path.name)


if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    main(sys.argv[1])
