package com.sinjunyoung.omega.coresetting

import android.content.Context
import android.widget.Toast
import com.sinjunyoung.omega.R

// Turning auto save on warns that it weighs on demanding cores: the save state written on exit
// (a whole-system serialization on 3DS, Vita…) holds up the exit and the next game's start.
object AutoSaveNotice {
    fun onChanged(context: Context, setting: CoreSetting, value: String?) {
        if (setting == CoreSetting.AutoSaveState && value == CoreSetting.ON) {
            Toast.makeText(context, R.string.auto_save_heavy_warning, Toast.LENGTH_LONG).show()
        }
    }
}
