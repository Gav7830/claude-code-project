package com.noads.tv;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Explains voice search on screen when the app opens, until it was used once or shown a few times.
 * It never takes focus, so the remote keeps working and Back can be held while reading it.
 */
final class VoiceGuide {
    private static final int MAX_SHOWS = 5;
    private static final long SHOW_MS = 15_000;

    private final Activity activity;
    private final Runnable hide = this::hide;
    private TextView card;

    VoiceGuide(Activity activity) {
        this.activity = activity;
    }

    /** Has to be called after setContentView, so the card lies above the page. */
    void showIfNeeded() {
        int shows = prefs().getInt("shows", 0);
        if (shows >= MAX_SHOWS) return;
        prefs().edit().putInt("shows", shows + 1).apply();

        card = new TextView(activity);
        card.setText(R.string.voice_guide);
        card.setTextColor(Color.WHITE);
        card.setTextSize(22);
        card.setLineSpacing(0, 1.25f);
        card.setTextDirection(View.TEXT_DIRECTION_RTL);
        card.setPadding(px(32), px(20), px(32), px(20));
        card.setFocusable(false);
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xF00A35B8);
        back.setCornerRadius(px(18));
        back.setStroke(px(2), Color.WHITE);
        card.setBackground(back);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        at.topMargin = px(36);
        activity.addContentView(card, at);
        card.postDelayed(hide, SHOW_MS);
    }

    void hide() {
        if (card == null) return;
        card.removeCallbacks(hide);
        ((ViewGroup) card.getParent()).removeView(card);
        card = null;
    }

    /** Voice search worked, so there is nothing left to explain. */
    void learned() {
        prefs().edit().putInt("shows", MAX_SHOWS).apply();
    }

    private SharedPreferences prefs() {
        return activity.getSharedPreferences("voice_guide", Context.MODE_PRIVATE);
    }

    private int px(int dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
                activity.getResources().getDisplayMetrics()));
    }
}
