# What influences `*OPT?`

Two service paths can write logical NVRAM word **22 decimal (`0x16`)**, the value reported by `*OPT?`:

- **`DIAG:EEPR`** can write that word directly in calibration mode. The firmware updates the RAM copy, writes the EEPROM word, and recomputes the RDO checksum at word `0x14`. See the `66332A write path` and `663xB write path`.
- **`EEINIT` and `ROMUPD`** load the selected model’s RDO defaults and write the whole NVRAM image back, including word 22. They are not targeted option setters and can overwrite other settings. See the `service-path trace`.

`*OPT?` itself only reads the RAM copy; there is no `*OPT` setter. On the normal startup path, an RDO checksum failure can replace the option **in RAM** with the profile default, but that fallback does not write word 22 back to EEPROM. This is from static ROM tracing, not a hardware write test.

# What influences the `QA` info from the hidden menu (0+9)

That is a fixed string copied from the ROM. It is not related to calibration or any run time info. It is a separate identifier from the `ROM:` firmware revision and from the `ROM?` reply in the compatibility language.

It therefore likely means that it is a QA tag for the ROM. The string is unchanged between the stock firmware and the new firmware.

# Why is the switch from CV to CC so slow?

The switch from CV to CC can take multiple seconds, and may allow significant overcurrent. When an overcurrent is more pronounced, the switch to CC is faster than when the overcurrent is small. 

The cause is not in the firmware: CC reporting lags by at most about 20 ms, plus the protection delay defined by `OUTP:PROT:DEL`.

The cause is in the analog part (board A1): in CV mode, the CC error amplifier sits saturated at its rail, because the current is below the limit. When the load exceeds the limit, the only thing driving it out of saturation is the small error `Imon_H − CC_Prog`, acting on the loop's compensation capacitor. The recovery time is then roughly proportional to C·ΔV divided by the overcurrent. A small overcurrent gives a very slow recovery. This can be measured on A1: probe the CC amplifier output and the voltage across D325 (the CC gating diode) during the step.

# Are there any undocumented SCPI commands?

Yes, see [SCPI](SCPI.md)

# Are there any hidden front keyboard menus other than the service menu `0` + `9`?

No.

# Is there room for more data to be stored in the NVRAM?

Yes, some A2 board images show that the EEPROM is a 93C86 (16 kbit). The pysical size and the program's needs will also allow a 93C76 (8 kbit). So to be on the safe side, I use the limitations of the smaller one. If the chip is a 93C76, the free space in the EEPROM is:

- 66332A: 500 bytes
- 663xB: 496 bytes

With the 93C86, there is 1KiB more free space.

# Is there room for more extensions in the ROM?

Yes, this is the free ROM space available:

- 66332A: about 41KiB
- 6633xB: about 26KiB

