package com.ahido.sdk.util

import android.content.Context
import android.content.SharedPreferences

object AhidoPreferenceUtils {
    private const val PREF_NAME = "ahido_sdk_pref"
    private const val KEY_INSTALL_TIME = "KEY_INSTALL_TIME"
    private const val KEY_TOTAL_REVENUE = "KEY_TOTAL_REVENUE"
    private const val KEY_THRESHOLD_REVENUE = "KEY_THRESHOLD_REVENUE"
    private const val KEY_PUSHED_3_DAY = "KEY_PUSHED_3_DAY"
    private const val KEY_PUSHED_7_DAY = "KEY_PUSHED_7_DAY"
    private const val KEY_ADS_DISABLED = "KEY_ADS_DISABLED"

    private lateinit var preferences: SharedPreferences

    fun init(context: Context) {
        preferences = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (getInstallTime() == 0L) {
            preferences.edit().putLong(KEY_INSTALL_TIME, System.currentTimeMillis()).apply()
        }
    }

    fun getInstallTime(): Long = preferences.getLong(KEY_INSTALL_TIME, 0L)

    fun getTotalRevenue(): Float = preferences.getFloat(KEY_TOTAL_REVENUE, 0f)

    @Synchronized
    fun addTotalRevenue(revenue: Float) {
        preferences.edit().putFloat(KEY_TOTAL_REVENUE, getTotalRevenue() + revenue).apply()
    }

    fun getThresholdRevenue(): Float = preferences.getFloat(KEY_THRESHOLD_REVENUE, 0f)

    @Synchronized
    fun addThresholdRevenue(revenue: Float) {
        preferences.edit().putFloat(KEY_THRESHOLD_REVENUE, getThresholdRevenue() + revenue).apply()
    }

    @Synchronized
    fun resetThresholdRevenue() {
        preferences.edit().putFloat(KEY_THRESHOLD_REVENUE, 0f).apply()
    }

    fun isPushed3Day(): Boolean = preferences.getBoolean(KEY_PUSHED_3_DAY, false)

    fun setPushed3Day(pushed: Boolean) {
        preferences.edit().putBoolean(KEY_PUSHED_3_DAY, pushed).apply()
    }

    fun isPushed7Day(): Boolean = preferences.getBoolean(KEY_PUSHED_7_DAY, false)

    fun setPushed7Day(pushed: Boolean) {
        preferences.edit().putBoolean(KEY_PUSHED_7_DAY, pushed).apply()
    }

    fun isAdsDisabled(): Boolean = preferences.getBoolean(KEY_ADS_DISABLED, false)

    fun setAdsDisabled(disabled: Boolean) {
        preferences.edit().putBoolean(KEY_ADS_DISABLED, disabled).apply()
    }
}
