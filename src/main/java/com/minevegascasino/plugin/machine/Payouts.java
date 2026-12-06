package com.minevegascasino.plugin.machine;

import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.Inventory;

/** A machine's casino payout coefficient never applies to refunds or multiplayer pots. */
public final class Payouts {
    private Payouts() {}

    public static double validate(double factor) {
        if (!Double.isFinite(factor) || factor < 0 || factor > 100) throw new IllegalArgumentException(Lang.text("admin.factor.invalid"));
        return factor;
    }

    public static long scale(long amount, double factor) {
        if (amount < 0) throw new IllegalArgumentException("Negative payout");
        return scale(BigDecimal.valueOf(amount), factor);
    }

    public static long scale(BigDecimal amount, double factor) {
        validate(factor);
        if (amount.signum() < 0) throw new IllegalArgumentException("Negative payout");
        return amount.multiply(BigDecimal.valueOf(factor)).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    public static long withReturnedStake(long baseAmount, long returnedStake, double factor) {
        if (returnedStake < 0 || returnedStake > baseAmount) throw new IllegalArgumentException("Invalid returned stake");
        return Math.addExact(returnedStake, scale(baseAmount - returnedStake, factor));
    }

    public static String format(double factor) {
        return BigDecimal.valueOf(factor).stripTrailingZeros().toPlainString();
    }

    public static String preview(long baseAmount, Machine machine) {
        try { return Long.toString(scale(baseAmount, machine.payoutFactor())); }
        catch (ArithmeticException ex) { return Lang.text("admin.factor.preview-overflow"); }
    }

    /** Player-aware preview so GUIs show the visitor's own effective factor. */
    public static String preview(long baseAmount, Machine machine, java.util.UUID player) {
        try { return Long.toString(scale(baseAmount, machine.payoutFactor(player))); }
        catch (ArithmeticException ex) { return Lang.text("admin.factor.preview-overflow"); }
    }

    public static String odds(double base, Machine machine) {
        return BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(machine.payoutFactor())).stripTrailingZeros().toPlainString();
    }

    public static String odds(double base, Machine machine, java.util.UUID player) {
        return BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(machine.payoutFactor(player))).stripTrailingZeros().toPlainString();
    }

    public static void decorate(Inventory inventory, Machine machine) {
        var item = inventory.getItem(4);
        if (item == null) return;
        var meta = item.getItemMeta();
        if (meta == null) return;
        var oldLore = meta.lore();
        var lore = oldLore == null ? new ArrayList<Component>() : new ArrayList<>(oldLore);
        lore.add(Component.empty());
        lore.add(Msg.itemText(Lang.text("admin.factor.gui", format(machine.payoutFactor()))));
        lore.add(Msg.itemText(Lang.text("admin.factor.gui-rule")));
        if (machine.kind == Machine.Kind.POKER) lore.add(Msg.itemText(Lang.text("admin.factor.poker-rule")));
        meta.lore(lore);
        item.setItemMeta(meta);
        inventory.setItem(4, item);
    }
}
