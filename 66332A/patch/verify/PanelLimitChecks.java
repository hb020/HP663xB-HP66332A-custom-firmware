import ghidra.app.script.GhidraScript;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleToLongFunction;

abstract class PanelLimitChecks extends GhidraScript {
    protected abstract long rd(long word);
    protected abstract void wr(long word, long value);
    // option 0: Relay Option 760 absent; 1: present, AUTO; 2: present, manual (stock unsigned)
    protected abstract void reset(int option);
    protected abstract long sym(String symbol);
    protected abstract long invoke(long entry, long... args) throws Exception;
    protected abstract void check(String name, boolean ok, String detail);
    protected final List<String> log = new ArrayList<>();
    protected long autoMask;                // 1 << AUTO_BIT (state word 15), read from relay_mode.inc
    private final long[] eeprom = new long[256];
    protected static final long RESPONSE = 0xffe0;
    private final StringBuilder response = new StringBuilder();

    protected void captureResponse(long sp) {
        long buffer = rd(sp - 2), length = rd(sp - 3);
        if (length > 40) throw new IllegalStateException("invalid response length " + length);
        for (int i = 0; i < length; i++) response.append((char) rd(buffer + i));
    }

    private long responsePort() {
        long port = 0x8d0020;
        wr(port + 1, port + 8);
        wr(port + 14, RESPONSE);
        response.setLength(0);
        return port;
    }

    protected void transfer(boolean write, long sp) {
        int address = Math.toIntExact(rd(sp - 1)), count = Math.toIntExact(rd(sp - 3));
        long buffer = rd(sp - 2);
        for (int i = 0; i < count; i++) {
            if (write) eeprom[address + i] = rd(buffer + i);
            else wr(buffer + i, eeprom[address + i]);
        }
    }

    private long lookup(boolean a, long group, String keyword) throws Exception {
        long token = 0x8d0020;
        wr(token, keyword.length());
        for (int i = 0; i < keyword.length(); i++) wr(token + 1 + i, keyword.charAt(i));
        long descriptor = invoke(a ? 0x8b23 : 0x8b5b, group, token);
        if (descriptor == 0) throw new IllegalStateException("missing SCPI keyword " + keyword);
        return descriptor;
    }

    private long set(long descriptor, long value) throws Exception {
        wr(0x8d0000, 1);
        wr(0x8d0001, value);
        return invoke(rd(descriptor + 2), 0x8d0000);
    }

    // Start with the lexer's decimal token for 5 V. Follow the argument list
    // through the stock type selector and converter before calling the setter.
    private long setFive(boolean a, long descriptor) throws Exception {
        long args = 0x8d0000, cursor = args + 4, offset = args + 5, ctx = args + 6, token = args + 12;
        wr(cursor, rd(descriptor + 3));
        wr(offset, 0);
        wr(ctx + 3, args);
        long rc = invoke(a ? 0x8618 : 0x8650, cursor, 0, ctx, offset);
        if (rc != 0) return rc;
        long number = rd(rd(cursor) + 1);
        for (int i = 0; i <= 0x20; i++) wr(token + i, 0);
        wr(token + 1, 5);
        wr(token + 0x11, -15);
        rc = invoke(rd(number + 4), token, ctx, args + rd(offset), rd(number + 2));
        if (rc != 0) return rc;
        return invoke(rd(descriptor + 2), args);
    }

    private long query(long descriptor) throws Exception {
        wr(0x8d0010, 0xdeadbeefL);
        long rc = invoke(rd(descriptor + 5), 0, 0x8d0010);
        if (rc != 0) throw new IllegalStateException("query failed: " + rc);
        return rd(0x8d0010);
    }

    // Supply the RAM context normally created at startup, then run the
    // actual dispatcher event mapper, queue insertion, and SYST:ERR? handler.
    private void errorQueue(boolean a, long rc, int code, String message) throws Exception {
        long context = 0x8d0020, queue = 0x8d0030, out = 0x8d0010;
        wr(a ? 0x881bba : 0x881bf3, context);
        wr(context + 2, queue);
        wr(queue, 0);
        wr(queue + 1, 0);
        wr(queue + 2, context);
        wr(queue + 3, 5);
        invoke(a ? 0x8847 : 0x887f, context, rc);
        invoke(a ? 0x6fb5 : 0x7026, 0, out);
        StringBuilder text = new StringBuilder();
        for (long p = rd(out + 2); text.length() < 40 && rd(p) != 0; p++) text.append((char) rd(p));
        check("SYST:ERR? " + code, (int) rd(out) == code && text.toString().equals(message)
            && rd(queue) == 1 && rd(queue + 1) == 1, (int) rd(out) + " " + text);
    }

