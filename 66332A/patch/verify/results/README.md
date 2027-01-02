# Saved verification results (66332A, firmware A.02.03)

These files are the output of the verification run documented in [OUTPUT_HANDLING.md](../../../../OUTPUT_HANDLING.md#verification). They are tracked in git on purpose. Unlike the 663xB results, which `verify_a0204.py` overwrites on every run, these files serve as the **reference** for the 66332A workflow:

- `diff "$P/EmulateA0203.txt" patch/verify/results/emulate_A0203.txt` must print nothing. Without this file, a fresh emulation run cannot be compared with anything.
- `compare_listing.py` run without `--ghidra` reads `verify_disasm_A0203.txt`. This allows the objdump cross-check without the 1–2 minute Ghidra run.
- The documentation quotes counts and results from these files.

| File | Content |
|---|---|
| `verify_disasm_A0203.txt` | Ghidra's listing of the patch (`0xD400..0xD825`), including the SCPI and panel tables, per-routine stack and register checks, splices, heap and version strings. |
| `emulate_A0203.txt` | 476 passing checks, including relay mode, the panel editor, SCPI limits and error queue, preset storage, RCL0 and diagnostic bounds. |

Both files contain only output about the added patch code; they contain no stock ROM code or text.

After changing `signed_voltage.s` or any shared `common/*.inc`, rerun the verifiers and review the differences. From the repository root, `python3 663xB/patch/verify/verify_a0204.py --a0203` regenerates these reports after all checks pass. See the [build instructions](../../../../OUTPUT_HANDLING.md#building).
