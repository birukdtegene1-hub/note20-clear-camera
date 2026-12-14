import os, subprocess, tempfile
from pathlib import Path

with tempfile.TemporaryDirectory() as tmp:
    home = Path(tmp)
    sdk = home / '.local/share/android-sdk'
    binary = home / '.local/bin'
    binary.mkdir(parents=True)
    sdk.mkdir(parents=True)
    (sdk / 'build-tools').symlink_to(Path.home() / '.local/share/android-sdk/build-tools')
    (binary / 'android-adb').symlink_to(Path.home() / '.android-adb-skill/bin/android-adb')
    adb = binary / 'adb'
    adb.write_text("""#!/bin/bash
set -eu
echo "$*" >> "$HOME/calls"
case "$*" in
  'devices -l') echo "List of devices attached"; echo "fake device usb:1 model:SM_N986N"; if [[ "$TEST" == multi ]];then echo "two device usb:2 model:SM_N986N"; fi ;;
  '-d get-serialno') echo fake;;
  '-s fake shell pm list packages --user 0 --show-versioncode local.phoenix.clearcamera')
    case "$TEST" in
      wrong) echo 'package:local.phoenix.clearcamera versionCode:8';;
      denied) exit 1;;
      *) if [[ -e "$HOME/changed" || "$TEST" == latest ]]; then v=7; elif [[ "$TEST" == from6 ]]; then v=6; elif [[ "$TEST" == from5 ]]; then v=5; elif [[ "$TEST" == from4 ]]; then v=4; elif [[ "$TEST" == from3 ]]; then v=3; elif [[ "$TEST" == from2 ]]; then v=2; else v=1; fi; echo "package:local.phoenix.clearcamera versionCode:$v";;
    esac;;
  '-s fake install -r --user 0 ClearCamera-v7.apk') touch "$HOME/changed"; echo Success;;
  '-s fake shell am start -n local.phoenix.clearcamera/.CameraActivity') echo Started;;
  '-s fake shell dumpsys activity activities') echo 'topResumedActivity=ActivityRecord{addr u0 local.phoenix.clearcamera/.CameraActivity t66}';;
  *) echo "Unexpected command $*" >&2; exit 55;;
esac
""")
    adb.chmod(0o700)
    for case, answer, code in [
        ('cancel', '', 0),
        ('denied', 'UPDATE', 1),
        ('wrong', 'UPDATE', 1),
        ('multi', 'UPDATE', 1),
        ('latest', '', 0),
        ('upgrade', 'UPDATE', 0),
        ('from2', 'UPDATE', 0),
        ('from3', 'UPDATE', 0),
        ('from4', 'UPDATE', 0),
        ('from5', 'UPDATE', 0),
        ('from6', 'UPDATE', 0),
    ]:
        log = home / 'calls'
        log.write_text('')
        (home / 'changed').unlink(missing_ok=True)
        r = subprocess.run(
            ['bash', 'update-clear-camera.sh'],
            input=answer + '\n',
            text=True,
            capture_output=True,
            env=dict(os.environ, HOME=tmp, TEST=case),
        )
        assert r.returncode == code and (' install ' in log.read_text()) == (case in ['upgrade', 'from2', 'from3', 'from4', 'from5', 'from6']), (
            case, log.read_text(), r.stdout, r.stderr
        )
        if case in ['upgrade', 'from2', 'from3', 'from4', 'from5', 'from6', 'latest']:
            assert 'in the foreground' in r.stdout, (r.stdout, r.stderr, log.read_text())
        print('PASS, simulated ADB:', case)
