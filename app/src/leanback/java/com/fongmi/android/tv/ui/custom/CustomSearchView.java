package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * 搜索输入框。
 * <p>
 * 原先 onFocusChanged 里会 startAnimation(flicker) 做「呼吸」动效，电视上看就是整个输入框
 * 一直在闪；按要求搜索框和文字都不许闪，这里把动效整个去掉，只保留 EditText 本体行为。
 * 光标也在 SearchActivity 里关掉（setCursorVisible(false)），否则光标闪烁同样算「闪」。
 */
public class CustomSearchView extends CustomEditText {

    public CustomSearchView(@NonNull Context context) {
        super(context);
    }

    public CustomSearchView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }
}
