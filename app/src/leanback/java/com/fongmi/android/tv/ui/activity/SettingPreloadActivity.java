package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivitySettingPreloadBinding;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.dialog.NumberDialog;

/**
 * 预载设置（对齐 5.5.6-261124 的 activity_setting_preload：预载 / 预载下一集 / 解码预热 / 下一集提示 / 并发 / 配额 / 单次时长）
 */
public class SettingPreloadActivity extends BaseActivity {

    private ActivitySettingPreloadBinding mBinding;
    private static final int SIZE_STEP_MB = 128;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingPreloadActivity.class));
    }

    private String getSwitch(boolean value) {
        return getString(value ? R.string.setting_on : R.string.setting_off);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingPreloadBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mBinding.preload.requestFocus();
        setText();
    }

    @Override
    protected void initEvent() {
        mBinding.preload.setOnClickListener(this::onPreload);
        mBinding.preloadNext.setOnClickListener(this::onPreloadNext);
        mBinding.preloadDecoder.setOnClickListener(this::onPreloadDecoder);
        mBinding.preloadNotice.setOnClickListener(this::onPreloadNotice);
        mBinding.preloadThread.setOnClickListener(this::onThread);
        mBinding.preloadSize.setOnClickListener(this::onSize);
        mBinding.preloadTime.setOnClickListener(this::onTime);
    }

    private void setText() {
        mBinding.preloadText.setText(getSwitch(PreloadSetting.isPreload()));
        mBinding.preloadNextText.setText(getSwitch(PreloadSetting.isPreloadNext()));
        mBinding.preloadDecoderText.setText(getSwitch(PreloadSetting.isPreloadDecoder()));
        mBinding.preloadNoticeText.setText(getSwitch(PreloadSetting.isPreloadNotice()));
        mBinding.preloadThreadText.setText(getString(R.string.player_preload_threads_value, PreloadSetting.getPreloadThreads()));
        mBinding.preloadSizeText.setText(PreloadSetting.getPreloadSizeMb() + "MB");
        mBinding.preloadTimeText.setText(getString(R.string.player_preload_time_value, PreloadSetting.getPreloadTimeSeconds()));
    }

    private void onPreload(View view) {
        PreloadSetting.putPreload(!PreloadSetting.isPreload());
        setText();
    }

    private void onPreloadNext(View view) {
        PreloadSetting.putPreloadNext(!PreloadSetting.isPreloadNext());
        setText();
    }

    private void onPreloadDecoder(View view) {
        PreloadSetting.putPreloadDecoder(!PreloadSetting.isPreloadDecoder());
        setText();
    }

    private void onPreloadNotice(View view) {
        PreloadSetting.putPreloadNotice(!PreloadSetting.isPreloadNotice());
        setText();
    }

    private void onThread(View view) {
        NumberDialog.show(this, R.string.player_preload_threads,
                PreloadSetting.MIN_THREADS, PreloadSetting.MAX_THREADS, 1, PreloadSetting.getPreloadThreads(),
                getString(R.string.player_preload_threads_value), value -> {
                    PreloadSetting.putPreloadThreads(value);
                    setText();
                });
    }

    private void onSize(View view) {
        NumberDialog.show(this, R.string.player_preload_size,
                PreloadSetting.MIN_SIZE_MB, PreloadSetting.MAX_SIZE_MB, SIZE_STEP_MB, PreloadSetting.getPreloadSizeMb(),
                "%d MB", value -> {
                    PreloadSetting.putPreloadSizeMb(value);
                    setText();
                });
    }

    private void onTime(View view) {
        NumberDialog.show(this, R.string.player_preload_time,
                PreloadSetting.MIN_TIME_SECONDS, PreloadSetting.MAX_TIME_SECONDS, PreloadSetting.STEP_TIME_SECONDS, PreloadSetting.getPreloadTimeSeconds(),
                getString(R.string.player_preload_time_value), value -> {
                    PreloadSetting.putPreloadTimeSeconds(value);
                    setText();
                });
    }
}
