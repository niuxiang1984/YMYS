package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.FragmentActivity;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.slider.Slider;

public final class AutoNextDialog {

    private AutoNextDialog() {
    }

    public static void show(FragmentActivity activity, Runnable callback) {
        if (activity == null) return;

        int gap = PlayerSetting.isAutoNext() ? PlayerSetting.getAutoNextGap() : 0;

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int horizontal = ResUtil.dp2px(16);
        container.setPadding(horizontal, ResUtil.dp2px(8), horizontal, 0);

        TextView value = new TextView(activity);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        value.setGravity(Gravity.CENTER);
        value.setText(label(activity, gap));
        container.addView(value, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Slider slider = new Slider(activity);
        slider.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        slider.setValueFrom(0);
        slider.setValueTo(10);
        slider.setStepSize(1);
        slider.setTickVisible(false);
        slider.setFocusable(true);
        slider.setFocusableInTouchMode(true);
        ColorStateList active = ColorStateList.valueOf(Color.parseColor("#1A73E8"));
        ColorStateList inactive = ColorStateList.valueOf(Color.parseColor("#D0D5DD"));
        slider.setTrackActiveTintList(active);
        slider.setTrackInactiveTintList(inactive);
        slider.setThumbTintList(active);
        slider.setHaloTintList(ColorStateList.valueOf(Color.parseColor("#1F1A73E8")));
        slider.setValue(gap);
        container.addView(slider, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 0f));

        slider.addOnChangeListener((v, v2, fromUser) -> value.setText(label(activity, Math.round(v2))));

        Dialog[] holder = new Dialog[1];
        View.OnClickListener onPositive = v -> {
            int result = Math.round(slider.getValue());
            PlayerSetting.putAutoNext(result > 0);
            if (result > 0) PlayerSetting.putAutoNextGap(result);
            if (callback != null) callback.run();
            if (holder[0] != null) holder[0].dismiss();
        };

        Dialog dialog = LightDialog.create(activity, activity.getString(R.string.player_auto_next), container,
                activity.getString(R.string.dialog_positive), onPositive,
                activity.getString(R.string.dialog_negative), null);
        holder[0] = dialog;

        slider.setOnKeyListener((view, keyCode, event) -> {
            if (!com.fongmi.android.tv.utils.KeyUtil.isEnterKey(event)) return false;
            onPositive.onClick(view);
            return true;
        });

        dialog.show();
        slider.post(slider::requestFocus);
    }

    private static String label(FragmentActivity activity, int gap) {
        return gap > 0 ? activity.getString(R.string.player_auto_next_gap_value, gap) : activity.getString(R.string.setting_off);
    }
}
