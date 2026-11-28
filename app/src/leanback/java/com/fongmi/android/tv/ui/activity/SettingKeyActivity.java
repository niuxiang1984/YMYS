package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivitySettingKeyBinding;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.dialog.ChoiceDialog;
import com.fongmi.android.tv.utils.ResUtil;

/**
 * 播放按键（对齐 5.5.6-261124 的 activity_setting_key：标题 + 控制栏一行）
 */
public class SettingKeyActivity extends BaseActivity {

    private ActivitySettingKeyBinding mBinding;
    private String[] controlKey;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingKeyActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingKeyBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        controlKey = ResUtil.getStringArray(R.array.select_control_key);
        mBinding.controlKey.requestFocus();
        setText();
    }

    @Override
    protected void initEvent() {
        mBinding.controlKey.setOnClickListener(this::onControlKey);
    }

    private void setText() {
        int index = PlayerSetting.isControlKeyMenu() ? 0 : 1;
        mBinding.controlKeyText.setText(controlKey[Math.max(0, Math.min(index, controlKey.length - 1))]);
    }

    private void onControlKey(android.view.View view) {
        int index = PlayerSetting.isControlKeyMenu() ? 0 : 1;
        ChoiceDialog.showSingle(this, R.string.setting_key_control, controlKey, index, which -> {
            PlayerSetting.putControlKeyMenu(which == 0);
            setText();
        });
    }
}
