"""Build and check an Android debug APK. Optional UI tests run only on a named emulator."""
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
# 双 flavor（assistantForm）：sheet=主包 com.youyou.xiaou，pocket=悬浮版 com.youyou.xiaou.pocket。
APPLICATION_IDS = {'sheet': 'com.youyou.xiaou', 'pocket': 'com.youyou.xiaou.pocket'}
MODULES = ('app', 'adapter/zhengfang', 'core/model', 'core/data', 'feature/settings',
           'feature/plugins', 'feature/timetable', 'plugin/hotwater', 'plugin/scores')
# 只有 app 有 flavor；其余模块仍用 debug 变体名。
FLAVOR_MODULES = ('app',)
LICENSES = ('LICENSE', 'NOTICE', 'core/plugin-api/LICENSE', 'third_party/mika/LICENSE',
            'third_party/mika/NOTICE', 'third_party/mika/ORIGIN', 'third_party/shizuku/LICENSE',
            'third_party/dzhz/LICENSE', 'third_party/dzhz/NOTICE', 'third_party/dzhz/ORIGIN')


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def cap(name):
    return name[:1].upper() + name[1:]


def apk_path(flavor):
    return ROOT / f'app/build/outputs/apk/{flavor}/debug/app-{flavor}-debug.apk'


def test_apk_path(flavor):
    return ROOT / f'app/build/outputs/apk/androidTest/{flavor}/debug/app-{flavor}-debug-androidTest.apk'


def build(flavor):
    wrapper = ['gradlew.bat'] if os.name == 'nt' else ['bash', 'gradlew']
    variant = f'{flavor}Debug'
    variant_cap = cap(variant)
    # 双 flavor 下 :app:assembleDebug / lintDebug / testDebugUnitTest 歧义，必须带变体名。
    tasks = [f':app:assemble{variant_cap}', f':app:assemble{variant_cap}AndroidTest', f':app:lint{variant_cap}']
    for module in MODULES:
        prefix = ':' + module.replace('/', ':')
        tasks.append(f'{prefix}:test{variant_cap}UnitTest' if module in FLAVOR_MODULES else f'{prefix}:testDebugUnitTest')
    subprocess.run([*wrapper, *tasks, '--continue', '--console=plain'], check=True)
    totals = dict.fromkeys(('tests', 'failures', 'errors', 'skipped'), 0)
    for module in MODULES:
        report_dir = f'test{variant_cap}UnitTest' if module in FLAVOR_MODULES else 'testDebugUnitTest'
        reports = Path(module, 'build/test-results', report_dir)
        for report in sorted(reports.glob('TEST-*.xml')):
            suite = ET.parse(report).getroot()
            for key in totals:
                totals[key] += int(suite.get(key, 0))
            for case in suite.findall('testcase[skipped]'):
                print('SKIP', case.get('classname'), case.get('name'))
    print('Unit tests:', totals)
    require(totals['tests'] > totals['skipped'] and not (totals['failures'] or totals['errors']),
            'Missing or failed unit tests')
    lint = Path('app/build/reports', f'lint-results-{variant}.txt')
    if lint.is_file():
        lines = lint.read_text('utf-8').splitlines()
        if lines:
            print(lines[-1])
    else:
        print('lint report:', lint, '(not found)')


def check_apk(flavor):
    apk = apk_path(flavor)
    sdk = os.getenv('ANDROID_HOME') or os.getenv('ANDROID_SDK_ROOT')
    adb = shutil.which('adb')
    require(sdk or adb, 'Set ANDROID_HOME or add platform-tools to PATH')
    tools = (Path(sdk) if sdk else Path(adb).parent.parent) / 'build-tools/36.0.0'
    signer = tools / ('apksigner.bat' if os.name == 'nt' else 'apksigner')
    subprocess.run([signer, 'verify', str(apk)], check=True)
    meta = json.loads(apk.with_name('output-metadata.json').read_text('utf-8'))
    element, = meta['elements']
    require(meta['applicationId'] == APPLICATION_IDS[flavor] and element['outputFile'] == apk.name,
            'Unexpected application ID or APK output file')
    size = apk.stat().st_size
    # Debug APK is unminified and stores legacy-packaged native libs uncompressed (~160 MB);
    # the 100 MB budget applies to the R8 release APK (~52 MB).
    require(size < 200_000_000, 'APK exceeds 200 MB')
    plugins = sorted(Path('plugins').glob('hzau.*.osplugin'))
    require(len(plugins) == 9, 'Expected nine HZAU plugins')
    with zipfile.ZipFile(apk) as archive:
        for plugin in plugins:
            require(archive.read('assets/' + plugin.name) == plugin.read_bytes(), plugin)
        for name in LICENSES:
            require(archive.read('assets/licenses/' + name) == Path(name).read_bytes(), name)
    print(meta['applicationId'], element['versionName'], element['versionCode'], size, 'bytes')
    print('SHA-256', hashlib.sha256(apk.read_bytes()).hexdigest())


def run_ui(serial, flavor):
    require(re.fullmatch('emulator-[0-9]+', serial), 'Use a dedicated emulator')
    adb = ['adb', '-s', serial]
    require(subprocess.check_output(adb + ['shell', 'getprop', 'ro.kernel.qemu']).strip() == b'1',
            'Target is not an emulator')
    for path in (apk_path(flavor), test_apk_path(flavor)):
        subprocess.run(adb + ['install', '-r', str(path)], check=True)
    runner = APPLICATION_IDS[flavor] + '.test/androidx.test.runner.AndroidJUnitRunner'
    result = subprocess.check_output(adb + ['shell', 'am', 'instrument', '-w', runner], timeout=300)
    print(result.decode('utf-8', errors='replace'))
    require(re.search(rb'^OK [(][1-9][0-9]* tests?[)]', result, re.MULTILINE), 'UI tests failed')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--flavor', choices=sorted(APPLICATION_IDS), default='sheet',
                        help='Debug flavor to build and check (default: sheet)')
    parser.add_argument('--emulator', help='Install and test on a dedicated emulator, e.g. emulator-5554')
    options = parser.parse_args()
    os.chdir(ROOT)
    build(options.flavor)
    check_apk(options.flavor)
    if options.emulator:
        run_ui(options.emulator, options.flavor)
