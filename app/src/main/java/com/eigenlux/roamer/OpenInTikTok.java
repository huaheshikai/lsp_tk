package com.eigenlux.roamer;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

import com.golda.patchertiktok.TiktokPatchBridge;

/**
 * Headless trampoline invoked from LSPosed Manager's "Module Settings" button.
 * Opens the embedded Chinese settings screen directly inside TikTok without a desktop icon.
 */
public final class OpenInTikTok extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!TiktokPatchBridge.openSettings(this)) {
            Toast.makeText(this, R.string.tiktok_not_installed, Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
