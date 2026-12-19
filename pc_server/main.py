"""X-PRIME PC Server — GUI & CLI entry point."""

from __future__ import annotations

import argparse
import logging
import os
import subprocess
import sys
import threading
import time
import tkinter as tk
from pathlib import Path
from tkinter import messagebox, ttk

from protocol import DEFAULT_PORT
from server import PocketPadServer, ServerStats, get_local_ips


def _find_adb() -> str | None:
    local_app = os.environ.get("LOCALAPPDATA", "")
    cand = Path(local_app) / "Android" / "Sdk" / "platform-tools" / "adb.exe"
    return str(cand) if cand.exists() else None


def _resource_path(filename: str) -> Path:
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
    return base / filename


class UsbTunnel:
    """Sets up `adb reverse tcp:55556` ONLY while the server window is open, then removes it on exit."""

    def __init__(self, port: int) -> None:
        self.port = port
        self.adb = _find_adb()
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None
        self.active = False

    def start(self) -> None:
        if not self.adb or self._thread is not None:
            return
        self._stop.clear()
        self._thread = threading.Thread(target=self._loop, name="XPrime-USB-Tunnel", daemon=True)
        self._thread.start()

    def _run(self, *args: str) -> subprocess.CompletedProcess | None:
        assert self.adb is not None
        flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
        try:
            return subprocess.run(
                [self.adb, *args],
                capture_output=True,
                text=True,
                timeout=6,
                creationflags=flags,
            )
        except Exception:
            return None

    def _loop(self) -> None:
        while not self._stop.is_set():
            res = self._run("reverse", "--list")
            out = res.stdout if res and res.stdout else ""
            if f"tcp:{self.port}" not in out:
                rev = self._run("reverse", f"tcp:{self.port}", f"tcp:{self.port}")
                self.active = bool(rev and rev.returncode == 0)
            else:
                self.active = True
            self._stop.wait(2.5)

    def stop(self) -> None:
        self._stop.set()
        if self._thread is not None:
            self._thread.join(timeout=1.5)
            self._thread = None
        if self.adb:
            self._run("reverse", "--remove", f"tcp:{self.port}")
        self.active = False


