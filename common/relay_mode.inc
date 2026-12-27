; Shared C32 code: relay polarity mode (OUTP:REL:POL NORM|REV|AUTO).
; The enclosing model source supplies the stock addresses.
;
; AUTO_BIT is the bit of the live output state word @OUTSTATE (word 15 of the
; 16-word state record) that holds the AUTO preference, next to the stock
; polarity bit 23. It is the only place the bit number is defined in firmware;
; every access below derives its mask by shifting. No stock code reads or
; writes bits 30/31: *SAV, *RCL, *RST and power-on (OUTP:PON:STAT) copy the
; bit with the record, so AUTO follows the same rules as NORM/REV. The
; emulators read the value from this line; getnvram.py RELAY_AUTO_BIT must
; match it (checked by test_getcal.py).
        .set    AUTO_BIT, 30

; R0 = stored AUTO preference (0/1), flags set from R0. Clobbers R0 only.
sv_pref:
        ldi     @OUTSTATE,r0
        lsh     -AUTO_BIT,r0
        and     1,r0
        rets

; R0 != 0 only when AUTO is selected and Relay Option 760 is fitted.
; Clobbers R0 plus whatever OPT760_PRESENT clobbers.
sv_auto:
        call    sv_pref
        beq     au_ret
        call    OPT760_PRESENT
        cmpi    0,r0
au_ret:
        rets

; int sv_pol_set(Param *p)       SCPI OUTP:REL:POL, p[1] = 0 NORM, 1 REV, 2 AUTO
sv_pol_set:
        ldi     sp,ar0
        ldi     *-ar0(1),ar0
        ldi     *+ar0(1),r0
        push    r0
        call    sv_pol_apply
        subi    1,sp
        rets

; int sv_pol_apply(int sel)      0 NORM, 1 REV, 2 AUTO
;   Front-panel RELAY polarity setter (index = sel) and, with sel 0/1, the COMP
;   POL command. NORM/REV select manual mode, then call the stock polarity
;   setter. AUTO keeps the programmed polarity and does not post the sequencer.
sv_pol_apply:
        push    ar3
        ldi     sp,ar3
        call    OPT760_PRESENT
        cmpi    0,r0
        bne     pa_present
        ldi     -0x23,r0                ; stock "Hardware missing"
        b       pa_ret
pa_present:
        ldi     0,r0
        ldi     *-ar3(2),r1
        cmpi    2,r1
        ldieq   1,r0
        push    r0
        call    sv_set_mode
        subi    1,sp
        ldi     *-ar3(2),r0
        cmpi    2,r0
        beq     pa_ok
        push    r0
        call    POL_SET
        subi    1,sp
        b       pa_ret
pa_ok:
        ldi     0,r0
pa_ret:
        pop     ar3
        rets

; int sv_pol_q(Param *p, int *out)    SCPI OUTP:REL:POL?
;   *out = programmed polarity (bit 23) + 2 * AUTO preference, formatted by
;   pol_qdesc as NORM, REV, AUTO_NORM or AUTO_REV.
sv_pol_q:
        push    ar3
        ldi     sp,ar3
        call    OPT760_PRESENT
        cmpi    0,r0
        bne     pq_present
        ldi     -0x23,r0
        b       pq_ret
pq_present:
        call    sv_pref
        lsh     1,r0
        ldi     @OUTSTATE,r1
        lsh     -23,r1
        and     1,r1
        or      r1,r0
        ldi     *-ar3(3),ar0
        sti     r0,*ar0
        ldi     0,r0
pq_ret:
        pop     ar3
        rets

; int sv_pol_mget(int *out)      front-panel RELAY polarity item: choice index
sv_pol_mget:
        call    sv_pref
        ldi     @OUTSTATE,r1
        lsh     -23,r1
        and     1,r1
        cmpi    0,r0
        ldine   2,r1
        ldi     sp,ar0
        ldi     *-ar0(1),ar0
        sti     r1,*ar0
        ldi     r1,r0
        rets

; int sv_set_mode(int auto)      select the mode; caller checked the option.
;   Unchanged: no side effects. Otherwise update AUTO_BIT in the live state
;   (RAM only, like the stock polarity setter) under the interrupt mask, when
;   leaving AUTO turn signed trigger metadata back into stock magnitudes, and
;   clear both panel voltage limits.
sv_set_mode:
        push    ar3
        ldi     sp,ar3
        push    r4
        ldi     *-ar3(2),r4
        call    sv_pref
        cmpi    r4,r0
        beq     sm_done
        call    IRQ_ENTER
        push    r0
        ldi     1,r1
        lsh     AUTO_BIT,r1
        ldi     @OUTSTATE,r0
        andn    r1,r0
        cmpi    0,r4
        beq     sm_manual
        or      r1,r0
        sti     r0,@OUTSTATE
        b       sm_leave
sm_manual:
        sti     r0,@OUTSTATE
        ldi     @VTRIG_PEND,r1
        tstb    4,r1
        beq     sm_idle
        ldi     1,r1                    ; stock pending magnitude
        sti     r1,@VTRIG_PEND
sm_idle:
        ldf     @VTRIG,r0               ; drop a recalled opposite-sign marker
        absf    r0,r0
        stf     r0,@VTRIG
sm_leave:
        call    IRQ_LEAVE
        subi    1,sp
        call    vl_clear
sm_done:
        ldi     0,r0
        pop     r4
        pop     ar3
        rets
