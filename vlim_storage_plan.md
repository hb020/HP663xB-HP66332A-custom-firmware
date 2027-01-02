# VLIM plan — preset storage and SCPI control

Status: planned, not implemented. Applies to the extended firmware A.02.03 (66332A) and
A.02.04 (663xB).

## Problem

The front-panel voltage limits (`VLIM:LO`/`VLIM:HI`, RAM `0x8832F8..FE`) are lost on
power cycle, are not saved by `*SAV`, and cannot be read, set, or enforced through SCPI.
The stock preset records (4 × 16 words at
logical `0x43`/`0x44`, one shared STATE checksum) have no free words, and changing them
would break backwards compatibility.

## Approach

Add four separate **extension records** in the logical NVRAM space the stock firmware never
touches, one per preset slot, each **16 words = 1 checksum + 15 data words**.
Share the live window between the panel and SCPI, and enforce it on immediate SCPI
voltage programming only. The window is not an output safety limit.

- **Target part: 93C76** (8 kbit, 512 × 16 bit = 256 logical 32-bit words, `0x00..0xFF`).
  The stock firmware already sends 10-bit addresses; on a 93C76 the top address bit is ignored,
  so everything must stay below logical `0x100`. The 93C86 fitted to the 6634B
  ([close-up](docs/6634B_pcb_cpu_eeprom.png)) has the same layout plus `0x100..0x1FF`; document
  that as "also possible / more space", not used.
- **Placement: logical `0xC0..0xFF` on both families** (identical addresses on 66332A and 663xB);
  `0x83`/`0x84..0xBF` stays free for later use.
  - Slot n record at `0xC0 + 16*n`, n = 0..3.
- **Record layout** (all 32-bit words, same word conventions as the stock image):

  | Word | Content |
  |---|---|
  | 0 | Checksum: one's complement of the sum of words 1..15 (stock method) |
  | 1 | Magic + format version (e.g. `'V''L'` + version 1) |
  | 2 | Binding: sum (mod 2^32) of the 16 stock words of the same slot as written |
  | 3 | Active bits (LO=1, HI=2), copy of `ACTIVE` |
  | 4 | `LIM_MODE` (relay mode the limits were set in) |
  | 5 | `USER_LO` (DSP float) |
  | 6 | `USER_HI` (DSP float) |
  | 7..15 | Reserved, written as 0 (9 spare values for future use) |

- **Validity on recall:** checksum OK, magic/version known, and binding equals the sum of the
  slot's stock record. The binding makes stale records harmless after a stock (A.01.0x)
  firmware `*SAV`, `EEINIT`/`ROMUPD`, a raw restore, or a power loss between the stock write and
  the extension write.
- **Stock content untouched:** stock records, the STATE checksum, CAL/RDO/RST/CONFIG and their
  checksums are unchanged. Stock firmware never reads `0xC0..0xFF`, so downgrade is safe.
  No new self-test error code; an invalid extension is silently treated as absent.

## Behaviour

- `*SAV n` (SCPI and front panel): stock write + stock STATE checksum, then the slot's
  extension record (always written, also when no limit is active → `ACTIVE`=0).
- `*RCL n` with a **valid** extension: restore `ACTIVE`/`USER_LO`/`USER_HI`/`LIM_MODE`, then apply
  the existing rules: relay mode differs from `LIM_MODE` → clear; recalled signed voltage outside
  the window → clear the limits and keep the voltage. Limits never move the output.
- `*RCL n` with **no valid** extension (old preset, blank `0xFFFFFFFF`, corrupt): behave as the
  current A.02.0x firmware does today: keep the existing window only if the recalled voltage is
  inside it, else clear.
- **Power-on with `OUTP:PON:STAT RCL0`:** restore slot 0 limits with the same rules.
  `OUTP:PON:STAT RST` and `*RST`: limits cleared (unchanged).
- **`DIAG:EEPR?` read** bound raised to `0x100` (read only). DIAG writes and `CAL`/section
  writers keep the stock bound (the stock section lookup `FUN_2B44` only knows 5 sections).
- [getnvram.py](getnvram.py): for A.02.03/A.02.04 also read `0xC0..0xFF`, describe and type the
  words, verify each extension checksum (warn, not fail, when a record is blank/invalid, because
  blank is the legitimate initial state); keep stock-revision behaviour and the binary format
  choice explicit (stock part first, extension appended only for extended firmware).

### SCPI control and enforcement

- `VOLTage:LIMit:LOW <voltage>` and `VOLTage:LIMit:HIGH <voltage>` edit the same state
  as the panel, using the panel's numeric range and ordering rules. A bound that
  crosses the other is clamped to it. Setting a bound to its model endpoint clears
  that bound. Edits do not change the setpoint or relay polarity, even if the current
  setpoint is outside the new window. Limits set from either interface are saved in
  the same extension record.
- `VOLTage:LIMit:LOW?` and `VOLTage:LIMit:HIGH?` return the effective bounds in
  volts. An inactive bound reports its model endpoint: `0..Vmax` in manual mode or
  without Option 760, and `-Vmax..+Vmax` in AUTO with the option.
