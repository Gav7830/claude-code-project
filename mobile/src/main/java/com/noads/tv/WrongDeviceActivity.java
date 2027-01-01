package com.noads.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** What a TV shows in place of the phone app, which does not fit its screen or remote control. */
public class WrongDeviceActivity extends Activity {
    private static final String TV_APK =
            "https://github.com/Gav7830/claude-code-project/raw/main/dist/GClaudeTube.apk";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int space = Math.round(24 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.BLACK);
        box.setPadding(2 * space, space, 2 * space, space);

        TextView message = text(getString(R.string.wrong_device), 24);
        box.addView(message);
        TextView link = text(TV_APK, 18);
        link.setPadding(0, space, 0, space);
        box.addView(link);

        Button download = new Button(this);
        download.setText(R.string.download_tv_app);
        download.setTextSize(20);
        download.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(TV_APK)));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.no_browser, Toast.LENGTH_LONG).show();
            }
        });
        box.addView(download, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(box);
        download.requestFocus();
    }

    private TextView text(String content, int size) {
        TextView view = new TextView(this);
        view.setText(content);
        view.setTextSize(size);
        view.setTextColor(Color.WHITE);
        view.setGravity(Gravity.CENTER);
        return view;
    }
}
