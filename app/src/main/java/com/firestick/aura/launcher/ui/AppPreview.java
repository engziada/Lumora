package com.firestick.aura.launcher.ui;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.firestick.aura.launcher.R;
import com.firestick.aura.launcher.manager.PreferenceManager;
import com.firestick.aura.launcher.manager.PreviewFeedRepository;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.List;
import org.json.JSONArray;
import com.firestick.aura.launcher.model.AppPreviewSamples;
import com.firestick.aura.launcher.model.AppPreviewSamples.Provider;

/**
 * Home preview panel. What it shows follows {@link PreferenceManager#getPanelContent()}:
 * the transparent 3D particle sphere and app-name morph (offline), the public-video player from
 * the provider feeds, or nothing. The WebView exists only in videos mode: it is created on the
 * first videos focus ({@link #player()}), configured there, and fully destroyed when the panel
 * leaves videos mode ({@link #discardPlayer()}), so particles/off starts carry no WebView cost —
 * it renders an opaque black surface and keeps heavy extra processes alive.
 */
public final class AppPreview {
    private final View panel;
    private final ViewGroup playerHost;
    private final PreviewParticlesView particles;
    private final TextView service, status;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final PreviewFeedRepository feeds;
    private final PreferenceManager preferences;
    private Future<?> pending;
    private int generation;
    private String current;
    private String currentLabel = "";
    private String country;
    private Provider provider;
    private final Runnable expire = this::expireVideo;
    private void expireVideo() {
        discardPlayer();
        panel.setVisibility(View.GONE);
    }
    private final Runnable reveal = this::reveal;
    private WebView player;

    public AppPreview(View panel) {
        this.panel = panel;
        feeds = new PreviewFeedRepository(panel.getContext());
        preferences = new PreferenceManager(panel.getContext());
        playerHost = panel.findViewById(R.id.previewPlayerHost);
        particles = panel.findViewById(R.id.previewParticles);
        service = panel.findViewById(R.id.previewService);
        status = panel.findViewById(R.id.previewStatus);
    }

    /**
     * The player view is built on first videos use only: transparent surface (particles mode
     * renders on views behind; video mode's HTML paints its own black frame, and an opaque
     * WebView would cover the generator), public feeds only, no file or content access, and
     * playback stays embedded — navigation never takes focus from the ribbon.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private WebView player() {
        if (player == null) {
            WebView created = new WebView(panel.getContext());
            created.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            created.setFocusable(false);
            created.setBackgroundColor(Color.TRANSPARENT);
            created.getSettings().setJavaScriptEnabled(true);
            created.getSettings().setDomStorageEnabled(true);
            created.getSettings().setMediaPlaybackRequiresUserGesture(false);
            created.getSettings().setAllowFileAccess(false);
            created.getSettings().setAllowContentAccess(false);
            created.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    return true;
                }
            });
            created.setWebChromeClient(new WebChromeClient() {
                @Override public boolean onConsoleMessage(ConsoleMessage message) {
                    String text = message.message();
                    if (text.startsWith("PREVIEW:")) {
                        Log.i("LumoraPreview", text);
                        if (text.startsWith("PREVIEW:error") || text.contains("blocked"))
                            { status.setVisibility(View.VISIBLE); status.setText("Video unavailable or autoplay blocked"); }
                        else if (text.startsWith("PREVIEW:playing"))
                            status.setVisibility(View.GONE);
                    }
                    return true;
                }
            });
            player = created;
            playerHost.addView(created);
        }
        return player;
    }

    /** Removes and destroys the WebView completely; called as soon as videos mode ends. */
    private void discardPlayer() {
        if (player == null) return;
        WebView spent = player;
        player = null;
        spent.stopLoading();
        spent.onPause();
        ViewParent holder = spent.getParent();
        if (holder instanceof ViewGroup) ((ViewGroup) holder).removeView(spent);
        spent.destroy();
    }

    private boolean currentLocked;

