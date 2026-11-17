#!/usr/bin/env python3
"""Real APK → real HTTPS protocol with a loopback fake desktop; never controls the PC."""
import os
from pathlib import Path
import re
import shlex
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ADB = os.environ.get('ADB', str(Path.home() / 'Library/Android/sdk/platform-tools/adb'))
ARTIFACTS = ROOT / 'dist' / 'smoke'
ARTIFACTS.mkdir(parents=True, exist_ok=True)


def adb(*args):
    return subprocess.check_output([ADB, *args], text=True, stderr=subprocess.STDOUT)


def nodes():
    adb('shell', 'uiautomator', 'dump', '/sdcard/phonepc-smoke.xml')
    xml = adb('shell', 'cat', '/sdcard/phonepc-smoke.xml')
    return list(ET.fromstring(xml).iter('node'))


def find(label):
    return next((n for n in nodes() if n.get('text') == label or n.get('content-desc') == label), None)


def tap_node(n):
    if n is None:
        raise AssertionError('UI element missing')
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
    adb('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))


def tap(label):
    n = find(label)
    if n is None:
        raise AssertionError('UI element missing: ' + label)
    tap_node(n)


def tool(label):
    if find('도구') is not None:
        tap('도구')
    tap(label)


def enter(label, value):
    tap(label)
    adb('shell', 'input', 'text', shlex.quote(value))
    adb('shell', 'input', 'keyevent', '4')


def wait_for(predicate, description, timeout=20):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        if predicate():
            return
        time.sleep(0.25)
    raise AssertionError(description)


def screenshot(name):
    time.sleep(0.5)
    with (ARTIFACTS / name).open('wb') as output:
        subprocess.run([ADB, 'exec-out', 'screencap', '-p'], stdout=output, check=True)


startup_dismissals = 0


def home_ready():
    global startup_dismissals
    current = nodes()
    labels = {n.get('text', '') for n in current}
    # Fresh CI emulators can show a launcher ANR over an otherwise healthy app.
    # Never dismiss this app's ANR: that must fail the smoke test.
    if startup_dismissals < 2 and "Quickstep isn't responding" in labels:
        close = next((n for n in current if n.get('text') == 'Close app'), None)
        if close is not None:
            screenshot('emulator-launcher-anr.png')
            tap_node(close)
            startup_dismissals += 1
            adb('shell', 'am', 'start', '-n', 'com.phonepc.control/.MainActivity')
            print('Dismissed emulator Quickstep launcher ANR; application acceptance still required', flush=True)
            return False
    return '컴퓨터 추가' in labels


with tempfile.TemporaryDirectory(prefix='phonepc-e2e-') as tmp:
    classes = ROOT / 'host/build/integration-classes'
    classes.mkdir(parents=True, exist_ok=True)
    subprocess.run(['javac', '--release', '17', '--add-modules', 'jdk.httpserver', '-cp', str(ROOT / 'host/build/classes'), '-d', str(classes), str(ROOT / 'integration/FixtureServer.java')], check=True)
    cp = os.pathsep.join([str(ROOT / 'host/build/classes'), str(classes)])
    fixture = subprocess.Popen(['java', '-Djava.awt.headless=true', '--add-modules', 'jdk.httpserver', '-cp', cp, 'com.phonepc.host.FixtureServer', tmp], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    try:
        pairing = Path(tmp) / 'pairing.properties'
        wait_for(pairing.exists, 'fixture did not start', 30)
        data = dict(line.replace('\\:', ':').split('=', 1) for line in pairing.read_text().splitlines() if line and not line.startswith('#'))
        adb('reverse', 'tcp:18443', 'tcp:18443')
        adb('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
        adb('shell', 'wm', 'dismiss-keyguard')
        adb('shell', 'pm', 'clear', 'com.phonepc.control')
        adb('shell', 'am', 'start', '-n', 'com.phonepc.control/.MainActivity')
        wait_for(home_ready, 'home missing', 60)
        screenshot('home.png')
        tap('설정')
        tap('원격 화면 캡처 차단')
        tap('뒤로')
        tap('컴퓨터 추가')
        wait_for(lambda: find('SHA-256 인증서 지문 64자리') is not None, 'pair form missing')
        screenshot('pairing.png')
        enter('PC HTTPS 주소 (예: 192.168.0.10:8443)', data['address'])
        enter('SHA-256 인증서 지문 64자리', data['fingerprint'])
        enter('PC 일회용 코드', data['code'])
        tap('PC에 연결 요청')
        wait_for(lambda: find('연결 해제') is not None, 'pair/connect failed', 30)
        wait_for(lambda: any(n.get('text', '').startswith('연결됨') for n in nodes()), 'frame did not render')
        screenshot('connected.png')
        adb('shell','settings','put','system','accelerometer_rotation','0')
        adb('shell','settings','put','system','user_rotation','1')
        wait_for(lambda: find('연결 해제') is not None, 'landscape controls missing')
        screenshot('landscape.png')
        adb('shell','settings','put','system','user_rotation','0')
        wait_for(lambda: find('연결 해제') is not None, 'portrait controls missing')
        image = find('PC 원격 화면. 터치패드 모드에서 이동하고 탭하여 클릭합니다.')
        assert image is not None, 'remote image missing'
        x1,y1,x2,y2 = map(int,re.findall(r'\d+',image.get('bounds')))
        x,y=(x1+x2)//2,(y1+y2)//2
        adb('shell','input','swipe',str(x),str(y),str(x+80),str(y+40),'300')
        wait_for(lambda: (Path(tmp)/'input-received').exists() and 'relative' in (Path(tmp)/'input-received').read_text(), 'relative touchpad movement not delivered')
        tool('왼쪽 클릭')
        wait_for(lambda: (Path(tmp) / 'input-received').exists() and 'click' in (Path(tmp) / 'input-received').read_text(), 'click not delivered')
        assert 'click' in (Path(tmp) / 'input-received').read_text()
        tool('PC 앱 실행')
        tap('통합 테스트 실행')
        wait_for(lambda: (Path(tmp) / 'launch-received').exists(), 'launch not delivered')
        assert (Path(tmp) / 'launch-received').read_text() == 'fixture'
        # Close any confirmation dialog and return to remote screen if actions is its own page.
        if find('확인') is not None:
            tap('확인')
        if find('연결 해제') is None:
            if find('원격 화면으로') is not None:
                tap('원격 화면으로')
            else:
                adb('shell', 'input', 'keyevent', '4')
        tool('설정')
        screenshot('settings.png')
        # Settings stops screen polling; return must reacquire the expired controller lease.
        time.sleep(5.5)
        tap('원격 화면으로')
        wait_for(lambda: any(n.get('text', '').startswith('연결됨') for n in nodes()), 'settings return did not reacquire lease')
        tap('연결 해제')
        wait_for(lambda: find('내 컴퓨터') is not None, 'disconnect did not return home')
        assert (Path(tmp) / 'released').exists(), 'host did not release input'
        tap('연결')
        wait_for(lambda: find('연결 해제') is not None, 'saved credential reconnect failed')
        adb('shell', 'am', 'force-stop', 'com.phonepc.control')
        print('PASS: APK pairing/TLS pin, frame UI, click, allowlisted launch, settings, disconnect, encrypted saved-host reconnect')
    except Exception:
        screenshot('failure.png')
        (ARTIFACTS / 'failure.xml').write_text(adb('shell', 'cat', '/sdcard/phonepc-smoke.xml'))
        raise
    finally:
        adb('shell','settings','put','system','user_rotation','0')
        fixture.terminate()
        try:
            fixture.wait(timeout=5)
        except subprocess.TimeoutExpired:
            fixture.kill()
        adb('reverse', '--remove', 'tcp:18443')
