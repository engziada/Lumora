package com.firestick.aura.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.firestick.aura.launcher.manager.MovieLibrary;
import com.firestick.aura.launcher.manager.MovieSources;
import com.firestick.aura.launcher.model.Movie;
import com.firestick.aura.launcher.player.EmbedKeys;

/**
 * Plays a film from a source that gives only an embed page (Eporner). The page stays on the
 * source's own host and opens no pop-ups. The remote drives it: Left and Right seek the page's
 * video by ten seconds, OK plays or pauses, Up opens a bar of buttons (back, play, forward, reload)
 * and Down scrolls the page. When the page has no video element to reach, OK taps the middle of the
 * page instead, which is what starts an embedded player that needs a click.
 */
public final class EmbedPlayerActivity extends Activity {
    private static final long HINT_MS = 2500L;
    private WebView web;
    private Movie movie;
    private android.content.SharedPreferences store;
    private boolean tracking, completed;
    private long resumeMs, positionMs, durationMs, savedMs;
    private final Runnable sample = this::sampleVideo;

    private void sampleVideo() {
        if (!tracking || web == null || completed) return;
        String script = "(function(){var v=document.querySelector('video');"
                + "if(!v||v.readyState<1||!isFinite(v.duration)||v.duration<=0)return null;"
                + "var start=" + resumeMs + "/1000;"
                + "if(start>0&&start<v.duration&&!v.ended)v.currentTime=start;"
                + "return [Math.round(v.currentTime*1000),Math.round(v.duration*1000),v.ended];})()";
        web.evaluateJavascript(script, value -> {
            if (!tracking || web == null || completed) return;
            try {
                org.json.JSONArray snapshot = new org.json.JSONArray(value);
                long at = snapshot.getLong(0), length = snapshot.getLong(1);
                if (length > 0 && at >= 0 && at <= length) {
                    resumeMs = 0;
                    positionMs = at;
                    durationMs = length;
                    if (snapshot.optBoolean(2)) {
                        completed = true;
                        MovieLibrary.finish(store, movie);
                        return;
                    }
                    if (Math.abs(positionMs - savedMs) >= 15000 && !MovieLibrary.finished(positionMs, durationMs))
                        savePosition();
                }
            } catch (org.json.JSONException | NullPointerException unavailable) {
                // The page has not exposed a video yet.
            }
            handler.postDelayed(sample, 1000);
        });
    }

    private void savePosition() {
        if (completed || positionMs <= 0) return;
        MovieLibrary.remember(store, movie, positionMs, durationMs);
        savedMs = positionMs;
    }
    private LinearLayout bar;
    private TextView hint;
    private boolean barShowing;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable hideHint = () -> hint.setVisibility(View.GONE);

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        movie = MovieLibrary.fromJson(getIntent().getStringExtra(MoviePlayerActivity.EXTRA_MOVIE));
        String url = getIntent().getStringExtra(MoviePlayerActivity.EXTRA_URL);
        if (movie == null || url == null || !MovieSources.embedHostAllowed(url)) {
            finish();
            return;
        }
        store = getSharedPreferences(MovieLibrary.PREFS, MODE_PRIVATE);
        resumeMs = MovieLibrary.resumeAt(store, movie.key());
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
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        hint = new TextView(this);
        hint.setTextColor(0xFFFFFFFF);
        hint.setTextSize(13);
        hint.setBackgroundResource(R.drawable.bg_glass_pill);
        hint.setPadding(dp(18), dp(8), dp(18), dp(8));
        hint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.gravity = Gravity.TOP | Gravity.START;
        hintParams.setMargins(dp(28), dp(24), dp(28), 0);
        root.addView(hint, hintParams);

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setVisibility(View.GONE);
        addButton(R.string.embed_back_ten, () -> run(EmbedKeys.seekScript(-EmbedKeys.STEP_MS)));
        addButton(R.string.embed_play_pause, this::togglePlay);
        addButton(R.string.embed_forward_ten, () -> run(EmbedKeys.seekScript(EmbedKeys.STEP_MS)));
        addButton(R.string.embed_reload, () -> {
            hideBar();
            web.reload();
        });
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        barParams.setMargins(0, 0, 0, dp(36));
        root.addView(bar, barParams);

