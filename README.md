# HP663xB/HP66332A additions  <!-- omit in toc -->

- [Goal of the repository](#goal-of-the-repository)
- [New ROM with more functionality](#new-rom-with-more-functionality)
  - [Status of the work on the ROM](#status-of-the-work-on-the-rom)
  - [Stock firmware](#stock-firmware)
  - [What does this new firmware bring](#what-does-this-new-firmware-bring)
    - [1) Transparent 4 quadrant voltage control](#1-transparent-4-quadrant-voltage-control)
      - [Relay polarity mode: `OUTP:REL:POL NORM|REV|AUTO`](#relay-polarity-mode-outprelpol-normrevauto)
      - [Signed current and voltage (when in AUTO mode)](#signed-current-and-voltage-when-in-auto-mode)
      - [More details](#more-details)
    - [2) Front-panel voltage limits](#2-front-panel-voltage-limits)
  - [How to program the ROM](#how-to-program-the-rom)
  - [How to build the target binaries](#how-to-build-the-target-binaries)
    - [Directory map](#directory-map)
    - [Minimum inputs and other supplied files](#minimum-inputs-and-other-supplied-files)
    - [Generated directories and contents after disassembly (see below)](#generated-directories-and-contents-after-disassembly-see-below)
    - [Toolchain setup](#toolchain-setup)
  - [Optional: Disassembly, regenerate the stock projects and analysis exports](#optional-disassembly-regenerate-the-stock-projects-and-analysis-exports)
- [NVRAM dump tool for these PSUs](#nvram-dump-tool-for-these-psus)
- [Documentation](#documentation)

![front](img/front.png)

# Goal of the repository

This repo holds work on NVRAM and the ROMs of the HPAK 663xB / 66332A (and other compatible models)

The HP/Agilent/Keysight 663xB and 66332A power supplies are quite popular because of their capability to source and sink current. With the [relay option (opt 760)](https://github.com/hb020/HP6632B_relay_board) and [front connectors (opt 020)](https://github.com/hb020/HP6632B_binding_posts) , they can even become nice 4 quadrant bench power supplies. 

![opt760](img/opt760.png)  ![opt020](img/opt020.png)

# New ROM with more functionality

This new ROM provides 2 main additions:

- [1) Transparent 4 quadrant voltage control](#1-transparent-4-quadrant-voltage-control)
- [2) Front-panel voltage limits](#2-front-panel-voltage-limits)

| Image | Target device | Target ROM |
|---|---|---|
| [`663xB-A.02.04.BIN`](663xB/663xB-A.02.04.BIN) | 6631B, 6632B, 6633B, 6634B, ... | 27C2048 (128K×16) |
| [`66332A-A.02.03.BIN`](66332A/66332A-A.02.03.BIN) | 66332A, ... | 27C2048 (128K×16) |
| [`663xB-A.02.04_4096.BIN`](663xB/663xB-A.02.04_4096.BIN) | 6631B, 6632B, 6633B, 6634B, ... | 27C4096 (256K×16) |
| [`66332A-A.02.03_4096.BIN`](66332A/66332A-A.02.03_4096.BIN) | 66332A, ... | 27C4096 (256K×16) |

## Status of the work on the ROM

An earlier 663xB build was tested successfully on a 6634B. The current builds add
VLIM preset storage and SCPI control. Both have been checked in emulation, **not
on hardware**. The revision strings have not changed.

## Stock firmware

There are 2 main stock firmwares:
* for the "System DC Power Supply" versions, like the 6631B, 6632B, 6633B, 6634B: latest official firmware is [A.01.04](663xB/663xB-A.01.04.BIN)
* for the "Dynamic Measurement DC Source" versions, like the 66332A: latest official firmware is [A.01.03](66332A/66332A-A.01.03.BIN)

These firmwares are also used on other PSUs from the same era:

* A.01.03:
  * 100W
    * HP66332A 
  * 40-50W
    * HP6611C
    * HP66311A
    * HP66311B
    * HP66311J1
    * HP66312A
    * HP66312J8
    * HP66312J9
  * unknown
    * HP66308A
* A.01.04:
  * 100W
    * HP6631B
    * HP6632B
    * HP6633B
    * HP6634B
  * 40-50W
    * HP6611C
    * HP6612C
    * HP6613C
    * HP6614C


Not all support the same options, wattage or sink capabilities. It is possible to transform a 6632B into a 66332A, see [here](https://nicolas.tv/blog/6632b-to-66332a-mod).

The target 100 W models (66332A and 663xB) have symmetrical sink and source capabilities.

## What does this new firmware bring

### 1) Transparent 4 quadrant voltage control

This change makes it possible to program positive and negative voltages directly, without having to switch the output relays.

It is based on 2 elements:
- An added relay polarity mode: `AUTO`
- Signed current and voltage handling

It is fully retro compatible: manual relay control is still possible, and the instruments behaves as stock in that case.

#### Relay polarity mode: `OUTP:REL:POL NORM|REV|AUTO`

- `OUTP:REL:POL NORM` or `REV` selects **manual mode**: the stock polarity setter runs and every addition in the next section is disabled, so the unit behaves like the stock firmware. This is the default.
- `OUTP:REL:POL AUTO` selects **AUTO mode**: the sign of the programmed voltage selects the polarity, as described below. The programmed polarity is kept until the next voltage.
- `OUTP:REL:POL?` returns `NORM` or `REV` in manual mode and `AUTO_NORM` or `AUTO_REV` in AUTO mode.
- The front-panel Output → `RELAY` polarity item offers `NORM`, `REV` and `AUTO`. COMP `POL 0`/`POL 1` select manual `REV`/`NORM`.
- The mode follows the same rules as `NORM`/`REV`: it is bit 30 of the state record (`AUTO_BIT` in [relay_mode.inc](common/relay_mode.inc)), next to the polarity bit. `*SAV`/`*RCL` carry it, `*RST` selects manual `NORM`, and power-on follows `OUTP:PON:STAT` (`RST` → manual, `RCL0` → slot 0). Changing the mode directly clears the live limits without writing EEPROM. Recall checks the [restored limits](#2-front-panel-voltage-limits) against the restored mode. Leaving AUTO turns a staged signed `VOLT:TRIG` into an ordinary staged magnitude.
- On the 66332A, an acquisition started in manual mode cannot be fetched as a signed reading after switching to AUTO (error 603); measure again.
- Without Option 760, `OUTP:REL:POL` and its query return −241 as in the stock firmware, and a recalled AUTO bit has no effect.

#### Signed current and voltage (when in AUTO mode)

- **User interface:** The front-panel `VOLT` editor shows the signed setpoint and lets the knob and arrow keys cross zero, without using the Output menu. Negative voltage selects `REV`; zero or positive selects `NORM`. The voltage and current meters follow applied polarity, swapping MAX/MIN and HIGH/LOW before negating in `REV`.
- **SCPI:** Existing `VOLT` and `VOLT:TRIG` commands accept signed values up to the stock model limit in either direction, and their queries report the sign. `MIN` and `MAX` in `VOLT`, `VOLT?`, `VOLT:TRIG` and `VOLT:TRIG?` select the negative and positive limits. A triggered voltage changes polarity only when applied. Scalar voltage and current measurements report signed DC, MAX, MIN, HIGH and LOW; RMS and array readings are unchanged. `CURR` stays a positive limit and applies in both directions.
- **NVRAM:** `*SAV` and `*RCL` preserve the immediate and triggered signs without arming a trigger on recall. The record layout, checksums and calibration data are unchanged. Existing presets remain readable, but stock firmware cannot decode the new marker used when the two saved polarities differ.
- **Other changes:** The patch reuses the stock relay switching sequence. Without Option 760, voltages are unsigned but the [user limits](#2-front-panel-voltage-limits) still apply. An AUTO preference adds an option probe. Recalling a preset saved with opposite immediate and triggered polarities restores the triggered voltage as a positive magnitude.

**Unchanged by this:**

- The current setpoint (`CURR`) and `CURR:TRIG` remain nonnegative current limits, including in AUTO reverse polarity. `CURR?` returns the programmed value, not a polarity-adjusted reading. For example, `CURR` 0.5 remains a 0.5 A setting in either polarity. Note that in AUTO reverse polarity, scalar `MEAS:CURR?` and the panel current meter can report the opposite sign without changing `CURR?`
- The `CC+`/`CC-` status bits, `OVP`, `OCP`, calibration and COMP `VSET` are unchanged.

**Model-specific differences**

| | [66332A](OUTPUT_HANDLING.md#signed-voltage--relay-polarity-firmware-a0203) | [663xB](663xB/analysis/README.md#what-changes) |
|---|---|---|
| SCPI scalar voltage and current readback | `MEAS` and `FETC` use the polarity at acquisition. A reversal during the sweep returns error `603` instead of a reading. | `MEAS` uses the applied polarity when the query starts. Buffered `FETC:VOLT?` and `FETC:CURR?` remain unsupported on the 6632B/6633B/6634B. |
| Firmware identification | Front-panel `ROM:` and `*IDN?`: `A.02.03`; COMP `ROM?`: `A02 A03`. | Front-panel `ROM:` and `*IDN?`: `A.02.04`; COMP `ROM?`: `A02 A04`. |

#### More details

Both explicit and implicit switching change the same polarity bit. The difference is when that bit changes and whether the voltage magnitude changes with it.

*Two polarity states drive the signs*

- **Programmed polarity:** what has been requested. This is bit 23 of the output state word.
- **Applied polarity:** what the relays are actually switched to. The stock relay sequencer updates it after it finishes switching.

*How each path changes the polarity*

| Path | What it changes |
|---|---|
| Explicit: front-panel Output → `RELAY NORM/REVERSE`, `OUTP:REL:POL NORM\|REV`, COMP `POL` | Only the programmed polarity, using the stock setter; the setpoint magnitude is not touched. This leaves AUTO mode. |
| Implicit (AUTO only): front-panel or SCPI `VOLT` | Sets programmed polarity and magnitude together. Negative selects `REV`; zero or positive selects `NORM`. |
| Implicit (AUTO only): `VOLT:TRIG` | Stages the polarity selected by the sign. It is applied together with the magnitude only when the trigger fires. |

In every case, the stock relay sequencer does the actual switching and updates the applied polarity afterwards.

*What happens to the signs in AUTO mode (Option 760 fitted)*

| Quantity | Sign follows | Result |
|---|---|---|
| `VOLT?`, front-panel `VOLT` setpoint | Programmed polarity | After `OUTP:REL:POL AUTO` then `VOLT -5`, `VOLT?` returns −5 immediately, even before the relays have moved. |
| `VOLT:TRIG?` | Pending polarity if a signed trigger is staged, otherwise programmed polarity | |
| Scalar voltage and current readings: `MEAS:VOLT[:DC]?`, `MEAS:CURR[:DC]?` and their `:MAX/:MIN/:HIGH/:LOW?`, plus the front-panel V and I meters | Applied polarity | Value = stock reading × (−1 in `REV`). MAX and MIN, and HIGH and LOW, are swapped before negating. A negative stock reading keeps its meaning: an internal −0.1 A (sinking) reads +0.1 A in `REV`, still sinking because the voltage is now negative. The result is the voltage and current at the output terminals, so a sourcing supply reads −V and −I in `REV` and V×I stays positive. "No data" sentinels are kept as they are. |
| RMS (`ACDC`) and array readings | Not patched | They keep the stock sign, so in `REV` they disagree with the scalar readings. |
| `CURR?`, `CURR:TRIG?`, front-panel `CURR` | Not patched | The setpoint stays a positive magnitude. It is a limit that applies in both directions, see below. |
| `CC+`/`CC-` operation status bits | Not patched | They keep the regulator's sense. In `REV`, a supply limiting while sourcing reports `CC+` while the current reads negative. |

*Why the current setpoint stays positive*

There is only one current setpoint, and the stock range check keeps it positive. The current-DAC routine (66332A `0x5C6D`, 663xB `0x5CD7`) programs the current-limit DAC from the setpoint magnitude. It moves the second, negative-current DAC away from its calibrated zero only for setpoints below a small model constant (1 to 10 mA). The relay sits after the regulator, and switching it never reprograms either DAC. In `REV` the regulator therefore behaves exactly as in `NORM`, mirrored at the terminals. Any sink limit is set by that unchanged regulator, not by the sign of `CURR`, so a signed `CURR` would carry no extra information.

*The paths interact*

- On both the 66332A A.02.03 and the 663xB A.02.04, an explicit `NORM` or `REV` selects manual mode. For example, after `OUTP:REL:POL REV`, `VOLT 5` leaves the relay in `REV` and `VOLT?` reports +5. `VOLT -5` is rejected. Select `AUTO` again to let the voltage sign control polarity.
- In AUTO, the Output menu stays on `AUTO`; `OUTP:REL:POL?` reports the programmed polarity as `AUTO_NORM` or `AUTO_REV`.
- For a short time while the relays switch, the setpoint already shows the new sign but measurements still use the old applied polarity.

*Model differences for scalar SCPI voltage and current readings*

- **66332A:** the polarity is recorded when the acquisition starts. If the polarity reverses during the sweep, the query returns error 603 instead of a reading.
- **663xB:** uses the applied polarity at the moment the query runs. No mixed-sweep detection.

*Without Option 760:* signs are as in the stock firmware, and `OUTP:REL:POL` returns −241.

### 2) Front-panel voltage limits

The front panel and SCPI share a voltage window. The panel clamps edits to this
window; immediate SCPI `VOLT` commands outside it are rejected.

Press **Shift-Voltage (OV)** and scroll past the stock protection items to **`VLIM:LO`** and **`VLIM:HI`**. Open an item to see its current value; enter a voltage and press **Enter** to change it. Setting a limit does **not** move the output. For example, set LO to `2.000` and HI to `5.000` to restrict subsequent front-panel `VOLT` changes to 2–5 V.

- **User interface:** The knob and editor arrows stop at the limits; keypad Enter applies the nearest allowed voltage. Trying to go past a user limit briefly lights `Prot` (nominally one second), with no beep, error or protection trip. Landing exactly on a limit does not flash. If a limit entry crosses the other limit, it stops at that limit and flashes too. If the setpoint is already outside the window, the first knob or arrow step snaps to the nearer endpoint. Arrows edit the displayed value; Enter applies it.
- **Range and undo:** Without Relay AUTO mode (see above) the defaults are `0..Vmax`; with it they are `−Vmax..+Vmax`. To remove one limit, set it back to its model endpoint. A full instrument `*RST` also clears both, along with its usual reset effects. With neither limit set, an out-of-model keypad entry still gives the stock `OUT OF RANGE`.
- **SCPI:** `VOLT:LIM:LOW 2` and `VOLT:LIM:HIGH 5` set the same 2–5 V window. `VOLT:LIM:LOW?` and `VOLT:LIM:HIGH?` return the effective bounds. `VOLT 6` now leaves the setpoint and polarity unchanged and queues `-221, Settings conflict`. A model-range violation still gives `-222, Data out of range` first. See [SCPI examples](SCPI.md#voltage-limits).
- **Presets:** `*SAV n` saves both limits in NVRAM (in a [separate extension record](CALIBRATION_EXPORT.md#optional-vlim-preset-storage) ). `*RCL n` restores them, including a saved inactive window. With a legacy or invalid record, recall checks the current limits instead. A mode mismatch or a recalled voltage outside the window clears the limits, not the voltage. Power-on `RCL0` restores slot 0; power-on `RST` clears the window.
- **Scope:** This is a programming aid, **not an output safety limit**. `VOLT:TRIG`, trigger application, COMP and explicit relay commands are not constrained. `OVP`, current limiting, calibration and protection indications are unchanged.

## How to program the ROM

The ROM is a 27C2048 in a PLCC-44 package, a one-time-programmable part, but you can also use a 27C4096. If you want to use a UV-erasable version, know that they can be hard to find. For that, either use old stock or go for 27C4096-class chips in a windowed ceramic J-lead package, often sold as CLCC-44, like the Hitachi HN27C4096ACC. A true leadless CLCC does not fit a PLCC socket; use a J-leaded part. Check the chip marking and the board before programming.

You can use any programmer that can program **PLCC44 JEDEC ROMs**. I used a XGecu T48 with the `PLC44 ADP_P44_EX-1` adapter. The regular PLCC adapter is not suited for that, as it is only for CPUs and non-JEDEC ROMS. Note that pin 1 of the ROM must align with pin 1 on the programmer's socket, this is NOT the pin 1 marker on the adapter's ZIF clamshell socket.

About the 4096: on PLCC-44, pin 43 is `PGM` on the 27C2048 but `A17` on the 27C4096. Duplicating the image makes the 4096 return the right data whatever level the board drives on that pin. That is what is done in the `*_4096.BIN` images.

## How to build the target binaries

If you want to build the images yourself, read this.

**You do not need a disassembly, decompiled C, TSV files, or Ghidra to build the target binaries.** But you can if you want to. See [Optional: Disassembly, regenerate the stock projects and analysis exports](#optional-disassembly-regenerate-the-stock-projects-and-analysis-exports)

Each builder verifies its own stock ROM, assembles the added functionality, and splices it into a copy. The two stock ROMs are not interchangeable.

Start at the workspace root with Python 3.10+ and GNU binutils 2.43.1 built for `tic4x-coff` (see [toolchain setup](#toolchain-setup)). For each model you need the stock image, its `patch/build_*.py` and `patch/signed_voltage.s`, and all the shared includes in [common/](common/). These sources contain the **added patch**, not a disassembly of the stock ROM.

```sh
# Use the supplied macOS arm64 tools, or substitute your own install prefix.
export TIC4X_PREFIX="$PWD/66332A/tools/tic4x-coff-binutils-2.43.1/bin/tic4x-coff-"
python3 663xB/patch/build_a0204.py      # 663xB-A.01.04.BIN -> 663xB-A.02.04.BIN
python3 66332A/patch/build_a0203.py    # 66332A-A.01.03.BIN -> 66332A-A.02.03.BIN
```

Each builder writes two images:

| Image | Target chip | Contents |
|---|---|---|
| `663xB-A.02.04.BIN`, `66332A-A.02.03.BIN` | 27C2048 (128K×16) | The patched 256 KB image. |
| `663xB-A.02.04_4096.BIN`, `66332A-A.02.03_4096.BIN` | 27C4096 (256K×16) | The same image twice (512 KB), so both halves hold the firmware. |

### Directory map

For a minimum build, use the inputs above and a working `tic4x-coff` binutils toolchain. The target `A.02` images are produced by the builders. The disassembly and analysis exports are optional.

### Minimum inputs and other supplied files

| Path relative to the workspace root | Contents and origin |
|---|---|
| `663xB/663xB-A.01.04.BIN`; `66332A/66332A-A.01.03.BIN` | Matching stock ROMs, required to build the corresponding `663xB-A.02.04.BIN` and `66332A-A.02.03.BIN` targets. `663xB` here refers to the 6632B, 6633B and 6634B family. |
| `663xB/patch/build_a0204.py`, `663xB/patch/signed_voltage.s`; `66332A/patch/build_a0203.py`, `66332A/patch/signed_voltage.s` | Model-specific patch builders and source, required to build the targets. |
| `common/*.inc` | Shared panel and relay logic, SCPI limit handlers and tables, and VLIM preset storage. |
| `66332A/tools/tic4x-coff-binutils*/` | Shared host toolchain: `bin/` contains the target-prefixed executables; `lib/`, `share/` and `tic4x-coff/` are installed support files. Built from GNU sources, not from firmware. A working equivalent toolchain may be used instead. |
| `663xB/ghidra/scripts/`, `66332A/ghidra/scripts/` | Supplied, model-specific Java analysis scripts, needed only to regenerate the disassembly. Use the `663xB` scripts for the B family and the `66332` scripts for the A. |
| `66332A/ghidra/TMS320C3x/` | Shared Ghidra processor extension, needed only to regenerate the disassembly and not extracted from either ROM. `data/languages/` holds the SLEIGH source and language/compiler specifications; `.sla` is compiled and `.sla.lock` is not a source input. Use this adapted module for **both** models. |
| `66332A/tools/helpers/` | Optional authored tools: `rom.py` for interactive ROM inspection and `Disasm760.java` for inspecting selected ranges in Ghidra. Neither is required by the builds or exports. |


### Generated directories and contents after disassembly (see below)

| Path relative to the workspace root | Contents and origin |
|---|---|
| `663xB/HP663xB.gpr` + `HP663xB.rep/`; `66332A/HP66332A.gpr` + `HP66332A.rep/` | Ghidra project marker and sibling database for the **stock** image. Ghidra creates and manages `idata/`, `user/` and `versioned/` inside each `.rep/`; keep the marker and database together. |
| `663xB/analysis/`, `66332A/analysis/` | Machine-generated exports per stock ROM |

### Toolchain setup

Skip this step if you have working `tic4x-coff-{as,ld,objcopy,nm,objdump}`. To recreate the toolchain directory on another host, start at the workspace root with a native C/C++ build toolchain, GNU make, zlib development files and the [GNU binutils 2.43.1 source archive](https://ftp.gnu.org/gnu/binutils/binutils-2.43.1.tar.xz). With the archive downloaded, run:

```sh
prefix="$PWD/66332A/tools/tic4x-coff-binutils-2.43.1"   # or another install directory
src=$(mktemp -d)
tar -xf /path/to/binutils-2.43.1.tar.xz -C "$src"
(
  set -e
  mkdir "$src/build"
  cd "$src/build"
  ../binutils-2.43.1/configure --target=tic4x-coff --prefix="$prefix" \
    --disable-nls --disable-werror --disable-gdb --disable-gdbserver \
    --disable-gprofng --disable-sim --with-system-zlib --without-zstd
  make MAKEINFO=true
  make MAKEINFO=true install
)
export TIC4X_PREFIX="$prefix/bin/tic4x-coff-"
```

## Optional: Disassembly, regenerate the stock projects and analysis exports

Only this step produces disassembly and pseudocode. It needs the stock ROMs, the two sets of Java scripts, the shared processor extension, Ghidra **12.2** and a compatible JDK (the macOS setup used JDK 25). It does not need the patch tools, previous projects, or any files from `analysis/`.

Run the following blocks in the same shell from the workspace root. Choose a **new, private output directory under your home directory**, outside the publication tree. Keeping the isolated settings under `$HOME` matters: Ghidra uses a different settings subdirectory under a system temporary directory and would not find the extension at the path below.

```sh
work=$(mktemp -d "$HOME/663xx-stock.XXXXXXXX")
printf 'Private analysis output: %s\n' "$work"
mkdir "$work/663xB" "$work/66332A"
export XDG_CONFIG_HOME="$work/config"    # separate Ghidra user settings for this shell
ext="$XDG_CONFIG_HOME/ghidra/ghidra_12.2_PUBLIC/Extensions"
mkdir -p "$ext"
cp -R 66332A/ghidra/TMS320C3x "$ext/"

# Homebrew example; elsewhere use <Ghidra 12.2 install>/support/analyzeHeadless.
headless=/opt/homebrew/opt/ghidra/libexec/support/analyzeHeadless
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
```

Import each file as a raw little-endian TMS320C3x image at word address zero. Do not byte-swap it: one DSP address unit is four file bytes. `-noanalysis` suppresses generic auto-analysis; the model-specific scripts reconstruct initialized RAM, relocate code to its execution address and identify functions. Run `Export` before `Finish`: `Finish` consumes the newly written function index.

```sh
"$headless" "$work/663xB" HP663xB -import "$PWD/663xB/663xB-A.01.04.BIN" \
  -loader BinaryLoader -processor TMS320C3x:LE:32:default -noanalysis \
  -scriptPath "$PWD/663xB/ghidra/scripts" \
  -postScript Analyze663xB.java \
  -postScript Export663xB.java "$work/663xB/analysis" \
  -postScript Finish663xB.java "$work/663xB/analysis"

"$headless" "$work/66332A" HP66332A -import "$PWD/66332A/66332A-A.01.03.BIN" \
  -loader BinaryLoader -processor TMS320C3x:LE:32:default -noanalysis \
  -scriptPath "$PWD/66332A/ghidra/scripts" \
  -postScript Analyze66332.java -postScript Check66332.java \
  -postScript Export66332.java "$work/66332A/analysis" \
  -postScript Finish66332.java "$work/66332A/analysis"
```

Each model directory under `$work` should now contain the `.gpr`/`.rep` pair and these six files in `analysis/`. The documentation links into `66332A/analysis/` and `663xB/analysis/`; to make those links resolve, regenerate into the model directories themselves (git-ignored) as described in [66332A/analysis/README.md](66332A/analysis/README.md#reproducing-on-a-mac) and [663xB/analysis/README.md](663xB/analysis/README.md#inspect-the-stock-firmware).

| Generated files | What to expect |
|---|---|
| `firmware.asm`, `firmware.pseudo.c`, `fallback.pcode` | Stock word-addressed listing (including raw ROM words), Ghidra pseudocode, and intermediate code for functions the C decompiler missed. None is build input. |
| `functions.tsv` | Function word address, ROM byte offset, name and decompiler status: 1,042 functions for B; 1,044 for A. Decompilation is time-limited, so status and fallback coverage can vary. |
| `strings.tsv` | Printable string candidates and their locations: 582 for B; 394 for A. |
| `diagnostics.tsv` | Diagnostic codes, record and string addresses, and message text: 82 entries per model. All counts exclude the header. |

# NVRAM dump tool for these PSUs

`getnvram.py` exports the five stock NVRAM sections as Markdown or binary.
Use `--vlim` only with a build that supports [VLIM preset storage](CALIBRATION_EXPORT.md#optional-vlim-preset-storage).
It appends the 64 extension words without the unused gap. Earlier A.02 builds
have the same revision strings but reject those reads.

Usage:
```text
usage: getnvram.py [-h] [-g GATEWAY_ADDRESS] [--bin] [--vlim]
                   [gpib_address] [calibration_passcode]

Export the instrument's calibration data and other NVRAM contents.

positional arguments:
  gpib_address          GPIB address of the instrument. Default: 1
  calibration_passcode  numeric calibration passcode. Default: 0

options:
  -h, --help            show this help message and exit
  -g, --gateway-address GATEWAY_ADDRESS
                        IP address of the VXI-11.2 GPIB gateway. Default: 192.168.7.207
  --bin                 output the NVRAM data in binary format. Default: False
  --vlim                append 64 VLIM words; only for A.02.03/04 builds with
                        preset limit storage
```

Example outputs are given in the `nvram_*.bin` and `nvram_*.md` files.

The exporter accepts the stock and extended ROMs for each supported model:
01.03/02.03 for the 66332A, and 01.04/02.04 for the 6631B through 6634B.
The Markdown dump reports the raw value of every CONFIG bit. For the extended
02.03/02.04 revisions it labels bit 30 of the packed state flags as the
`OUTP:REL:POL AUTO` preference (see [Relay polarity mode](#relay-polarity-mode-outprelpol-normrevauto)).
CONFIG bits 10–31 remain `unsure`. See the
[CONFIG word audit](CALIBRATION_EXPORT.md#relay-mode-investigation-stock-config-word-audit).

# Documentation

The following documents can be of use:

- [ROM_PATCHING](ROM_PATCHING.md): how to do the ROM patching.
- [OUTPUT_HANDLING](OUTPUT_HANDLING.md): how the output is handled by the stock firmware
- [STOCK_ROM_DIFFERENCES](STOCK_ROM_DIFFERENCES.md): about the differences between the 2 source ROM images
- [SCPI](SCPI.md): more details about the handling of some of the SCPI commands.
- [VARIOUS](VARIOUS.md): various other investigations
