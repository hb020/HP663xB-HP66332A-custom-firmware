; Shared C32 menu and keyword tables for the 66332A and 663xB patches.
; Keep the stock Protect entries and append VLIM:LO and VLIM:HI, linking
; each editor to its getter and setter in panel_limits.inc.
;
; The relay tables add AUTO to the stock NORM/REV choices used by the panel
; and SCPI, and supply the AUTO_NORM and AUTO_REV replies for OUTP:REL:POL?.
vl_menu:
        .word   PROT_LEV, PROT_STAT, vl_lo_desc, vl_hi_desc, 0
vl_lo_desc:
        .word   0x153, vl_lo_obj, vl_lo_label, VOLT_FMT
vl_hi_desc:
        .word   0x153, vl_hi_obj, vl_hi_label, VOLT_FMT
vl_lo_obj:
        .word   vl_get_lo, vl_set_lo, 0x880000+ITEM_MIN, 0x880000+VMAX, 0x880001+VMIN0
vl_hi_obj:
        .word   vl_get_hi, vl_set_hi, 0x880000+ITEM_MIN, 0x880000+VMAX, 0x880001+VMIN0
vl_lo_label:
        .word   86,76,73,77,58,76,79,0
vl_hi_label:
        .word   86,76,73,77,58,72,73,0
; OUTP:REL:POL choices (SCPI parser and front-panel RELAY item share them):
; {keyword list, value list, panel text list}. Keywords are
; "short\0long-suffix\0". The panel counts choices from the keyword list but
; shows text[index], so all three lists need the AUTO entry.
pol_sstr:
        .word   STR_NORM, STR_REV, pol_auto, 0
pol_vals:
        .word   0, 1, 2
pol_disp:
        .word   DISP_NORM, DISP_REV, pol_auto, 0
; OUTP:REL:POL? response table, indexed by sv_pol_q's value (no value list).
pol_qdesc:
        .word   pol_qstr, 0
pol_qstr:
        .word   STR_NORM, STR_REV, pol_auto_norm, pol_auto_rev, 0
pol_auto:
        .word   65,85,84,79,0,0
pol_auto_norm:
        .word   65,85,84,79,95,78,79,82,77,0,0
pol_auto_rev:
        .word   65,85,84,79,95,82,69,86,0,0
