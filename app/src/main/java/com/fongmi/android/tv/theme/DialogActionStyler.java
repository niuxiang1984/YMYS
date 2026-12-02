package com.fongmi.android.tv.theme;

import android.content.res.ColorStateList;
import android.view.View;
import android.widget.Button;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.fongmi.android.tv.R;
import com.google.android.material.button.MaterialButton;

/**
 * 弹窗底部动作按钮（取消 / 确定 / 生成报告 …）的统一外观。
 *
 * <p>Material 的文本按钮在电视上聚焦只变一点点底色，深色玻璃底上几乎看不出焦点。
 * 这里把三个动作按钮统一成：常态透明、聚焦/按下纯白胶囊，文字随之转黑，和列表里的
 * 「查看详情」胶囊保持同一套交互语言。
 *
 * <p>必须在 {@code show()} 之后调用：AlertController 在 show 时才把按钮加进视图树，
 * show 之前 {@code getButton()} 一律返回 null。
 *
 * <p>给 {@link MaterialButton} 直接换 background 是无效的——它会把自己的
 * MaterialShapeDrawable 接管回去，所以这里改走 backgroundTint 状态表，让它现有的胶囊
 * 形状按焦点状态着色；普通 Button 才换 background。
 */
public final class DialogActionStyler {

    private static final int[][] TINT_STATES = {
            {android.R.attr.state_focused},
            {android.R.attr.state_pressed},
            {}
    };
    private static final int[] TINT_COLORS = {
            0xFFFFFFFF,
            0xFFFFFFFF,
            0x00FFFFFF
    };

    private DialogActionStyler() {
    }

    public static void apply(AlertDialog dialog) {
        if (dialog == null) return;
        style(dialog, AlertDialog.BUTTON_POSITIVE);
        style(dialog, AlertDialog.BUTTON_NEGATIVE);
        style(dialog, AlertDialog.BUTTON_NEUTRAL);
        focusFallback(dialog);
    }

    /** 空的中性按钮被 GONE 掉之后弹窗可能没有初始焦点，补一个到「取消」上。 */
    private static void focusFallback(AlertDialog dialog) {
        View focus = dialog.getWindow() == null ? null : dialog.getWindow().getDecorView().findFocus();
        if (focus != null) return;
        Button negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button target = negative != null && negative.getVisibility() == View.VISIBLE ? negative
                : positive != null && positive.getVisibility() == View.VISIBLE ? positive : null;
        if (target == null) return;
        target.post(target::requestFocus);
    }

    private static void style(AlertDialog dialog, int which) {
        Button button = dialog.getButton(which);
        if (button == null) return;
        // 没有文字的中性按钮只是布局占位：留 VISIBLE 会变成一枚可聚焦的空胶囊。
        CharSequence text = button.getText();
        if (text == null || text.toString().trim().isEmpty()) {
            button.setVisibility(View.GONE);
            return;
        }
        button.setAllCaps(false);
        if (button instanceof MaterialButton material) {
            material.setBackgroundTintList(new ColorStateList(TINT_STATES, TINT_COLORS));
        } else {
            button.setBackgroundResource(R.drawable.selector_dialog_action_bg);
        }
        button.setTextColor(ContextCompat.getColorStateList(dialog.getContext(), R.color.dialog_action_text));
        int horizontal = Math.round(22 * dialog.getContext().getResources().getDisplayMetrics().density);
        button.setPadding(horizontal, button.getPaddingTop(), horizontal, button.getPaddingBottom());
        button.setVisibility(View.VISIBLE);
    }
}
