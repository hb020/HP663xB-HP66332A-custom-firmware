#!/usr/bin/env python3
"""Verify the B image (or A with --a0203) using Ghidra and the objdump listing."""
import argparse
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SHARED = ROOT.parent / "66332A"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--a0203", action="store_true", help="verify the 66332A build instead")
    args = parser.parse_args()
    root = SHARED if args.a0203 else ROOT
    image = root / ("66332A-A.02.03.BIN" if args.a0203 else "663xB-A.02.04.BIN")
    build = root / "patch/build"
    verify = root / "patch/verify"
    rev = "A0203" if args.a0203 else "A0204"
    headless = os.environ.get("GHIDRA_HEADLESS", "/opt/homebrew/opt/ghidra/libexec/support/analyzeHeadless")
    disasm = f"Verify{rev}Disasm"
    scripts = {disasm: f"verify_disasm_{rev}.txt", f"Emulate{rev}": f"emulate_{rev}.txt"}
    # Under home: stable Ghidra settings layout, no changes to the GUI extension installation.
    with tempfile.TemporaryDirectory(dir=Path.home(), prefix="gh663xb-") as tmp:
        config = Path(tmp) / "config"
        extensions = config / "ghidra/ghidra_12.2_PUBLIC/Extensions"
        extensions.mkdir(parents=True)
        (extensions / "TMS320C3x").symlink_to(SHARED / "ghidra/TMS320C3x", target_is_directory=True)
        cmd = [headless, tmp, "Verify" + rev, "-import", str(image), "-loader", "BinaryLoader",
               "-processor", "TMS320C3x:LE:32:default", "-noanalysis", "-scriptPath", str(verify)]
        for script in scripts:
            cmd.extend(["-postScript", script + ".java", str(build / "symbols.json")])
        run = subprocess.run([*cmd, "-deleteProject"], env={**os.environ, "XDG_CONFIG_HOME": str(config)},
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        reports = {}
        for script, filename in scripts.items():
            lines = re.findall(rf"^INFO\s+{script}\.java> (.*?) \(GhidraScript\)\s*$", run.stdout, re.M)
            if run.returncode or not lines or not re.fullmatch(r"RESULT PASS(?: \(\d+ passed, 0 failed\))?", lines[-1]):
                sys.exit(run.stdout)
            (Path(tmp) / filename).write_text("\n".join(lines) + "\n")
            reports[filename] = "\n".join(lines) + "\n"
            print(f"{script}: {lines[-1]}", flush=True)
        check = subprocess.run([sys.executable, str(SHARED / "patch/verify/compare_listing.py"),
                                "--ghidra", str(Path(tmp) / scripts[disasm]),
                                "--lst", str(build / "signed_voltage.lst"), "--symbols", str(build / "symbols.json"),
                                "--image", str(image)], stdout=subprocess.PIPE, text=True)
        print(check.stdout, end="")
        check.check_returncode()
        if not args.a0203:
            reports["compare_listing_A0204.txt"] = check.stdout
        out = verify / "results"
        out.mkdir(exist_ok=True)
        for name, text in reports.items():
            (out / name).write_text(text)


if __name__ == "__main__":
    main()
