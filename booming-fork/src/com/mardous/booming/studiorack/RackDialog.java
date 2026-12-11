package com.mardous.booming.studiorack;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class RackDialog {
    private RackDialog() {}

    public static void show(Context context) {
        LinearLayout faceplate = new LinearLayout(context);
        faceplate.setOrientation(LinearLayout.VERTICAL);
        faceplate.setGravity(Gravity.CENTER_HORIZONTAL);
        faceplate.setBackground(new BrushedFaceplate());
        int pad = dp(context, 12);
        faceplate.setPadding(pad, pad, pad, pad);
        StereoDialView dials = new StereoDialView(context);
        RackLedView leds = new RackLedView(context);
        faceplate.addView(dials, new LinearLayout.LayoutParams(-1, dp(context, 126)));
        faceplate.addView(leds, new LinearLayout.LayoutParams(-1, dp(context, 36)));
        dials.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = StereoDialView.instrumentWidth(right - left, bottom - top);
            if (width > 0 && leds.getLayoutParams().width != width) {
                leds.getLayoutParams().width = width;
                leds.requestLayout();
            }
        });
        new MaterialAlertDialogBuilder(context)
                .setTitle(com.mardous.booming.R.string.studio_rack_meters)
                .setView(faceplate)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
