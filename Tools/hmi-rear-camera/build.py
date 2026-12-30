"""Build rear-camera.jar: compiled sources plus four supplier parking classes patched from the stock main JAR.

No supplier class is stored in this repository. The patcher stops when the main JAR does not contain the expected code.
"""
import argparse
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / 'hmi-oncar'))
from module_tools import add, inspect, manifest, sha

PARKING = 'de/vw/mib/appadapter/parking2/display/'
OVERRIDES = [PARKING + 'DisplayContentViewModel.class', PARKING + 'DisplayContentController.class']


def build(main, asm, out):
    with TemporaryDirectory() as directory:
        classes, patcher = Path(directory, 'classes'), Path(directory, 'patcher')
        sources = sorted((HERE / 'src').rglob('*.java'))
        subprocess.run(['javac', '--release', '8', '-encoding', 'UTF-8', '-proc:none', '-nowarn',
                        '-cp', str(main), '-d', str(classes), *map(str, sources)], check=True)
        subprocess.run(['javac', '-encoding', 'UTF-8', '-proc:none', '-cp', asm, '-d', str(patcher),
                        str(HERE / 'patcher/PatchRearCamera.java')], check=True)
        subprocess.run(['java', '-cp', asm + os.pathsep + str(patcher), 'PatchRearCamera', str(main), str(classes)],
                       check=True)
        out.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(out, 'w') as jar:
            add(jar, 'META-INF/MANIFEST.MF', manifest({
                'Manifest-Version': '1.0',
                'Moi3-Module-Id': 'rear-camera',
                'Moi3-Module-Api': '1',
                'Moi3-Module-Class': 'moi3.rearcamera.RearCameraModule',
                'Moi3-Target-Main-SHA256': sha(main),
                'Moi3-Module-Overrides': ','.join(OVERRIDES)}))
            for path in sorted(classes.rglob('*.class')):
                add(jar, path.relative_to(classes).as_posix(), path.read_bytes())
    inspect(out, set(), sha(main))
    print(out, sha(out))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--main', type=Path, required=True, help='stock MIBHMI-STD main JAR')
    parser.add_argument('--asm', required=True, help='classpath with asm and asm-tree 9.x')
    parser.add_argument('--out', type=Path, required=True)
    options = parser.parse_args()
    build(options.main, options.asm, options.out)
