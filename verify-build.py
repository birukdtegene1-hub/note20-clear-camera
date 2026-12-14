from pathlib import Path
import re, subprocess

sdk = Path.home() / '.local/share/android-sdk/build-tools/35.0.0'
apk = 'ClearCamera-v6.apk'
pkg = 'local.phoenix.clearcamera'

data = subprocess.check_output([sdk / 'aapt2', 'dump', 'badging', apk], text=True)
assert f"package: name='{pkg}'" in data
assert "versionCode='6'" in data
assert "application-label:'Camera'" in data
assert set(re.findall(r"uses-permission: name='(.*?)'", data)) == {
    'android.permission.CAMERA',
    'android.permission.RECORD_AUDIO',
}
assert f"launchable-activity: name='{pkg}.CameraActivity'" in data

src = Path('lens/src/CameraActivity.java').read_text()
assert src.count('manager.openCamera(') == 1 and 'manager.openCamera(lens,' in src
assert 'MAIN="0", ULTRA="2", SELFIE="1"' in src and '!Arrays.asList(MAIN,ULTRA,SELFIE).contains(lens)' in src
assert not re.search(r'"(20|21|52)"|\.delete\(|\.exec\(', src)
print("PASS: APK identity (Camera), version 6, launcher, permissions and camera allowlist")

usb_log = Path.home() / '.agent/out/note20-camera-usb2.log'
if usb_log.exists():
    lines = usb_log.read_text().splitlines()
    for cid, begin, end in [(0, 83, 973), (1, 973, 1862), (2, 1862, 2736)]:
        d = '\n'.join(lines[begin:end])
        assert 'LOGICAL_MULTI_CAMERA' not in d
        assert re.search(r'android.sensor.orientation .*?\n\s+\[(90|270) ', d)

        def pick(fmt, target, ratio):
            sizes = [(int(w), int(h)) for w, h in re.findall(r'\[' + str(fmt) + r' (\d+) (\d+) OUTPUT', d)]
            return min(sizes, key=lambda s: 10000 * abs(s[0] / s[1] - ratio) + abs(s[0] - target))

        jpeg = pick(33, 4000, 4 / 3)
        preview = pick(34, 1440, 4 / 3)
        vid_fhd = pick(34, 1920, 16 / 9)
        vid_4k = pick(34, 1920 if cid == 1 else 3840, 16 / 9)
        assert jpeg[0] * 3 == jpeg[1] * 4 and preview[0] * 3 == preview[1] * 4
        assert vid_fhd == (1920, 1080)
        assert vid_4k == ((1920, 1080) if cid == 1 else (3840, 2160))
        print('PASS: reported formats ID', cid, 'JPEG', jpeg, 'preview', preview, 'FHD', vid_fhd, '4K/target', vid_4k)
else:
    print('SKIP: local dumpsys log not present on this host')

check = Path('verify-clear-camera.sh').read_text().split("| awk '")[1].split("' | tee")[0]
for cid in [0, 1, 2, 20, 52]:
    event = f"  12-14 13:46:40 : CONNECT device {cid} client for package {pkg} (PID 123, priority 0)"
    result = subprocess.check_output(['awk', check], input=event, text=True)
    assert ('Only allowed' in result) == (cid <= 2) and ('Unexpected' in result) == (cid > 2)
print('PASS: camera verification script classifies IDs 0, 1, 2, 20 and 52')
