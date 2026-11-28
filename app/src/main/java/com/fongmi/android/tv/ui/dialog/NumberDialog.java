package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.FragmentActivity;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.slider.Slider;

/**
 * 数字滑杆弹窗（对齐 5.5.6-261124 的 hg.X：标题 + 滑杆 + 数值 + 取消/确定）。
 */
public final class NumberDialog {

    public interface Callback {
        void onValue(int value);
    }

    private NumberDialog() {
    }

    public static void show(FragmentActivity activity, int titleRes, int min, int max, int step, int current, String label, Callback callback) {
        if (activity == null || min > max || step <= 0) return;

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int horizontal = ResUtil.dp2px(16);
        container.setPadding(horizontal, ResUtil.dp2px(8), horizontal, 0);

        TextView value = new TextView(activity);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        value.setGravity(Gravity.CENTER);
        value.setText(String.format(label, clamp(current, min, max, step)));
        container.addView(value, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Slider slider = new Slider(activity);
        slider.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        slider.setValueFrom(min);
        slider.setValueTo(max);
        slider.setStepSize(step);
        slider.setTickVisible(false);
        slider.setFocusable(true);
        slider.setFocusableInTouchMode(true);
        ColorStateList active = ColorStateList.valueOf(Color.parseColor("#1A73E8"));
        ColorStateList inactive = ColorStateList.valueOf(Color.parseColor("#D0D5DD"));
        slider.setTrackActiveTintList(active);
        slider.setTrackInactiveTintList(inactive);
        slider.setThumbTintList(active);
        slider.setHaloTintList(ColorStateList.valueOf(Color.parseColor("#1F1A73E8")));
        slider.setValue(clamp(current, min, max, step));
        container.addView(slider, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        slider.addOnChangeListener((v, v2, fromUser) -> value.setText(String.format(label, Math.round(v2))));

        Dialog[] holder = new Dialog[1];
        View.OnClickListener onPositive = v -> {
            int result = clamp(Math.round(slider.getValue()), min, max, step);
            if (callback != null) callback.onValue(result);
            if (holder[0] != null) holder[0].dismiss();
        };

        Dialog dialog = LightDialog.create(activity, activity.getString(titleRes), container,
                activity.getString(R.string.dialog_positive), onPositive,
                activity.getString(R.string.dialog_negative), null);
        holder[0] = dialog;

        slider.setOnKeyListener((view, keyCode, event) -> {
            if (!KeyUtil.isEnterKey(event)) return false;
            onPositive.onClick(view);
            return true;
        });

        dialog.show();
        slider.post(slider::requestFocus);
    }

    private static int clamp(int value, int min, int max, int step) {
        int snapped = min + Math.round((float) (Math.max(min, Math.min(value, max)) - min) / step) * step;
        return Math.max(min, Math.min(snapped, max));
    }
}
