package com.fongmi.android.tv.ui.helper;

import android.app.Dialog;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 让电视 App 也能用鼠标：鼠标移到哪个可聚焦控件上，焦点就跟过去（等价遥控的方向键移动），
 * 之后单击 = 确定、长按 = 长按、双击 = 连点两下，全部走控件自己的 OnClickListener / OnLongClickListener。
 *
 * <p>背景：leanback 的卡片、chips、站点行都靠「焦点」驱动视觉与按键，鼠标只有 touch 事件、
 * 不会自动给控件上焦点（触摸优化还会把 focusableInTouchMode 关掉），所以鼠标悬停时界面上什么都没变，
 * 用户只能靠盲点。这里把 ACTION_HOVER_MOVE 转成 requestFocus，其余交互仍由原生分发。
 *
 * <p>Activity 侧在 dispatchGenericMotionEvent 里调用 {@link #hover(View, MotionEvent)}；
 * Dialog 是独立窗口、拿不到 Activity 的 dispatch，所以在 show 之后调 {@link #install(View)} /
 * {@link #install(Dialog)} 挂到它的 decorView 上（hover 没人消费时会冒泡到 decorView）。
 */
public final class MouseSupport {

    private static final Set<View> INSTALLED = Collections.newSetFromMap(new WeakHashMap<>());

    private MouseSupport() {
    }

    /** 给一棵视图树装 hover 处理（幂等）：每个子 view 都挂，免得中间的 RecyclerView/GridView 把事件吃掉。 */
    public static void install(View view) {
        if (view == null || !INSTALLED.add(view)) return;
        view.setOnGenericMotionListener((v, event) -> hover(v.getRootView(), event));
        // 有的列表控件（leanback 的 grid）会把 GenericMotion 里的 hover 自己吃掉，
        // hover 这条通道是另一套（dispatchHoverEvent），也挂上，谁先拿到算谁的。
        view.setOnHoverListener((v, event) -> hover(v.getRootView(), event));
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) install(group.getChildAt(i));
        }
    }

    public static void install(Dialog dialog) {
        if (dialog == null) return;
        Window window = dialog.getWindow();
        if (window == null) return;
        install(window.getDecorView());
    }

    /**
     * 弹窗的触摸兜底：鼠标/手指按下时先给命中点上一个焦点（有些窗口根本收不到 hover 事件），
     * 顺便把「点了窗口外」转成回调。
     */
    public static void enableTouchFocus(View root, Runnable onOutside) {
        if (root == null) return;
        root.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_OUTSIDE) {
                if (onOutside != null) {
                    onOutside.run();
                    return true;
                }
                return false;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                View hit = find(v.getRootView(), event.getRawX(), event.getRawY());
                if (hit != null && !hit.isFocused()) hit.requestFocusFromTouch();
            }
            return false;
        });
    }

    /** 处理 hover：把焦点挪到鼠标下面的可聚焦控件上。返回 true 表示本次事件已被消费。 */
    public static boolean hover(View root, MotionEvent event) {
        if (root == null || event == null) return false;
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_HOVER_MOVE && action != MotionEvent.ACTION_HOVER_ENTER) return false;
        View target = find(root, event.getRawX(), event.getRawY());
        if (target == null || target.isFocused()) return false;
        // 触摸过一次后系统进了 touch mode（触摸优化还会关掉 focusableInTouchMode），
        // 这时普通 requestFocus 会失败，用 requestFocusFromTouch 顺带退出 touch mode。
        return target.requestFocus() || target.requestFocusFromTouch();
    }

    /** 命中测试：先找最上层的子 view，找到可聚焦的就返回，找不到再退回自身。 */
    private static View find(View view, float rawX, float rawY) {
        if (view == null || view.getVisibility() != View.VISIBLE || view.getWidth() <= 0 || view.getHeight() <= 0) return null;
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        float x = rawX - location[0];
        float y = rawY - location[1];
        if (x < 0 || y < 0 || x >= view.getWidth() || y >= view.getHeight()) return null;
        if (view instanceof ViewGroup group) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View found = find(group.getChildAt(i), rawX, rawY);
                if (found != null) return found;
            }
        }
        return view.isFocusable() && view.isEnabled() ? view : null;
    }
}
