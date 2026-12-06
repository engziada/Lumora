package com.firestick.aura.launcher.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.firestick.aura.launcher.R;
import com.firestick.aura.launcher.manager.PreferenceManager;

/**
 * A keyboard the remote can drive, in the style of {@link LockPad}: one dialog, the D-pad walks the
 * grid, OK types, Back closes. It exists so typing never depends on the system keyboard appearing.
 */
public final class TvKeyboard {
    private TvKeyboard() { }

    public static void show(Activity activity, EditText target) {
        PreferenceManager preferences = new PreferenceManager(activity);
        KeyboardModel model = new KeyboardModel(target.getText() == null ? "" : target.getText().toString());
        Dialog dialog = Glass.overlay(activity, R.layout.dialog_tv_keyboard, Gravity.CENTER);
        TextView typed = dialog.findViewById(R.id.keyboardText);
        LinearLayout rows = dialog.findViewById(R.id.keyboardRows);
        TextView hint = dialog.findViewById(R.id.keyboardHint);
        int accent = preferences.getAccentColor(ContextCompat.getColor(activity, R.color.nova_accent));
        int plain = ContextCompat.getColor(activity, R.color.nova_text);
        TextView[][] cells = new TextView[KeyboardModel.ROWS.length][];
        for (int r = 0; r < KeyboardModel.ROWS.length; r++) {
            LinearLayout line = new LinearLayout(activity);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_HORIZONTAL);
            cells[r] = new TextView[KeyboardModel.ROWS[r].length];
            for (int c = 0; c < KeyboardModel.ROWS[r].length; c++) {
                TextView cell = new TextView(activity, null, 0, R.style.Lumora_Eyebrow);
                String key = KeyboardModel.ROWS[r][c];
                cell.setText(label(activity, key));
                cell.setTextColor(plain);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                params.setMarginEnd(dp(activity, 4));
                params.bottomMargin = dp(activity, 4);
                line.addView(cell, params);
                cells[r][c] = cell;
            }
            rows.addView(line);
        }
        Runnable paint = () -> {
            for (int r = 0; r < cells.length; r++) {
                for (int c = 0; c < cells[r].length; c++) {
                    boolean here = r == model.row() && c == model.column();
                    cells[r][c].setBackgroundResource(here ? R.drawable.bg_glass_pill : 0);
                    cells[r][c].setTextColor(here ? accent : plain);
                }
            }
            typed.setText(model.text().isEmpty() ? activity.getString(R.string.keyboard_empty) : model.text());
        };
        dialog.setOnKeyListener((d, keyCode, event) -> {
            boolean arrow = keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                    || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    || keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER;
            if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0) return arrow;
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    model.move(-1, 0);
                    paint.run();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    model.move(1, 0);
                    paint.run();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    model.move(0, -1);
                    paint.run();
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    model.move(0, 1);
                    paint.run();
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    if (KeyboardModel.DONE.equals(model.key())) {
                        dialog.dismiss();
                        return true;
                    }
                    model.press();
                    target.setText(model.text());
                    target.setSelection(model.text().length());
                    paint.run();
                    return true;
                default:
                    return false;
            }
        });
        dialog.setOnDismissListener(d -> {
            target.setText(model.text());
            target.setSelection(model.text().length());
        });
        hint.setText(R.string.keyboard_hint);
        paint.run();
        dialog.show();
    }

    private static String label(Context context, String key) {
        if (KeyboardModel.SPACE.equals(key)) return context.getString(R.string.keyboard_space);
        if (KeyboardModel.DEL.equals(key)) return context.getString(R.string.keyboard_del);
        if (KeyboardModel.CLEAR.equals(key)) return context.getString(R.string.keyboard_clear);
        if (KeyboardModel.DONE.equals(key)) return context.getString(R.string.keyboard_done);
        return key;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
