# VLIM plan — preset storage and SCPI control

Status: implemented and verified offline on A.02.03 (66332A) and A.02.04 (663xB).
Bench validation is outstanding. The earlier 6634B hardware test predates this change.

## Problem

Previously the front-panel voltage limits (`VLIM:LO`/`VLIM:HI`, RAM `0x8832F8..FE`)
were lost on power cycle, were not saved by `*SAV`, and were unavailable through SCPI.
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
  ([close-up](docs/6634B_pcb_cpu_eeprom.png)) adds `0x100..0x1FF`, which is not used.
- **Placement: logical `0xC0..0xFF` on both families** (identical addresses on 66332A and 663xB);
  `0x83`/`0x84..0xBF` stays free for later use.
  - Slot n record at `0xC0 + 16*n`, n = 0..3.
- **Record layout** (all 32-bit words, same word conventions as the stock image):

  | Word | Content |
  |---|---|
  | 0 | Checksum: one's complement of the sum of words 1..15 (stock method) |
  | 1 | Magic + format version `0x564C0001` (`VL`, version 1) |
  | 2 | Binding: sum (mod 2^32) of the 16 stock words of the same slot as written |
  | 3 | Active bits (LO=1, HI=2), copy of `ACTIVE` |
  | 4 | `LIM_MODE` (relay mode the limits were set in) |
  | 5 | `USER_LO` (DSP float) |
  | 6 | `USER_HI` (DSP float) |
  | 7..15 | Reserved, written as 0 (9 spare values for future use) |

- **Validity on recall:** checksum OK, magic/version known, `ACTIVE` in `0..3`, `LIM_MODE`
  in `0..1`, and binding equal to the sum of the slot's stock record. The binding detects
  a changed stock sum after a stock `*SAV`, raw restore or interrupted write. It cannot
  distinguish different saves with the same sum.
- **Stock content untouched:** stock records, the STATE checksum, CAL/RDO/RST/CONFIG and their
  checksum formats are unchanged. Stock firmware ignores `0xC0..0xFF`, but cannot decode
  the separate [opposite trigger-sign marker](OUTPUT_HANDLING.md#behaviour).
  No new self-test error code; an invalid extension is silently treated as absent.

## Behaviour

- `*SAV n` (SCPI and front panel): stock write + stock STATE checksum, then the slot's
  extension record (always written, also when no limit is active → `ACTIVE`=0).
- `*RCL n` with a **valid** extension: restore `ACTIVE`/`USER_LO`/`USER_HI`/`LIM_MODE`, then apply
  the existing rules: relay mode differs from `LIM_MODE` → clear; recalled signed voltage outside
  the window → clear the limits and keep the voltage. Limits never move the output.
- `*RCL n` with **no valid** extension (old preset, blank `0xFFFFFFFF`, corrupt):
  keep the live window only if the recalled mode matches and voltage is inside it.
- **Power-on with `OUTP:PON:STAT RCL0`:** restore slot 0 limits with the same rules.
  `OUTP:PON:STAT RST` and `*RST`: limits cleared (unchanged).
- **`DIAG:EEPR?` read** bound raised to `0x100` (read only). DIAG writes and `CAL`/section
  writers keep the stock bound (the stock section lookup `FUN_2B44` only knows 5 sections).
- [getnvram.py](getnvram.py): `--vlim` appends `0xC0..0xFF` directly after the stock
  export, without gap padding. Blank or invalid records warn but retain the raw words.
  The flag is opt-in because earlier A.02 builds share the revision strings and reject
  extended reads. Default exports remain stock-sized.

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

Addresses below are 66332A / 663xB DSP word addresses.

- [Storage](common/vlim_store.inc) uses stock EEPROM read `0x2AEF` / `0x2B16`,
  write `0x2B10` / `0x2B37`, lock `0x9B0F` / `0x9B47` and unlock `0x9B45` / `0x9B7D`.
  The 16-word buffer is on the stack; no new globals are needed.
- Save (`0x619C` / `0x6209`) snapshots the limits with the stock slot. The stock
  write and checksum sequence returns at `0x61B1` / `0x621E` for the extension
  write before unlock. The binding covers the actual slot words in the RAM mirror.
- Recall (`0x6159` / `0x61C6`) identifies an aligned slot from `AR4` relative to
  the mirror and validates its extension before `vl_recall`. Power-on `RCL0`
  (`0x5E88` / `0x5EF2`) uses the same hook. The separate RST payload is not a slot.
- The DIAG validator is shared by reads and writes. Only the query call at
  `0x26DC` / `0x2703` is redirected, retaining the calibration-mode gate.
- [Command tables](common/vlim_tables.inc) preserve `LEV` as the default child.
  [SCPI handlers](common/vlim_scpi.inc) reuse [panel logic](common/panel_limits.inc)
  without display side effects. The immediate guard runs before programming.
  Internal event `-0x2400` maps to `-221` at `0xF639` / `0xF671`; the text lookup
  at `0x6FC0` / `0x7031` delegates other errors to stock code.
- Both [A](66332A/patch/build_a0203.py) and [B](663xB/patch/build_a0204.py)
  builders check original hook words and reserve space for the event and patch.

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

- Ghidra emulation (`EmulateA0203.java`, `EmulateA0204.java`, `PanelLimitChecks.java`):
  an EEPROM model behind the read/write wrappers tests save/recall round trips, legacy blank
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
- Offline results: [476 checks on A](66332A/patch/verify/results/emulate_A0203.txt)
  and [479 on B](663xB/analysis/README.md#rebuild-and-verify), no failures or memory
  faults. Both listing comparisons had zero mismatches.
- Outstanding: [bench tests](OUTPUT_HANDLING.md#bench-test-suggested-cautious)
  for SCPI limits, error reporting, preset storage, power-on and export.
