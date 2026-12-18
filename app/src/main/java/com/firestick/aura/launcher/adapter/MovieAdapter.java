package com.firestick.aura.launcher.adapter;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.firestick.aura.launcher.R;
import com.firestick.aura.launcher.manager.PreferenceManager;
import com.firestick.aura.launcher.manager.RemoteImageLoader;
import com.firestick.aura.launcher.manager.SoundManager;
import com.firestick.aura.launcher.manager.TmdbScores;
import com.firestick.aura.launcher.model.Movie;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** One shelf of films: a still for each, with the title, year and rating below. */
public final class MovieAdapter extends RecyclerView.Adapter<MovieAdapter.Holder> {
    public interface Listener {
        void onFocus(Movie movie);

        void onPlay(Movie movie);

        /** The viewer held OK on a film to take it off the shelves. */
        void onRemove(Movie movie);

        /** Up from a film. Returns true when it moved the highlight to the shelf above. */
        boolean onUp(Movie movie);

        /** Down from a film. Returns true when it moved the highlight to the shelf below. */
        boolean onDown(Movie movie);
    }

    private static final int CARD_WIDTH_DP = 162;

    private final PreferenceManager preferences;
    private final Listener listener;
    private final List<Movie> items = new ArrayList<>();
    /** Film ID to {position, duration} in ms, for the films to resume. */
    private Map<String, long[]> progress = Collections.emptyMap();
    /** The film the viewer was on, so a reload can put the highlight back on it. */
    private String focusedId;

