package com.firestick.aura.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import com.firestick.aura.launcher.manager.MovieLibrary;
import com.firestick.aura.launcher.manager.MovieSources;
import com.firestick.aura.launcher.model.Movie;

/**
 * Plays a film from a source that gives only an embed page (Eporner). The page stays on the
 * source's own host, opens no pop-ups, and the remote's Select taps the middle of the player, so
 * play and pause work without a mouse. Back leaves.
 */
public final class EmbedPlayerActivity extends Activity {
    private WebView web;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Movie movie = MovieLibrary.fromJson(getIntent().getStringExtra(MoviePlayerActivity.EXTRA_MOVIE));
        String url = getIntent().getStringExtra(MoviePlayerActivity.EXTRA_URL);
        if (movie == null || url == null || !MovieSources.embedHostAllowed(url)) {
            finish();
            return;
        }
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        web.setFocusable(true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // Anything but the embed host is refused, so an ad or redirect cannot take the screen.
                return !MovieSources.embedHostAllowed(request.getUrl().toString());
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        web.loadUrl(MovieSources.epornerEmbed(movie.id));
        web.requestFocus();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean select = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        if (select && web != null) {
            if (event.getAction() == KeyEvent.ACTION_UP) tapCenter();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void tapCenter() {
        float x = web.getWidth() / 2f, y = web.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, y, 0);
        web.dispatchTouchEvent(down);
        web.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
    }

    @Override protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override protected void onDestroy() {
        if (web != null) {
            ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