- Immediate `VOLTage` setters, including existing equivalent spellings and `MIN`/`MAX`
  arguments, resolve the request as before. Run the existing model-range validation
  first; failures still give `-222, Data out of range`. If an otherwise valid request
  lies strictly outside an active user bound, enqueue `-221, Settings conflict`,
  readable via `SYSTem:ERRor?`. Endpoints are inclusive. Compare signed requests in
  AUTO and programmed magnitudes in manual mode or without the option. An inactive
  bound adds no check; preserve the stock model-range tolerance.
- A window conflict does not clamp the request, change the setpoint, requested
  polarity, or staged trigger state, or post output events. Parser errors, `VOLTage?`
  (including its existing `MIN`/`MAX` queries), `VOLTage:TRIGger` and trigger
  application, COMP, explicit polarity commands, and front-panel editing are unchanged.
  Recall follows the rules above; it does not reject or clamp the recalled voltage.

## Implementation notes

- Stock primitives: read `FUN_2AEF(addr, dst, count)` / write `FUN_2B10(addr, src, count)`
  (logical words), EEPROM lock `FUN_9B0F(0,4)` / unlock `FUN_9B45(4)` as in the stock save at
  `0x61A1..0x61B4` (66332A) / `0x620E..` (663xB). Find the 663xB equivalents of every address.
- Save hook: existing `sv_save_record` (`0x619C` / `0x6209`) already branches to the stock
  write; add a post-write hook after the stock checksum write (before unlock) that builds the
  16-word record on the stack and writes it. Compute the binding from the slot words in the RAM
  mirror after the copy.
- Recall hook: existing `sv_recall_idle` (`0x6159` / `0x61C6`) calls `vl_recall`; extend it to
  load and validate the slot's extension (needs the slot number: trace it in `0x610A` / `0x6177`).
- Power-on: verify whether the RCL0 path (`0x5E88` / `0x5EF2`) reaches the same recall code; if
  not, add a hook.
- RAM: only one spare word (`0x8832FF`) is left in the reserved block; use a stack frame for the
  16-word buffer, no new globals unless a free RAM range is proven.
- Shared code goes in a new `common/vlim_store.inc`; model files supply addresses.
- For both ROMs, trace the voltage command group, default/immediate and triggered
  descriptors, numeric parameter and result layouts, and stock range validation.
  Verify how the native error path maps to `-221` and queues it before choosing an
  internal return value. Verify available ROM space before placing descriptors and
  handlers.
- Reuse the bound calculation and state update logic in [panel_limits.inc](common/panel_limits.inc)
  without depending on panel editor or display-only state. Check the window in the
  immediate SCPI setter path after model validation but before any programming side
  effect, not in a shared programmer used by the panel, COMP, or triggers.
- Build scripts ([build_a0203.py](66332A/patch/build_a0203.py),
  [build_a0204.py](663xB/patch/build_a0204.py)): new hooks with expected original words,
  cave still erased and in range, DIAG bound edit (`0x2662` `CMPI #0x83` → `#0x100`, and the
  663xB equivalent) checked against the original word. Check SCPI descriptor patches
  against expected original words and verify placement of new code and data.

## Docs

- [README.md](README.md): explain shared panel/SCPI limits, what immediate voltage
  programming enforces, and how the limits persist through presets and RCL0.
- [SCPI.md](SCPI.md) and the [663xB analysis README](663xB/analysis/README.md): document
  the limit setters and queries, error precedence, and which paths are unaffected.
- [OUTPUT_HANDLING.md](OUTPUT_HANDLING.md): record layout, validity rules, recall/power-on
  behaviour, SCPI enforcement, hooks table.
- [CALIBRATION_EXPORT.md](CALIBRATION_EXPORT.md): extension section, `DIAG:EEPR?` range, the
  "no spare word" paragraph updated (spare range now identified and used), 93C76 target,
  **93C86 may also be possible** (more space `0x100..0x1FF`, but not relied upon), 93C76
  aliasing warning above `0xFF`.
- [emulator_plan.md](emulator_plan.md): EEPROM row/`hw-eeprom` mention the extension records and
  the 93C76 target.
- [getnvram.py](getnvram.py) header map extended.

## Verification

- Ghidra emulation (`EmulateA0203.java`, `EmulateA0204.java`, `PanelLimitChecks.java`): add an
  EEPROM model behind the read/write wrappers; tests for save/recall round trip, legacy blank
  record, corrupt checksum, binding mismatch (stock-style overwrite), mode mismatch, voltage
  outside window, power-on RCL0, DIAG read beyond `0x83` and DIAG write still rejected.
- On both ROMs, test SCPI descriptor lookup with short and long headers and numeric
  query formatting. Verify panel/SCPI parity, endpoint clearing, crossed bounds,
  and save/recall in both panel-to-SCPI and SCPI-to-panel directions, including RCL0.
- Test immediate voltage at both endpoints and beyond both active bounds, with one
  or neither bound active, in signed AUTO and manual/no-option modes. Cover
  `MIN`/`MAX`, stock range tolerance, `-222` precedence, and the actual `-221` error
  queue response with no programming side effects. Regression-test the unchanged
  panel, trigger, and COMP paths.
- Disassembly verifiers (`VerifyA020x*`, `compare_listing.py`, `verify_a0204.py`) updated.
- [test_getcal.py](test_getcal.py) for the new getnvram.py decoding/checksum logic.
- Add bench cases for SCPI limits, error reporting, and preset storage to the
  documented test list. The earlier 663xB ROM test does not cover these planned changes.