class PocketPadApp:
    """Tkinter dashboard for monitoring and controlling the PocketPad PC server."""

    def __init__(self, server: PocketPadServer, tunnel: UsbTunnel | None = None) -> None:
        self.server = server
        self.tunnel = tunnel
        self.root = tk.Tk()
        self.root.title("X-PRIME PC Server")
        self.root.geometry("580x520")
        self.root.resizable(False, False)
        self.root.configure(bg="#0F172A")
        ico = _resource_path("xprime.ico")
        if ico.exists():
            try:
                self.root.iconbitmap(str(ico))
            except Exception:
                pass

        self._build_ui()
        self.root.protocol("WM_DELETE_WINDOW", self._on_close)
        self._schedule_refresh()

    def _build_ui(self) -> None:
        bg = "#0F172A"
        card_bg = "#1E293B"
        fg = "#F8FAFC"
        muted = "#94A3B8"
        accent = "#38BDF8"

        header = tk.Frame(self.root, bg=bg, padx=20, pady=14)
        header.pack(fill=tk.X)

        tk.Label(
            header,
            text="X-PRIME PC Receiver",
            font=("Segoe UI", 17, "bold"),
            fg=fg,
            bg=bg,
        ).pack(anchor=tk.W)
        tk.Label(
            header,
            text="Connect your phone on the same Wi-Fi network",
            font=("Segoe UI", 10),
            fg=muted,
            bg=bg,
        ).pack(anchor=tk.W, pady=(2, 0))

        # Network Card
        net_card = tk.Frame(self.root, bg=card_bg, padx=16, pady=12, highlightthickness=1, highlightbackground="#334155")
        net_card.pack(fill=tk.X, padx=20, pady=(0, 12))

        ips = get_local_ips()
        ip_text = f"Wi-Fi {ips[0]}:{self.server.bound_port}  |  USB TCP:{self.server.bound_tcp_port}"
        if len(ips) > 1:
            ip_text += f"  (alt: {ips[1]})"

        tk.Label(net_card, text="PC ADDRESS (AUTO-DISCOVERED BY APP)", font=("Segoe UI", 8, "bold"), fg=muted, bg=card_bg).pack(anchor=tk.W)
        tk.Label(net_card, text=ip_text, font=("Consolas", 14, "bold"), fg=accent, bg=card_bg).pack(anchor=tk.W, pady=(4, 6))

        xbox_ok = self.server.backend.xbox_available
        xbox_text = (
            "Virtual Xbox 360 Controller: READY (ViGEmBus)"
            if xbox_ok
            else "Virtual Xbox 360: UNAVAILABLE (WASD/Mouse fallback + KBM active)"
        )
        xbox_color = "#4ADE80" if xbox_ok else "#FBBF24"
        tk.Label(net_card, text=xbox_text, font=("Segoe UI", 9, "bold"), fg=xbox_color, bg=card_bg).pack(anchor=tk.W)

        # Multi-Player Slot Strip (P1-P4)
        slots_card = tk.Frame(self.root, bg=card_bg, padx=12, pady=10, highlightthickness=1, highlightbackground="#334155")
        slots_card.pack(fill=tk.X, padx=20, pady=(0, 10))
        tk.Label(slots_card, text="MULTI-PLAYER SLOTS (UP TO 4 PHONES)", font=("Segoe UI", 8, "bold"), fg=muted, bg=card_bg).pack(anchor=tk.W, pady=(0, 6))
        slots_row = tk.Frame(slots_card, bg=card_bg)
        slots_row.pack(fill=tk.X)
        self.slot_labels: list[tk.Label] = []
        self.slot_vars: list[tk.StringVar] = []
        for idx in range(4):
            sv = tk.StringVar(value=f"P{idx + 1}\nEmpty")
            lbl = tk.Label(
                slots_row,
                textvariable=sv,
                font=("Consolas", 9, "bold"),
                fg=muted,
                bg="#0F172A",
                padx=8,
                pady=6,
                highlightthickness=1,
                highlightbackground="#334155",
            )
            lbl.pack(side=tk.LEFT, expand=True, fill=tk.X, padx=(0 if idx == 0 else 6, 0))
            self.slot_labels.append(lbl)
            self.slot_vars.append(sv)

        # Status Card
        stat_card = tk.Frame(self.root, bg=card_bg, padx=16, pady=12, highlightthickness=1, highlightbackground="#334155")
        stat_card.pack(fill=tk.X, padx=20, pady=(0, 12))

        self.status_var = tk.StringVar(value="Waiting for phone...")
        self.client_var = tk.StringVar(value="Connected Phone: None")
        self.pps_var = tk.StringVar(value="Rate: 0 pkt/s   |   Total: 0")
        self.axes_var = tk.StringVar(value="LS (0.00, 0.00)  RS (0.00, 0.00)  LT 0.00  RT 0.00")

        tk.Label(stat_card, textvariable=self.client_var, font=("Segoe UI", 10, "bold"), fg=fg, bg=card_bg).pack(anchor=tk.W)
        tk.Label(stat_card, textvariable=self.status_var, font=("Segoe UI", 9), fg=accent, bg=card_bg).pack(anchor=tk.W, pady=(4, 2))
        tk.Label(stat_card, textvariable=self.pps_var, font=("Consolas", 9), fg=muted, bg=card_bg).pack(anchor=tk.W, pady=(2, 2))
        tk.Label(stat_card, textvariable=self.axes_var, font=("Consolas", 9), fg="#CBD5E1", bg=card_bg).pack(anchor=tk.W, pady=(4, 0))

        # Actions
        btn_row = tk.Frame(self.root, bg=bg, padx=20, pady=8)
        btn_row.pack(fill=tk.X)

        style = ttk.Style()
        style.theme_use("clam")

        reset_btn = tk.Button(
            btn_row,
            text="Reset All Inputs",
            command=self._reset_inputs,
            bg="#334155",
            fg=fg,
            activebackground="#475569",
            activeforeground=fg,
            relief=tk.FLAT,
            padx=12,
            pady=6,
            font=("Segoe UI", 9, "bold"),
        )
        reset_btn.pack(side=tk.LEFT)

        fw_btn = tk.Button(
            btn_row,
            text="Firewall Tip",
            command=self._show_firewall_tip,
            bg="#1E293B",
            fg=accent,
            activebackground="#334155",
            activeforeground=fg,
            relief=tk.FLAT,
            padx=12,
            pady=6,
            font=("Segoe UI", 9),
        )
        fw_btn.pack(side=tk.LEFT, padx=(10, 0))

        quit_btn = tk.Button(
            btn_row,
            text="Stop & Quit",
            command=self._on_close,
            bg="#DC2626",
            fg=fg,
            activebackground="#B91C1C",
            activeforeground=fg,
            relief=tk.FLAT,
            padx=12,
            pady=6,
            font=("Segoe UI", 9, "bold"),
        )
        quit_btn.pack(side=tk.RIGHT)

        tk.Label(
            self.root,
            text="Security: Ports stay open ONLY while this window is open (TCP 55556 = localhost only). Close to shut down immediately.",
            font=("Segoe UI", 8),
            fg="#4ADE80",
            bg=bg,
        ).pack(side=tk.BOTTOM, pady=10)

    def _reset_inputs(self) -> None:
        self.server.backend.reset_all()
        self.server.stats.last_action = "Manually reset all inputs"

    def _show_firewall_tip(self) -> None:
        messagebox.showinfo(
            "Windows Firewall Help",
            f"If your phone cannot find this PC on Wi-Fi:\n\n"
            f"1. Make sure both PC and phone are on the same Wi-Fi (not Guest network).\n"
            f"2. Run PowerShell as Administrator and allow UDP {self.server.bound_port}:\n"
            f'   New-NetFirewallRule -DisplayName "X-PRIME UDP" -Direction Inbound -Protocol UDP -LocalPort {self.server.bound_port} -Action Allow',
        )

    def _schedule_refresh(self) -> None:
        s: ServerStats = self.server.stats
        active_count = len(s.slots)
        if active_count > 0:
            self.client_var.set(f"Connected Players: {active_count} / 4")
        else:
            self.client_var.set("Connected Players: 0 / 4 (listening)")

        for idx in range(4):
            info = s.slots.get(idx)
            if info is not None:
                ip_short = info["addr"].split(":")[0]
                self.slot_vars[idx].set(f"P{idx + 1} • {info['transport']}\n{ip_short}")
                self.slot_labels[idx].configure(fg="#4ADE80", highlightbackground="#22C55E")
            else:
                self.slot_vars[idx].set(f"P{idx + 1}\nEmpty")
                self.slot_labels[idx].configure(fg="#64748B", highlightbackground="#334155")

        self.status_var.set(f"Status: {s.last_action}")
        self.pps_var.set(f"Rate: {s.packets_per_sec} pkt/s   |   Total: {s.packets_received}")
        self.axes_var.set(
            f"LS ({s.lx:+.2f},{s.ly:+.2f})  RS ({s.rx:+.2f},{s.ry:+.2f})  LT {s.lt:.2f}  RT {s.rt:.2f}  BTN 0x{s.btns:04X}"
        )
        self.root.after(80, self._schedule_refresh)

    def _on_close(self) -> None:
        try:
            self.server.stop()
        finally:
            if self.tunnel is not None:
                self.tunnel.stop()
        self.root.destroy()

    def run(self) -> None:
        self.root.mainloop()