    public MovieAdapter(PreferenceManager preferences, Listener listener) {
        this.preferences = preferences;
        this.listener = listener;
        // Stable IDs keep focus on the same film when Continue watching refreshes.
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        long hash = 0xcbf29ce484222325L;
        for (char c : items.get(position).key().toCharArray()) {
            hash ^= c;
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    /**
     * Replaces the films. An unchanged list is left alone, and a changed one is diffed, so the card
     * under the D-pad is not torn down and rebuilt every time the watch history moves: a full reset
     * detaches the focused card and the highlight disappears.
     */
    public void setItems(List<Movie> movies, Map<String, long[]> resume) {
        List<Movie> fresh = movies == null ? Collections.emptyList() : new ArrayList<>(movies);
        Map<String, long[]> next = resume == null ? Collections.emptyMap() : resume;
        if (unchanged(fresh, next)) return;
        List<Movie> previous = new ArrayList<>(items);
        Map<String, long[]> was = progress;
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return previous.size();
            }

            @Override
            public int getNewListSize() {
                return fresh.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).key().equals(fresh.get(newPosition).key());
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                Movie a = previous.get(oldPosition), b = fresh.get(newPosition);
                return same(a, b) && java.util.Arrays.equals(was.get(a.key()), next.get(b.key()));
            }
        }, true);
        items.clear();
        items.addAll(fresh);
        progress = next;
        diff.dispatchUpdatesTo(this);
    }

    /** True when the shelf already shows exactly these films, in this order, at this progress. */
    private boolean unchanged(List<Movie> fresh, Map<String, long[]> next) {
        if (fresh.size() != items.size()) return false;
        for (int i = 0; i < fresh.size(); i++) {
            Movie a = items.get(i), b = fresh.get(i);
            if (!a.key().equals(b.key()) || !same(a, b)) return false;
            if (!java.util.Arrays.equals(progress.get(a.key()), next.get(b.key()))) return false;
        }
        return true;
    }

    private static boolean same(Movie a, Movie b) {
        return a.title.equals(b.title) && a.year.equals(b.year) && a.minutes == b.minutes
                && a.mature == b.mature && a.rating.equals(b.rating) && a.genre.equals(b.genre)
                && a.image.equals(b.image) && a.description.equals(b.description)
                && a.source.equals(b.source);
    }

    /** The film the highlight is on, or null when this shelf has no focus. */
    public String focusedId() {
        return focusedId;
    }

    public int positionOf(String id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).key().equals(id)) return i;
        return -1;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_poster_card, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class Holder extends RecyclerView.ViewHolder {
        private final View frame, focusRing;
        private final ImageView poster;
        private final TextView title, meta, percent, remove;
        private final ProgressBar bar;

        Holder(View view) {
            super(view);
            frame = view.findViewById(R.id.posterFrame);
            focusRing = view.findViewById(R.id.posterFocus);
            poster = view.findViewById(R.id.imgPoster);
            title = view.findViewById(R.id.txtPosterTitle);
            meta = view.findViewById(R.id.txtPosterMeta);
            bar = view.findViewById(R.id.posterProgress);
            percent = view.findViewById(R.id.posterPercent);
            remove = view.findViewById(R.id.posterRemove);
            poster.setClipToOutline(true);
        }

        void bind(Movie movie) {
            android.content.Context context = itemView.getContext();
            title.setText(movie.title);
            long[] resume = progress.get(movie.key());
            String details;
            if (resume != null && resume[1] > 0) {
                int left = (int) Math.max(1, (resume[1] - resume[0]) / 60_000L);
                int done = (int) Math.min(100, Math.max(1, 100 * resume[0] / resume[1]));
                details = context.getString(R.string.movies_left, left);
                bar.setProgress(done);
                bar.setVisibility(View.VISIBLE);
                percent.setText(context.getString(R.string.movies_percent, done));
                percent.setVisibility(View.VISIBLE);
            } else {
                List<String> parts = new ArrayList<>(3);
                if (!movie.year.isEmpty()) parts.add(movie.year);
                if (movie.minutes > 0) parts.add(context.getString(R.string.movies_minutes, movie.minutes));
                details = android.text.TextUtils.join(" · ", parts);
                bar.setVisibility(View.GONE);
                percent.setVisibility(View.GONE);
            }
            // The age rating leads the year and running time; TMDB supplies it when Pluto TV has none.
            // The score is left to the details pane, so a card costs no score lookup.
            TmdbScores.get(context).bindRating(meta, movie.title, details, movie.rating);
            String spoken = movie.rating.isEmpty() ? details : movie.rating + ", " + details;
            itemView.setContentDescription(spoken.isEmpty() ? movie.title : movie.title + ", " + spoken);

            String url = movie.thumbnail();
            poster.setTag(url);
            poster.setImageDrawable(null);
            int width = Math.round(CARD_WIDTH_DP * context.getResources().getDisplayMetrics().density);
            RemoteImageLoader.get(context).load(url, width, bitmap -> {
                if (url.equals(poster.getTag())) poster.setImageBitmap(bitmap);
            });

            int accent = preferences.getAccentColor(ContextCompat.getColor(context, R.color.nova_accent));
            focusRing.setBackgroundTintList(ColorStateList.valueOf(accent));
            bar.setProgressTintList(ColorStateList.valueOf(accent));
            itemView.setOnFocusChangeListener((v, focused) -> {
                focusRing.setVisibility(focused ? View.VISIBLE : View.INVISIBLE);
                remove.setVisibility(focused ? View.VISIBLE : View.GONE);
                float scale = focused ? 1.06f : 1f;
                frame.animate().scaleX(scale).scaleY(scale).setDuration(preferences.reducedMotion() ? 0 : 140).start();
                title.setSelected(focused);
                if (!focused) return;
                focusedId = movie.key();
                SoundManager.playFocus(v, preferences);
                listener.onFocus(movie);
            });
            itemView.setOnClickListener(v -> {
                SoundManager.playClick(v, preferences);
                listener.onPlay(movie);
            });
            // Holding OK is the remote's long press; Menu stays free for the assistant.
            itemView.setOnLongClickListener(v -> {
                listener.onRemove(movie);
                return true;
            });
            // Up and Down are answered by the tab, which knows the other shelves. The platform's
            // own search only sees the cards a shelf has laid out, so from a card scrolled far
            // right it found nothing below and the highlight fell out of the tab.
            itemView.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
                if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) return listener.onDown(movie);
                if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP) return listener.onUp(movie);
                return false;
            });
            focusRing.setVisibility(itemView.isFocused() ? View.VISIBLE : View.INVISIBLE);
            remove.setVisibility(itemView.isFocused() ? View.VISIBLE : View.GONE);
        }
    }
}
