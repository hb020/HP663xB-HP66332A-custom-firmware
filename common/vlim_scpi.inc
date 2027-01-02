; Guard only immediate SCPI VOLT, not the common panel/trigger programmers.
sv_volt_set:
        call    sv_auto
        ldi     @ACTIVE,r1
        beq     vs_program
        ldi     r0,r1
        push    r1
        call    vl_check_request
        pop     r1
        cmpi    0,r0
        bne     vs_return
        ldi     r1,r0
vs_program:
        cmpi    0,r0
        bne     vs_present
        br      ORIG_VOLT_SET
vs_present:
        ldi     sp,ar2
        ldi     *-ar2(1),ar2
        call    sv_pval
        pushf   r0
        call    sv_apply
        subi    1,sp
vs_return:
        rets

; Caller saved the signed-mode flag above its return address. Use the stock
; validator before checking only active sides (preserves endpoint tolerance).
vl_check_request:
        ldi     sp,ar0
        ldi     *-ar0(3),ar2
        pushf   r6
        cmpi    0,r0
        beq     vc_unsigned
        call    sv_pval
        ldf     r0,r6
        absf    r6,r0
        b       vc_range
vc_unsigned:
        call    sv_pval
        ldi     *ar2,r1
        cmpi    2,r1
        bne     vc_number
        ldi     *+ar2(1),r1
        ldfeq   @VMIN0,r0
vc_number:
        ldf     r0,r6
vc_range:
        ldf     @VMAX,r1
        pushf   r1
        pushf   r0
        ldf     @VMIN0,r1
        pushf   r1
        call    RANGE_CHECK
        subi    3,sp
        cmpi    0,r0
        bne     vc_done
        ldi     sp,ar0
        ldi     *-ar0(2),r0
        call    vl_mode_bounds
        ldi     @ACTIVE,r1
        tstb    1,r1
        beq     vc_high
        cmpf    r2,r6
        blt     vc_conflict
vc_high:
        ldi     0,r0
        tstb    2,r1
        beq     vc_done
        cmpf    r3,r6
        ble     vc_done
vc_conflict:
        ldi     -0x2400,r0             ; native event triple at error base + 3*0x2400
vc_done:
        popf    r6
        rets

vl_scpi_lo:
        ldi     1,ar2
        b       vl_scpi_set
vl_scpi_hi:
        ldi     2,ar2
vl_scpi_set:
        push    ar2
        call    sv_auto
        call    vl_mode_bounds
        pop     ar2
        ldi     sp,ar0
        ldi     *-ar0(1),ar0
        ldf     *+ar0(1),r0
        cmpi    1,ar2
        ldfeq   r1,r2
        ldfne   @VMAX,r3
        cmpf    r2,r0
        ldflt   r2,r0
        cmpf    r3,r0
        ldfgt   r3,r0
        b       vl_save_bound

vl_scpi_lo_q:
        call    sv_auto
        call    vl_mode_bounds
        ldf     r2,r0
        b       vl_scpi_out
vl_scpi_hi_q:
        call    sv_auto
        call    vl_mode_bounds
        ldf     r3,r0
vl_scpi_out:
        ldi     sp,ar0
        ldi     *-ar0(2),ar0
        stf     r0,*ar0
        ldi     0,r0
        rets

; The stock SYST:ERR? message list has no -221 entry.
vl_error_text:
        ldi     sp,ar0
        ldi     *-ar0(1),r0
        cmpi    -221,r0
        beq     vl_conflict_text
        br      ERROR_TEXT
vl_conflict_text:
        ldi     0,r0
        or      #vl_message,r0
        rets