    private void scpiLimits(boolean a, DoubleToLongFunction encode) throws Exception {
        long vset = a ? 0x881ad7 : 0x881b10, pending = a ? 0x881ca1 : 0x881cda;
        long two = encode.applyAsLong(2), five = encode.applyAsLong(5), six = encode.applyAsLong(6);
        long neg = encode.applyAsLong(-2), zero = encode.applyAsLong(0);
        for (int option : new int[]{0, 1, 2}) {
            reset(option);
            String tag = "SCPI VLIM option=" + option + ": ";
            long group = rd(a ? 0x1dcd : 0x1dc1);
            long lim = lookup(a, group, "LIM");
            long low = lookup(a, rd(lim + 1), "LOW"), high = lookup(a, rd(lim + 1), "HIGH");
            long lev = lookup(a, group, "LEVEL");
            long imm = lookup(a, rd(lev + 1), "IMM");
            long volt = lookup(a, rd(imm + 1), "AMPL");
            long min = option == 1 ? 0x04dc3333 : zero;
            check(tag + "long header and numeric VOLT? response descriptor",
                lookup(a, group, "LIMIT") == lim && rd(low + 8) == rd(volt + 8)
                && rd(high + 8) == rd(volt + 8) && rd(low + 9) == 2 && rd(high + 9) == 2, "");
            check(tag + "default bounds", query(low) == min && query(high) == 0x0423cccd, "");
            long initial = rd(vset), polarity = rd(vset + 15);
            check(tag + "parse 5 V and query one side", setFive(a, high) == 0 && query(high) == five
                && query(low) == min && rd(0x8832f8) == 2, "");
            query(high);
            invoke(rd(rd(high + 8)), responsePort(), 0x8d0010);
            check(tag + "numeric query formatted by stock VOLT formatter",
                Double.parseDouble(response.toString()) == 5.0, response.toString());
            check(tag + "one-sided conflict", set(volt, six) == 0xffffdc00L, "");
            check(tag + "crossed bounds clamp without moving output", set(low, six) == 0
                && query(low) == five && rd(vset) == initial && rd(vset + 15) == polarity
                && rd(0x8832fd) == 0, "");
            set(low, option == 1 ? neg : two);
            check(tag + "inclusive endpoints", set(volt, five) == 0 && rd(vset) == five
                && set(volt, query(low)) == 0 && rd(vset) == two, "");
            long trig = a ? 0x1d8d : 0x1d81;
            check(tag + "trigger bypasses window", set(trig, six) == 0 && rd(vset + 1) == six, "");
            long staged = rd(pending), state = rd(vset + 15);
            long rc = set(volt, six);
            check(tag + "conflict preserves programmed and staged state without output events", rc == 0xffffdc00L
                && rd(vset) == two && rd(vset + 15) == state && rd(pending) == staged
                && rd(vset + 1) == six && log.stream().noneMatch(e -> e.startsWith("post_")), log.toString());
            errorQueue(a, rc, -221, "Settings conflict");
            rc = set(volt, encode.applyAsLong(30));
            errorQueue(a, rc, -222, "Data out of range");
            check(tag + "lower bound conflict", set(volt, option == 1 ? encode.applyAsLong(-3) : zero)
                == 0xffffdc00L, "");
            wr(0x8d0001, six);
            invoke(a ? 0xb62 : 0xb6e, 0x8d0000);
            check(tag + "COMP VSET bypasses window", rd(vset) == six, "");
            for (int keyword : new int[]{0, 1}) {
                wr(0x8d0000, 2);
                wr(0x8d0001, keyword);
                check(tag + "MIN/MAX conflict " + keyword,
                    invoke(rd(volt + 2), 0x8d0000) == 0xffffdc00L, "");
            }

            set(high, 0x0423cccd);
            check(tag + "inactive upper bound preserves model tolerance",
                rd(0x8832f8) == 1 && set(volt, encode.applyAsLong(20.4751)) == 0, "");
            set(low, min);
            check(tag + "endpoint clears window", rd(0x8832f8) == 0 && set(volt, six) == 0, "");
        }
    }