def run_cli(server: PocketPadServer) -> None:
    """Run server in headless terminal mode."""
    ips = get_local_ips()
    print(f"X-PRIME PC Server running on {', '.join(ips)}:{server.bound_port}")
    print(f"Virtual Xbox 360: {'READY' if server.backend.xbox_available else 'UNAVAILABLE (KBM only)'}")
    print("Press Ctrl+C to stop.")
    try:
        while True:
            time.sleep(1.0)
    except KeyboardInterrupt:
        print("\nStopping X-PRIME server...")
    finally:
        server.stop()


def main() -> int:
    parser = argparse.ArgumentParser(description="X-PRIME PC Game Controller Server")
    parser.add_argument("--port", type=int, default=DEFAULT_PORT, help=f"UDP port (default {DEFAULT_PORT})")
    parser.add_argument("--cli", action="store_true", help="Run without GUI window")
    parser.add_argument("--dry-run", action="store_true", help="Log inputs without injecting OS events")
    args = parser.parse_args()

    logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")

    server = PocketPadServer(port=args.port, dry_run=args.dry_run)
    server.start()
    tunnel = UsbTunnel(server.bound_tcp_port)
    tunnel.start()

    if args.cli:
        try:
            run_cli(server)
        finally:
            tunnel.stop()
    else:
        app = PocketPadApp(server, tunnel=tunnel)
        app.run()
    return 0


if __name__ == "__main__":
    sys.exit(main())
