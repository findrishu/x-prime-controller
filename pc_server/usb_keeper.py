"""Keeps adb reverse tunnel (tcp:55556) alive for VoltPad USB Direct mode."""

from __future__ import annotations

import os
import subprocess
import time
from pathlib import Path

ADB = Path(os.environ.get("LOCALAPPDATA", "")) / "Android" / "Sdk" / "platform-tools" / "adb.exe"


def main() -> None:
    if not ADB.exists():
        raise FileNotFoundError(f"adb not found at {ADB}")

    print("VoltPad USB keeper started...", flush=True)
    last_state = ""
    try:
        while True:
            try:
                res = subprocess.run([str(ADB), "reverse", "--list"], capture_output=True, text=True, timeout=8)
                out = res.stdout or ""
                if "tcp:55556" not in out:
                    rev = subprocess.run(
                        [str(ADB), "reverse", "tcp:55556", "tcp:55556"],
                        capture_output=True,
                        text=True,
                        timeout=8,
                    )
                    if rev.returncode == 0:
                        if last_state != "active":
                            print("USB Direct tunnel ACTIVE: tcp:55556 -> PC:55556", flush=True)
                            last_state = "active"
                    else:
                        if last_state != "waiting":
                            print("Waiting for USB phone...", flush=True)
                            last_state = "waiting"
                else:
                    if last_state != "active":
                        print("USB Direct tunnel ACTIVE: tcp:55556 -> PC:55556", flush=True)
                        last_state = "active"
            except Exception as exc:
                print(f"Tunnel check retry: {exc}", flush=True)
            time.sleep(2.5)
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
