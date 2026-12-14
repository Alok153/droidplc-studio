package com.droidplc.studio

import android.app.Application

/**
 * Offline-first: no network, no external services. Kept as an Application hook
 * for future session persistence.
 */
class PlcApp : Application()
