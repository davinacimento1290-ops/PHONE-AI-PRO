package com.phoneaipro.phoneuse

import com.phoneaipro.phoneuse.engine.Bounds

/** A visible, numbered accessibility element to outline on a captured screenshot. */
data class ScreenMark(val index: Int, val bounds: Bounds)
