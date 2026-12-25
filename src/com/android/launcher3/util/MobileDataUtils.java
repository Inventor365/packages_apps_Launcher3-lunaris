package com.android.launcher3.util;

import android.content.Context;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import androidx.annotation.Nullable;

public final class MobileDataUtils {
    private MobileDataUtils() {}

    @Nullable
    public static TelephonyManager getDataTelephonyManager(Context context) {
        TelephonyManager manager = context.getSystemService(TelephonyManager.class);
        if (manager == null) return null;
        int subId = SubscriptionManager.getDefaultDataSubscriptionId();
        return SubscriptionManager.isUsableSubscriptionId(subId)
                ? manager.createForSubscriptionId(subId) : null;
    }
}
