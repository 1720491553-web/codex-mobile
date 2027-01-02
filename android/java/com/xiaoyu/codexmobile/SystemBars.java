package com.xiaoyu.codexmobile;

import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;

/** The focused window owns the icon appearance, including floating sheets. */
final class SystemBars {
    private SystemBars() {}

    static void apply(Window window, boolean dark, int statusColor, int navigationColor) {
        if (window == null) return;
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(statusColor);
        window.setNavigationBarColor(navigationColor);
        View decor = window.getDecorView();
        android.view.Display display = decor.getDisplay();
        if (display == null) display = window.getWindowManager().getDefaultDisplay();
        if (display != null) {
            android.view.Display.Mode current = display.getMode();
            float hz = 0;
            for (android.view.Display.Mode mode : display.getSupportedModes()) {
                if (mode.getPhysicalWidth() == current.getPhysicalWidth()
                        && mode.getPhysicalHeight() == current.getPhysicalHeight()) {
                    float rate = mode.getRefreshRate();
                    if (Build.VERSION.SDK_INT >= 34) rate = Math.min(rate,120);
                    if (rate <= 120.1f) hz = Math.max(hz,rate);
                }
            }
            WindowManager.LayoutParams attrs = window.getAttributes();
            // Leave single-rate displays and display resolution under system control.
            float preferred = hz > 60.1f ? hz : 0f;
            if (attrs.preferredRefreshRate != preferred) {
                attrs.preferredRefreshRate = preferred;
                window.setAttributes(attrs);
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = decor.getWindowInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark ? 0 : mask, mask);
            }
        } else {
            int mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            int flags = decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(dark ? flags & ~mask : flags | mask);
        }
    }
}