    public void focus(String packageName, String label) {
        int content = preferences.getPanelContent();
        if (content == PreferenceManager.PANEL_CONTENT_VIDEOS && preferences.dataSaver())
            content = PreferenceManager.PANEL_CONTENT_PARTICLES;
        if (content == PreferenceManager.PANEL_CONTENT_OFF
                || (preferences.isLocked(packageName) && content != PreferenceManager.PANEL_CONTENT_PARTICLES)) {
            hide();
            return;
        }
        Provider next = AppPreviewSamples.providerFor(packageName);
        String nextLabel = label == null ? "" : label;
        if (content == PreferenceManager.PANEL_CONTENT_PARTICLES) {
            if (packageName.equals(current) && nextLabel.equals(currentLabel)
                    && currentLocked == preferences.isLocked(packageName)) return;
            // Keep an existing sphere alive between app tiles; only its target and energy change.
            boolean continuous = panel.getVisibility() == View.VISIBLE && particles.getVisibility() == View.VISIBLE;
            if (continuous) {
                generation++;
                if (pending != null) pending.cancel(true);
                panel.removeCallbacks(reveal);
            } else {
                hide();
            }
            discardPlayer();
            current = packageName;
            currentLabel = nextLabel;
            currentLocked = preferences.isLocked(packageName);
            provider = null;
            country = preferences.getShowsCountry();
            status.setVisibility(View.GONE);
            panel.postDelayed(reveal, 150L);
            return;
        }
        if (next != null && packageName.equals(current) && preferences.getShowsCountry().equals(country)) return;
        hide();
        current = packageName;
        currentLabel = nextLabel;
        provider = next;
        country = preferences.getShowsCountry();
        if (next != null) {
            service.setText(label + " · Public video preview");
            panel.postDelayed(reveal, 600L);
        } else {
            // The package has no provider feed; leave the panel closed.
            current = null;
            currentLabel = "";
            provider = null;
        }
    }

    private void reveal() {
        if (!com.firestick.aura.launcher.manager.AutoTraffic.awake()) return;
        if (provider == null) {
            // Offline generative ambient: never let the WebView paint over the generator.
            discardPlayer();
            status.setVisibility(View.GONE);
            particles.setVisibility(View.VISIBLE);
            panel.setVisibility(View.VISIBLE);
            particles.start(current, currentLabel, currentLocked);
            return;
        }
        status.setVisibility(View.VISIBLE);
        status.setText("Loading public videos…");
        panel.setVisibility(View.VISIBLE);
        int ticket = generation;
        Provider selected = provider;
        String selectedCountry = country;
        pending = io.submit(() -> {
            try {
                List<String> videos = feeds.load(selected, selectedCountry);
                panel.post(() -> {
                    if (ticket != generation) return;
                    if (videos.isEmpty()) { status.setText("No widescreen previews available"); return; }
                    Log.i("LumoraPreview", "FEED:" + selected + " country=" + selectedCountry + " videos=" + videos.size());
                    play(new JSONArray(videos).toString());
                });
            } catch (Exception error) {
                panel.post(() -> { if (ticket == generation) status.setText("Public feed unavailable. Try again later."); });
            }
        });
    }

    private void play(String ids) {
        // No API key, account cookies, stream extraction, or JavaScript-to-native bridge.
        String html = "<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>html,body,#p{margin:0;width:100%;height:100%;background:#000;overflow:hidden}</style>"
                + "<div id='p'></div><script>var p,ids=" + ids + ",n=0,timer,failures=0;"
                + "function log(s){console.log('PREVIEW:'+s)}"
                + "function next(){clearTimeout(timer);n=(n+1)%ids.length;p.mute();p.loadVideoById(ids[n]);}"
                + "function onYouTubeIframeAPIReady(){p=new YT.Player('p',{videoId:ids[0],playerVars:{autoplay:1,controls:0,playsinline:1,hl:" + (java.util.Arrays.asList("EG","AE","SA").contains(country) ? "'ar'" : "'en'") + ",origin:location.origin},events:{"
                + "onReady:function(){p.mute();p.playVideo()},"
                + "onAutoplayBlocked:function(){log('blocked')},"
                + "onError:function(e){log('error '+e.data);clearTimeout(timer);if(++failures<ids.length)timer=setTimeout(next,1500);else{p.stopVideo();log('blocked all videos')}},"
                + "onStateChange:function(e){if(e.data===1){log('playing '+ids[n]);clearTimeout(timer)}else if(e.data===0){clearTimeout(timer);p.stopVideo()}}"
                + "}})}setInterval(function(){if(p&&p.getCurrentTime)log('time '+p.getCurrentTime()+' muted '+p.isMuted())},5000);"
                + "</script><script src='https://www.youtube.com/iframe_api'></script>";
        if (!com.firestick.aura.launcher.manager.AutoTraffic.optional()) return;
        panel.postDelayed(expire, com.firestick.aura.launcher.manager.AutoTraffic.PREVIEW_MS);
        WebView web = player();
        web.onResume();
        web.loadDataWithBaseURL("https://" + panel.getContext().getPackageName() + "/", html, "text/html", "UTF-8", null);
    }

    public void hide() {
        // Already closed: skip blanking the idle WebView again on every focus move that keeps it shut.
        if (current == null && panel.getVisibility() == View.GONE) return;
        if (particles != null) particles.stop();
        if (current != null) Log.i("LumoraPreview", "PREVIEW:stopped " + current);
        generation++;
        if (pending != null) pending.cancel(true);
        panel.removeCallbacks(reveal);
        panel.removeCallbacks(expire);
        discardPlayer();
        panel.setVisibility(View.GONE);
        current = null;
        currentLabel = "";
        provider = null;
    }

    public void destroy() {
        hide();
        io.shutdownNow();
        discardPlayer();
    }
}
