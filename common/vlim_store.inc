; AR4 points to the exact stock slot, including any saved trigger sign.
; Keep the limits from the same interrupt-masked snapshot as the slot.
sr_done:
        pop     r0
        ldi     @USER_HI,r1
        push    r1
        ldi     @USER_LO,r1
        push    r1
        ldi     @LIM_MODE,r1
        push    r1
        ldi     @ACTIVE,r1
        push    r1
        push    r0
        call    IRQ_LEAVE
        subi    1,sp
        call    vl_store
        subi    4,sp
        ldi     4,r0                    ; displaced lock number
        br      SAVE_UNLOCK

; Stock lock/write/checksum sequence ends in a patched RETS before unlock.
; R4 still holds the slot's logical address on return.
vl_store:
        call    SAVE_WRITE
        push    ar3
        ldi     sp,ar3
        addi    16,sp
        ldi     0x564c,r0
        lsh     16,r0
        or      1,r0
        sti     r0,*+ar3(2)
        call    vl_binding
        sti     r0,*+ar3(3)
        ldi     *-ar3(2),r0
        sti     r0,*+ar3(4)
        ldi     *-ar3(3),r0
        sti     r0,*+ar3(5)
        ldi     *-ar3(4),r0
        sti     r0,*+ar3(6)
        ldi     *-ar3(5),r0
        sti     r0,*+ar3(7)
        ldi     ar3,ar0
        addi    8,ar0
        ldi     9,r1
        ldi     0,r0
vl_zero:
        sti     r0,*ar0++(1)
        subi    1,r1
        bne     vl_zero
        ldi     ar3,ar0
        addi    2,ar0
        ldi     15,r1
        call    vl_sum
        not     r0,r0
        sti     r0,*+ar3(1)
        ldi     16,r0
        push    r0
        ldi     ar3,r0
        addi    1,r0
        push    r0
        ldi     r4,r0
        subi    SLOT_BASE,r0
        addi    0xc0,r0
        push    r0
        call    EE_WRITE
        subi    3,sp
        subi    16,sp
        pop     ar3
        rets

vl_binding:
        ldi     ar4,ar0
        ldi     16,r1
vl_sum:
        ldi     0,r0
vl_sum_next:
        addi    *ar0++(1),r0
        subi    1,r1
        bne     vl_sum_next
        rets

; RCL0 and explicit recalls both reach this hook. Never interpret the
; separate RST payload or an arbitrary restore buffer as a numbered slot.
vl_load:
        ldi     ar4,r0
        subi    @NV_MIRROR,r0
        subi    SLOT_BASE,r0
        cmpi    0x40,r0
        bhs     vl_skip
        tstb    15,r0
        bne     vl_skip
        push    ar3
        ldi     sp,ar3
        addi    16,sp
        addi    0xc0,r0
        ldi     r0,r1
        push    r1
        ldi     0,r0
        push    r0
        ldi     4,r0
        push    r0
        call    EE_LOCK
        subi    2,sp
        pop     r1
        ldi     16,r0
        push    r0
        ldi     ar3,r0
        addi    1,r0
        push    r0
        push    r1
        call    EE_READ
        subi    3,sp
        ldi     4,r0
        push    r0
        call    EE_UNLOCK
        subi    1,sp
        ldi     0x564c,r0
        lsh     16,r0
        or      1,r0
        cmpi    *+ar3(2),r0
        bne     vl_absent
        ldi     ar3,ar0
        addi    1,ar0
        ldi     16,r1
        call    vl_sum
        cmpi    -1,r0
        bne     vl_absent
        call    vl_binding
        cmpi    *+ar3(3),r0
        bne     vl_absent
        ldi     *+ar3(4),r1
        cmpi    4,r1
        bhs     vl_absent
        ldi     *+ar3(5),r2
        cmpi    2,r2
        bhs     vl_absent
        sti     r2,@LIM_MODE
        ldi     *+ar3(6),r0
        sti     r0,@USER_LO
        ldi     *+ar3(7),r0
        sti     r0,@USER_HI
        sti     r1,@ACTIVE
vl_absent:
        subi    16,sp
        pop     ar3
vl_skip:
        rets

; DIAG:EEPR and DIAG:EEPR? share a validator. Replace only the query's
; call, retaining the stock diagnostic-enable check and both error codes.
vl_diag_read:
        ldi     sp,ar0
        ldi     *-ar0(1),r0
        cmpi    0x100,r0
        blo     vl_diag_gate
        ldi     -31,r0
        rets
vl_diag_gate:
        call    DIAG_ENABLED
        cmpi    0,r0
        ldine   0,r0
        ldieq   0x47,r0
        rets