        setContentView(root);
        web.loadUrl(MovieSources.epornerEmbed(movie.id));
        web.requestFocus();
        say(getString(R.string.embed_hint));
    }

    private void addButton(int text, Runnable action) {
        TextView button = new TextView(this, null, 0, R.style.Lumora_Eyebrow);
        button.setText(text);
        button.setTextColor(ContextCompat.getColor(this, R.color.nova_text));
        button.setBackgroundResource(R.drawable.bg_glass_pill);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(18), dp(10), dp(18), dp(10));
        button.setFocusable(true);
        button.setClickable(true);
        button.setOnClickListener(view -> {
            say(button.getText().toString());
            action.run();
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginEnd(dp(12));
        bar.addView(button, params);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        EmbedKeys.Action action = EmbedKeys.route(code, barShowing);
        if (action == EmbedKeys.Action.PASS) return super.dispatchKeyEvent(event);
        if (down) {
            switch (action) {
                case SEEK_BACK:
                    run(EmbedKeys.seekScript(-EmbedKeys.STEP_MS));
                    break;
                case SEEK_FORWARD:
                    run(EmbedKeys.seekScript(EmbedKeys.STEP_MS));
                    break;
                case TOGGLE_PLAY:
                    togglePlay();
                    break;
                case OPEN_BAR:
                    showBar();
                    break;
                case CLOSE_BAR:
                    hideBar();
                    break;
                case PAGE_DOWN:
                    // One screen at a time, so a page longer than the screen can still be read.
                    web.scrollBy(0, Math.max(dp(80), web.getHeight() / 2));
                    say(getString(R.string.embed_scrolled));
                    break;
                default:
                    break;
            }
        }
        return true;
    }

    /** Plays or pauses the page's video, and taps the middle of the page when there is none yet. */
    private void togglePlay() {
        web.evaluateJavascript(EmbedKeys.toggleScript(), (ValueCallback<String>) value -> {
            String answer = value == null ? "" : value.replace("\"", "");
            if ("none".equals(answer)) {
                tapCenter();
                say(getString(R.string.embed_tapped));
            } else {
                say("playing".equals(answer) ? getString(R.string.embed_playing) : getString(R.string.embed_paused));
            }
        });
    }

    private void run(String script) {
        web.evaluateJavascript(script, (ValueCallback<String>) value -> {
            String answer = value == null ? "" : value.replace("\"", "");
            if ("none".equals(answer)) {
                say(getString(R.string.embed_no_player));
            } else if ("paused".equals(answer) || "playing".equals(answer)) {
                say(answer.equals("playing") ? getString(R.string.embed_playing) : getString(R.string.embed_paused));
            }
        });
    }

    private void showBar() {
        barShowing = true;
        bar.setVisibility(View.VISIBLE);
        if (bar.getChildCount() > 0) bar.getChildAt(0).requestFocus();
        say(getString(R.string.embed_bar_hint));
    }

    private void hideBar() {
        barShowing = false;
        bar.setVisibility(View.GONE);
        web.requestFocus();
    }

    /** A click in the middle of the page, for a player that only starts when the page is touched. */
    private void tapCenter() {
        float x = web.getWidth() / 2f, y = web.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        MotionEvent press = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent lift = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, y, 0);
        web.dispatchTouchEvent(press);
        web.dispatchTouchEvent(lift);
        press.recycle();
        lift.recycle();
    }

    /** One line of feedback on every key, so the remote never looks dead. */
    private void say(String text) {
        hint.setText(text);
        hint.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideHint);
        handler.postDelayed(hideHint, HINT_MS);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onPause() {
        tracking = false;
        handler.removeCallbacks(sample);
        savePosition();
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (web != null) {
            web.onResume();
            tracking = true;
            handler.post(sample);
        }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (web != null) {
            ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
