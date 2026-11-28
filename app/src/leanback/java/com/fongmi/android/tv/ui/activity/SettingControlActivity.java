package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.ActivitySettingControlBinding;
import com.fongmi.android.tv.ui.adapter.PlayerButtonAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;

/**
 * 播放按钮（对齐 5.5.6-261124 的 activity_setting_control：标题 + 控制栏键位表）
 */
public class SettingControlActivity extends BaseActivity {

    private ActivitySettingControlBinding mBinding;
    private PlayerButtonAdapter adapter;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingControlActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingControlBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        adapter = new PlayerButtonAdapter(mBinding.recycler, null);
        mBinding.recycler.setLayoutManager(new LinearLayoutManager(this));
        mBinding.recycler.setItemAnimator(null);
        mBinding.recycler.setAdapter(adapter);
        adapter.reload();
        mBinding.recycler.post(adapter::focusFirst);
    }
}
