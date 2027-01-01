"""Build and check the Android debug APK. Optional UI tests run only on a named emulator."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
APK = ROOT / 'app/build/outputs/apk/debug/app-debug.apk'
MODULES = ('app', 'adapter/zhengfang', 'core/model', 'core/data', 'feature/settings',
           'feature/plugins', 'feature/timetable', 'plugin/hotwater', 'plugin/scores')
LICENSES = ('LICENSE', 'NOTICE', 'core/plugin-api/LICENSE', 'third_party/mika/LICENSE',
            'third_party/mika/NOTICE', 'third_party/mika/ORIGIN', 'third_party/shizuku/LICENSE',
            'third_party/dzhz/LICENSE', 'third_party/dzhz/NOTICE', 'third_party/dzhz/ORIGIN')


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def build():
    wrapper = ['gradlew.bat'] if os.name == 'nt' else ['bash', 'gradlew']
    tests = [':' + m.replace('/', ':') + ':testDebugUnitTest' for m in MODULES]
    subprocess.run([*wrapper, ':app:assembleDebug', ':app:assembleDebugAndroidTest',
                    ':app:lintDebug', *tests, '--continue', '--console=plain'], check=True)
    totals = dict.fromkeys(('tests', 'failures', 'errors', 'skipped'), 0)
    for module in MODULES:
        reports = Path(module, 'build/test-results/testDebugUnitTest')
        for report in sorted(reports.glob('TEST-*.xml')):
            suite = ET.parse(report).getroot()
            for key in totals:
                totals[key] += int(suite.get(key, 0))
            for case in suite.findall('testcase[skipped]'):
                print('SKIP', case.get('classname'), case.get('name'))
    print('Unit tests:', totals)
    require(totals['tests'] > totals['skipped'] and not (totals['failures'] or totals['errors']),
            'Missing or failed unit tests')
    print(Path('app/build/reports/lint-results-debug.txt').read_text('utf-8').splitlines()[-1])


def check_apk():
    sdk = os.getenv('ANDROID_HOME') or os.getenv('ANDROID_SDK_ROOT')
    adb = shutil.which('adb')
    require(sdk or adb, 'Set ANDROID_HOME or add platform-tools to PATH')
    tools = (Path(sdk) if sdk else Path(adb).parent.parent) / 'build-tools/36.0.0'
    signer = tools / ('apksigner.bat' if os.name == 'nt' else 'apksigner')
    subprocess.run([signer, 'verify', APK], check=True)
    meta = json.loads(APK.with_name('output-metadata.json').read_text('utf-8'))
    element, = meta['elements']
    require(meta['applicationId'] == 'com.youyou.xiaou' and element['outputFile'] == APK.name,
            'Unexpected application ID or APK output file')
    size = APK.stat().st_size
    # Debug APK is unminified and stores legacy-packaged native libs uncompressed (~160 MB);
    # the 100 MB budget applies to the R8 release APK (~52 MB).
    require(size < 200_000_000, 'APK exceeds 200 MB')
    plugins = sorted(Path('plugins').glob('hzau.*.osplugin'))
    require(len(plugins) == 9, 'Expected nine HZAU plugins')
    with zipfile.ZipFile(APK) as archive:
        for plugin in plugins:
            require(archive.read('assets/' + plugin.name) == plugin.read_bytes(), plugin)
        for name in LICENSES:
            require(archive.read('assets/licenses/' + name) == Path(name).read_bytes(), name)
    print(meta['applicationId'], element['versionName'], element['versionCode'], size, 'bytes')
    print('SHA-256', hashlib.sha256(APK.read_bytes()).hexdigest())


def run_ui(serial):
    require(re.fullmatch('emulator-[0-9]+', serial), 'Use a dedicated emulator')
    adb = ['adb', '-s', serial]
    require(subprocess.check_output(adb + ['shell', 'getprop', 'ro.kernel.qemu']).strip() == b'1',
            'Target is not an emulator')
    test_apk = 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
    for path in (APK, test_apk):
        subprocess.run(adb + ['install', '-r', path], check=True)
    runner = 'com.youyou.xiaou.test/androidx.test.runner.AndroidJUnitRunner'
    result = subprocess.check_output(adb + ['shell', 'am', 'instrument', '-w', runner], timeout=300)
    print(result.decode('utf-8', errors='replace'))
    require(re.search(rb'^OK [(][1-9][0-9]* tests?[)]', result, re.MULTILINE), 'UI tests failed')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--emulator', help='Install and test on a dedicated emulator, e.g. emulator-5554')
    options = parser.parse_args()
    os.chdir(ROOT)
    build()
    check_apk()
    if options.emulator:
        run_ui(options.emulator)
