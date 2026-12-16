package com.ayubase6.app;

import android.app.Activity;
import android.content.Context;
import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Google Play subscriptions, kept ready and switched off.
 * It stays off (available=false) until a subscription id is listed in PRODUCTS below, so nothing changes in the app until then.
 * The end date is worked out on the phone: the purchase time plus whole billing periods (P1M, P1Y ...). It can be a little off for a
 * grace period, a pause or a refund; an exact date needs a server check against the Play Developer API (see HANDOFF).
 */
final class AyuBilling {
    /** Subscription ids from Play Console (Monetize > Subscriptions). Empty = billing off. */
    static final String[] PRODUCTS = {};

    interface Cb { void done(boolean available, boolean active, String product, long expiry, boolean renewing, String error); }

    private static BillingClient client;
    private static Cb pendingBuy;

    static boolean enabled() { return PRODUCTS.length > 0; }

    private static void connect(Context c, final Runnable ready, final Cb fail) {
        if (client != null && client.isReady()) { ready.run(); return; }
        client = BillingClient.newBuilder(c.getApplicationContext())
            .setListener((br, list) -> onPurchases(c.getApplicationContext(), br, list))
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build();
        client.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult r) {
                if (r.getResponseCode() == BillingClient.BillingResponseCode.OK) ready.run();
                else fail.done(true, false, "", 0, false, "billing");
            }
            @Override public void onBillingServiceDisconnected() { }
        });
    }

    /** The subscription the person holds now, if any. */
    static void state(final Context c, final Cb cb) {
        if (!enabled()) { cb.done(false, false, "", 0, false, ""); return; }
        try {
            connect(c, () -> client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(),
                (br, list) -> answer(c, br, list, cb)), cb);
        } catch (Throwable t) { cb.done(true, false, "", 0, false, "billing"); }
    }

    private static void answer(final Context c, BillingResult br, List<Purchase> list, final Cb cb) {
        if (br.getResponseCode() != BillingClient.BillingResponseCode.OK || list == null) { cb.done(true, false, "", 0, false, "billing"); return; }
        for (final Purchase p : list) {
            if (p.getPurchaseState() != Purchase.PurchaseState.PURCHASED) continue;
            if (!p.isAcknowledged()) {   // Play refunds a purchase that is not acknowledged within 3 days
                try { client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.getPurchaseToken()).build(), r -> { }); } catch (Throwable ignored) { }
            }
            final String id = p.getProducts().isEmpty() ? "" : p.getProducts().get(0);
            final long bought = p.getPurchaseTime(); final boolean renew = p.isAutoRenewing();
            periodOf(id, period -> cb.done(true, true, id, endOf(bought, period), renew, ""));
            return;
        }
        cb.done(true, false, "", 0, false, "");
    }

    private interface Per { void got(String iso); }
    private static void periodOf(String id, final Per cb) {
        try {
            List<QueryProductDetailsParams.Product> l = new ArrayList<>();
            l.add(QueryProductDetailsParams.Product.newBuilder().setProductId(id).setProductType(BillingClient.ProductType.SUBS).build());
            client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(l).build(), (br, details) -> {
                String iso = "P1M";
                try {
                    List<ProductDetails.PricingPhase> ph = details.getProductDetailsList().get(0).getSubscriptionOfferDetails().get(0).getPricingPhases().getPricingPhaseList();
                    iso = ph.get(ph.size() - 1).getBillingPeriod();   // the last phase is the full price, after any free trial or intro price
                } catch (Throwable ignored) { }
                cb.got(iso);
            });
        } catch (Throwable t) { cb.got("P1M"); }
    }

    /** Purchase time plus whole periods, until it is in the future. */
    static long endOf(long bought, String iso) {
        int y = 0, m = 0, w = 0, d = 0;
        try {
            java.util.regex.Matcher x = java.util.regex.Pattern.compile("P(?:(\\d+)Y)?(?:(\\d+)M)?(?:(\\d+)W)?(?:(\\d+)D)?").matcher(iso);
            if (x.matches()) {
                y = x.group(1) == null ? 0 : Integer.parseInt(x.group(1)); m = x.group(2) == null ? 0 : Integer.parseInt(x.group(2));
                w = x.group(3) == null ? 0 : Integer.parseInt(x.group(3)); d = x.group(4) == null ? 0 : Integer.parseInt(x.group(4));
            }
        } catch (Throwable ignored) { }
        if (y + m + w + d == 0) m = 1;
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(bought);
        long now = System.currentTimeMillis(); int guard = 0;
        do { c.add(Calendar.YEAR, y); c.add(Calendar.MONTH, m); c.add(Calendar.DAY_OF_YEAR, w * 7 + d); } while (c.getTimeInMillis() <= now && ++guard < 600);
        return c.getTimeInMillis();
    }

    /** Opens the Play purchase sheet for the first listed subscription (or the given id). */
    static void buy(final Activity a, final String wanted, final Cb cb) {
        if (!enabled() || a == null) { cb.done(false, false, "", 0, false, "unavailable"); return; }
        final String id = (wanted != null && wanted.length() > 0) ? wanted : PRODUCTS[0];
        connect(a, () -> {
            List<QueryProductDetailsParams.Product> l = new ArrayList<>();
            l.add(QueryProductDetailsParams.Product.newBuilder().setProductId(id).setProductType(BillingClient.ProductType.SUBS).build());
            client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(l).build(), (br, details) -> {
                try {
                    ProductDetails pd = details.getProductDetailsList().get(0);
                    List<BillingFlowParams.ProductDetailsParams> pl = new ArrayList<>();
                    pl.add(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd).setOfferToken(pd.getSubscriptionOfferDetails().get(0).getOfferToken()).build());
                    pendingBuy = cb;
                    a.runOnUiThread(() -> client.launchBillingFlow(a, BillingFlowParams.newBuilder().setProductDetailsParamsList(pl).build()));
                } catch (Throwable t) { cb.done(true, false, "", 0, false, "billing"); }
            });
        }, cb);
    }

    private static void onPurchases(Context c, BillingResult br, List<Purchase> list) {
        final Cb cb = pendingBuy; pendingBuy = null; if (cb == null) return;
        if (br.getResponseCode() == BillingClient.BillingResponseCode.USER_CANCELED) { cb.done(true, false, "", 0, false, "cancelled"); return; }
        if (br.getResponseCode() != BillingClient.BillingResponseCode.OK) { cb.done(true, false, "", 0, false, "billing"); return; }
        answer(c, br, list, cb);
    }
}