    private void presetLimits(boolean a, DoubleToLongFunction encode) throws Exception {
        long save = a ? 0x6191 : 0x61fe, recall = a ? 0x6144 : 0x61b1;
        long mirror = rd(a ? 0x881ae7 : 0x881b20), base = a ? 0x43 : 0x44;
        long vset = a ? 0x881ad7 : 0x881b10, menu = rd(a ? 0x3400 : 0x339e);
        long two = encode.applyAsLong(2), five = encode.applyAsLong(5), neg = encode.applyAsLong(-2);
        long panelLo = rd(rd(menu + 2) + 1), panelHi = rd(rd(menu + 3) + 1);
        long low = sym("vl_low_desc"), high = sym("vl_high_desc");
        long active = 0x8832f8, scratch = 0x8d0000;
        java.util.Arrays.fill(eeprom, 0xffffffffL);
        for (int slot = 0; slot < 4; slot++) {
            reset(1);
            int ext = 0xc0 + 16 * slot;
            long record = mirror + base + slot * 16;
            String tag = "VLIM preset " + slot + ": ";
            wr(vset, two);
            if (slot % 2 == 0) {
                set(low, neg);
                set(high, five);
            } else {
                invoke(rd(panelLo + 1), neg);
                invoke(rd(panelHi + 1), five);
            }
            invoke(save, slot);
            long sum = 0, binding = 0;
            boolean match = true;
            for (int i = 0; i < 16; i++) {
                sum += eeprom[ext + i];
                binding += rd(record + i);
                match &= rd(record + i) == eeprom[(int) base + slot * 16 + i];
                if (i >= 7) match &= eeprom[ext + i] == 0;
            }
            check(tag + "stock copy, binding, checksum, flags and reserved words",
                match && (int) sum == -1 && eeprom[ext + 1] == 0x564c0001
                && eeprom[ext + 2] == (binding & 0xffffffffL) && eeprom[ext + 3] == 3
                && eeprom[ext + 4] == 1 && eeprom[ext + 5] == neg && eeprom[ext + 6] == five, "");
            invoke(sym("vl_clear"));
            invoke(recall, record);
            invoke(rd(panelLo), scratch);
            invoke(rd(panelHi), scratch + 1);
            check(tag + "panel/SCPI round trip", rd(active) == 3 && rd(scratch) == neg
                && rd(scratch + 1) == five && query(low) == neg && query(high) == five, "");
        }
        reset(2);
        for (int i = 0; i < 16; i++) wr(mirror + base + i, eeprom[(int) base + i]);
        wr(mirror + base - 6, 0);  // CONFIG selector: RCL0
        invoke(a ? 0x5e88 : 0x5ef2);
        check("power-on RCL0 restores slot zero", rd(vset) == two && rd(active) == 3
            && query(low) == neg && query(high) == five, "");
        long slot = mirror + base;
        set(high, two);
        eeprom[0xc0] ^= 1;
        invoke(recall, slot);
        check("bad checksum keeps compatible live window", query(high) == two, "");
        eeprom[0xc0] ^= 1;
        wr(slot + 7, rd(slot + 7) ^ 1);
        invoke(recall, slot);
        check("stock overwrite invalidates stale binding", query(high) == two, "");
        wr(slot + 7, rd(slot + 7) ^ 1);
        eeprom[0xc4] = 0;
        eeprom[0xc0] = (eeprom[0xc0] + 1) & 0xffffffffL;
        invoke(recall, slot);
        check("valid extension in wrong mode clears window", rd(active) == 0 && rd(vset) == two, "");
        java.util.Arrays.fill(eeprom, 0xc0, 0xd0, 0xffffffffL);
        set(high, five);
        invoke(recall, slot);
        check("blank extension keeps compatible live window", rd(active) == 2 && query(high) == five, "");
        invoke(sym("vl_clear"));
        invoke(save, 0);
        set(high, five);
        invoke(recall, slot);
        check("valid inactive record replaces live window", rd(active) == 0 && eeprom[0xc3] == 0, "");
        set(low, five);
        invoke(save, 0);
        invoke(recall, slot);
        check("saved window excluding saved voltage clears on recall",
            eeprom[0xc3] == 1 && rd(active) == 0 && rd(vset) == two, "");

        long read = a ? 0x26d0 : 0x26f7, write = a ? 0x266f : 0x2696;
        long args = 0x8d0000, out = 0x8d0010, ctx = 0x8d0018;
        wr(args + 1, 0xff);
        wr(args + 4, 1);
        wr(args + 6, 0xffffffffL);
        wr(ctx + 6, responsePort());
        check("DIAG read still requires calibration mode", invoke(read, args, out, ctx) == 0x47, "");
        wr(0x88005c, 1);
        eeprom[0xff] = 123;
        check("DIAG reads final logical word", invoke(read, args, out, ctx) == 0
            && Integer.parseInt(response.toString()) == 123, response.toString());
        check("DIAG writes retain stock bound", invoke(write, args) == 0xffffffe1L
            && eeprom[0xff] == 123, "");
        for (long invalid : new long[]{0x100, 0xffffffffL}) {
            wr(args + 1, invalid);
            check("DIAG read rejects " + invalid, invoke(read, args, out, ctx) == 0xffffffe1L, "");
        }
    }

