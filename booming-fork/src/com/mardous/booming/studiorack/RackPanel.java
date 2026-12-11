package com.mardous.booming.studiorack;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.mardous.booming.R;

public final class RackPanel {
    private RackPanel() {}

    public static View create(Context context, Runnable back) {
        LinearLayout faceplate = new LinearLayout(context);
        faceplate.setOrientation(LinearLayout.VERTICAL);
        faceplate.setGravity(Gravity.CENTER_HORIZONTAL);
        faceplate.setBackground(new BrushedFaceplate());
        int pad = dp(context, 16);
        faceplate.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(context);
        title.setText(R.string.studio_rack_meters);
        title.setTextSize(22);
        title.setTextColor(0xff222424);
        title.setTypeface(Typeface.create("serif", Typeface.BOLD_ITALIC));
        title.setGravity(Gravity.CENTER);
        faceplate.addView(title, new LinearLayout.LayoutParams(-1, -2));

        StereoDialView dials = new StereoDialView(context);
        RackLedView leds = new RackLedView(context);
        faceplate.addView(dials, new LinearLayout.LayoutParams(-1, 0, 1));
        faceplate.addView(leds, new LinearLayout.LayoutParams(-1, dp(context, 36)));
        dials.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = StereoDialView.instrumentWidth(right - left, bottom - top);
            if (width > 0 && leds.getLayoutParams().width != width) {
                leds.getLayoutParams().width = width;
                leds.requestLayout();
            }
        });

        Button close = new Button(context);
        close.setText(R.string.studio_rack_back_to_player);
        close.setTextColor(0xff222424);
        close.setOnClickListener(view -> back.run());
        faceplate.addView(close);
        return faceplate;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
