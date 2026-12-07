/*
 * Copyright 2020 RethinkDNS and its authors
 * Modifications Copyright 2026 hidefbi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.animation

import android.graphics.Camera
import android.view.animation.Animation
import android.view.animation.Transformation

// Code adopted from below link
// github.com/guardianproject/orbot/blob/ce3f265/appcore/src/main/java/org/torproject/android/core/ui/Rotate3dAnimation.kt

class Rotate3dAnimation
(
    private val mFromDegrees: Float,
    private val mToDegrees: Float,
    private val mCenterX: Float,
    private val mCenterY: Float,
    private val mDepthZ: Float,
    private val mReverse: Boolean
) : Animation() {
    private lateinit var mCamera: Camera

    override fun initialize(width: Int, height: Int, parentWidth: Int, parentHeight: Int) {
        super.initialize(width, height, parentWidth, parentHeight)
        mCamera = Camera()
    }

    override fun applyTransformation(interpolatedTime: Float, t: Transformation) {
        val degrees = mFromDegrees + (mToDegrees - mFromDegrees) * interpolatedTime
        with(mCamera) {
            save()
            if (mReverse) translate(0.0f, 0.0f, mDepthZ * interpolatedTime)
            else translate(0.0f, 0.0f, mDepthZ * (1.0f - interpolatedTime))
            rotateY(degrees)
            getMatrix(t.matrix)
            restore()
        }
        t.matrix.preTranslate(-mCenterX, -mCenterY)
        t.matrix.postTranslate(mCenterX, mCenterY)
    }
}