    protected void panelLimits(boolean a, DoubleToLongFunction encode) throws Exception {
        scpiLimits(a, encode);
        presetLimits(a, encode);
        long menuTable = a ? 0x3400 : 0x339e, volt = a ? 0x32db : 0x3279;
        long editor = a ? 0x488a : 0x4838, edit = a ? 0x8805eb : 0x88061e;
        long vmax = a ? 0x8803fd : 0x880441, vset = a ? 0x881ad7 : 0x881b10;
        long ticks = a ? 0x881d36 : 0x881d71, compose = a ? 0x4b51 : 0x4aff;
        long status = a ? 0x8805ef : 0x880622, flash = 0x8832fd;
        long scratch = 0x8d0000;
        long zero = encode.applyAsLong(0), neg = encode.applyAsLong(-2);
        long one = encode.applyAsLong(1), two = encode.applyAsLong(2);
        long five = encode.applyAsLong(5), six = encode.applyAsLong(6);
        for (int option : new int[]{0, 1, 2}) {
            boolean signed = option == 1;
            reset(option);
            long menu = rd(menuTable), lo = rd(menu + 2), hi = rd(menu + 3);
            String tag = "VLIM option=" + option + ": ";
            wr(vmax - 1, a ? 0x200 : 2);
            long avail = a ? 0x4301 : 0x429e;
            check(tag + "Protect list and availability",
                rd(menu + 4) == 0 && invoke(avail, lo) == 1 && invoke(avail, hi) == 1, "");
            invoke(editor, lo, 0, scratch);
            check(tag + "default lower bound", rd(edit) == (signed ? 0x04dc3333 : zero), "");
            wr(edit, neg);
            invoke(editor, lo, 3, scratch);
            check(tag + "signed/unsigned limit entry", rd(edit) == (signed ? neg : zero)
                && rd(flash) == (signed ? 0 : 1), "");
            wr(edit, five);
            invoke(editor, hi, 3, scratch);
            if (signed) {
                wr(edit, encode.applyAsLong(-4));
                invoke(editor, volt, 3, scratch);
                check(tag + "lower clamp programs signed REV", rd(vset) == two && rd(edit) == neg
                    && (rd(vset + 15) & 0x800000) != 0, "");
                wr(edit, one);
                invoke(editor, volt, 3, scratch);
            }
            wr(edit, two);
            invoke(editor, lo, 3, scratch);
            check(tag + "setting window does not program output", rd(vset) == one, "");
            wr(flash, 0);
            wr(ticks, 0xfffffff0L);
            wr(edit, six);
            invoke(editor, volt, 3, scratch);
            check(tag + "Enter clamps displayed and programmed voltage",
                rd(edit) == five && rd(vset) == five && rd(flash) == 1, "");
            wr(ticks, (0xfffffff0L + 999) & 0xffffffffL);
            check(tag + "overlay through tick 999", (invoke(compose) & 0x100) != 0, "");
            wr(ticks, (0xfffffff0L + 1000) & 0xffffffffL);
            check(tag + "expiry at tick 1000 across wrap", (invoke(compose) & 0x100) == 0, "");
            wr(status, 0x100);
            wr(edit, six);
            invoke(editor, volt, 3, scratch);
            wr(ticks, rd(ticks) + 1000);
            check(tag + "real protection preserved on flash expiry",
                (invoke(compose) & 0x100) != 0 && rd(flash) == 0 && rd(status) == 0x100, "");
            wr(status, 0);
            for (int dir : new int[]{1, 2}) {
                long bound = dir == 1 ? five : two;
                wr(edit, bound);
                wr(flash, 0);
                invoke(editor, volt, dir, scratch);
                check(tag + "editor arrow blocked " + dir, rd(edit) == bound && rd(flash) == 1, "");
                wr(edit, dir == 1 ? one : six);
                invoke(editor, volt, dir, scratch);
                check(tag + "editor arrow snaps from outside " + dir, rd(edit) == (dir == 1 ? two : five), "");
            }
            wr(flash, 0);
            wr(edit, encode.applyAsLong(3));
            invoke(editor, volt, 1, scratch);
            check(tag + "in-range arrow advances without flash", rd(edit) != encode.applyAsLong(3)
                && rd(flash) == 0, "");
            // Select the real voltage knob object and units digit, then turn one detent.
            long digit = a ? 0x88062c : 0x88065f, knob = a ? 0x5fcb : 0x6035;
            long setup = a ? 0x881ac5 : 0x881afe;
            wr(digit, 1);
            wr(setup, 24);
            wr(setup + 3, scratch + 32);
            wr(a ? 0x8805ee : 0x880621, scratch + 32);
            wr(a ? 0x880630 : 0x880663, scratch + 8);
            wr(scratch + 8, scratch + 10);
            wr(scratch + 11, scratch + 32);
            wr(setup + 5, volt);
            wr(vset, encode.applyAsLong(4));
            wr(scratch, 1);
            invoke(knob, scratch);
            check(tag + "knob lands exactly on HI without flashing", rd(vset) == five && rd(flash) == 0, "");
            for (int dir : new int[]{1, -1}) {
                long bound = dir > 0 ? five : two;
                wr(vset, bound);
                wr(flash, 0);
                wr(scratch, dir);
                invoke(knob, scratch);
                check(tag + "knob blocked " + dir, rd(vset) == bound && rd(flash) == 1,
                    "VSET=" + Long.toHexString(rd(vset)) + " flash=" + rd(flash));
                wr(vset, dir > 0 ? one : six);
                wr(scratch, dir * 3);
                invoke(knob, scratch);
                check(tag + "knob snaps without overshooting " + dir, rd(vset) == (dir > 0 ? two : five), "");
            }
            wr(digit, 0);
            wr(edit, one);
            wr(flash, 0);
            invoke(editor, hi, 3, scratch);
            check(tag + "HI cannot cross LO", rd(edit) == two && rd(flash) == 1, "");
            wr(edit, six);
            invoke(editor, lo, 3, scratch);
            check(tag + "LO cannot cross HI", rd(edit) == two, "");
            // Save at the bound, then simulate a trigger outside the window.
            long save = a ? 0x6191 : 0x61fe, recall = a ? 0x6144 : 0x61b1;
            long slot = rd(a ? 0x881ae7 : 0x881b20) + (a ? 0x43 : 0x44) + 16;
            wr(vset, two);
            invoke(save, 1);
            invoke(recall, slot);
            check(tag + "in-window recall keeps both limits", rd(0x8832f8) == 3, "");
            wr(slot + 15, rd(slot + 15) ^ autoMask);
            invoke(recall, slot);
            check(tag + "recall into the other relay mode clears limits", rd(0x8832f8) == 0
                && (rd(vset + 15) & autoMask) == (rd(slot + 15) & autoMask), "");
            wr(slot + 15, rd(slot + 15) ^ autoMask);
            invoke(recall, slot);
            wr(edit, two);
            invoke(editor, lo, 3, scratch);
            wr(edit, five);
            invoke(editor, hi, 3, scratch);
            check(tag + "limits restored in the original mode", rd(0x8832f8) == 3, "");
            wr(slot + 15, rd(slot + 15) | 0x800000);
            invoke(recall, slot);
            check(tag + "recall interprets the restored polarity only in AUTO with the option",
                rd(0x8832f8) == (signed ? 0 : 3), "");
            wr(edit, two);
            invoke(editor, hi, 3, scratch);
            invoke(editor, lo, 3, scratch);
            wr(scratch, 1);
            wr(scratch + 1, six);
            check(tag + "SCPI obeys panel limits", invoke(sym("sv_volt_set"), scratch) == 0xffffdc00L
                && rd(vset) == two, "");
            wr(vset, six);
            invoke(save, 1);
            invoke(recall, slot);
            check(tag + "outside recall clears window, not voltage", rd(0x8832f8) == 0 && rd(vset) == six, "");
            wr(edit, five);
            invoke(editor, hi, 3, scratch);
            invoke(rd(0x880080));       // the actual *RST front-panel action
            check(tag + "reset clears limits and flash", rd(0x8832f8) == 0 && rd(flash) == 0, "");
            long resetVoltage = rd(vset);
            check(tag + "default over-model Enter remains an error",
                invoke(rd(rd(volt + 1) + 1), encode.applyAsLong(30)) == 0xffffffe1L
                && rd(flash) == 0 && rd(vset) == resetVoltage, "");
        }
    }
}
