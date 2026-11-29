package com.minevegascasino.plugin.shop;

/** Package-local assertions without opening the purchase state to other modules. */
public final class ShopChecks {
    public static void main(String[] args) {
        check(PointsGui.Delivery.afterRejectedCommand(false, 0) == PointsGui.Delivery.FAILED,
            "no delivery started");
        check(PointsGui.Delivery.afterRejectedCommand(true, 0) == PointsGui.Delivery.PARTIAL_FAILURE,
            "item delivery prevents full refund");
        check(PointsGui.Delivery.afterRejectedCommand(false, 1) == PointsGui.Delivery.PARTIAL_FAILURE,
            "prior dispatch prevents full refund");
        System.out.println("ShopChecks: 3 checks passed");
    }

    private static void check(boolean condition, String scenario) {
        if (!condition) {
            throw new AssertionError(scenario);
        }
    }
}
