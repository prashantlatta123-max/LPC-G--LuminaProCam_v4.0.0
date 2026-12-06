package com.luminapro.cam.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import com.luminapro.cam.model.LensInfo

object LensManager {

    fun discoverBackLenses(context: Context): List<LensInfo> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val lenses = mutableListOf<LensInfo>()
        var mainId = "0"
        var mainFocal = 4.0f
        val backCandidates = mutableListOf<Pair<String, Float>>()

        try {
            for (id in manager.cameraIdList) {
                val chars = manager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    val focals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    val focal = focals?.firstOrNull() ?: 4.0f
                    backCandidates.add(Pair(id, focal))
                }
            }
        } catch (_: Exception) {}

        if (backCandidates.isNotEmpty()) {
            mainId = backCandidates.first().first
            mainFocal = backCandidates.first().second
        }

        val ultraWide = backCandidates.drop(1).minByOrNull { it.second }
        if (ultraWide != null && ultraWide.second < mainFocal * 0.78f) {
            lenses.add(LensInfo(".5", ultraWide.first, 1.0f, isUltraWide = true))
        }

        val macroCandidate = backCandidates.drop(1).firstOrNull { cand ->
            cand.first != ultraWide?.first && try {
                val c = manager.getCameraCharacteristics(cand.first)
                val minFocus = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                minFocus >= 8f
            } catch (_: Exception) { false }
        }
        if (macroCandidate != null) {
            lenses.add(0, LensInfo("M", macroCandidate.first, 1.0f, isMacro = true))
        }

        lenses.add(LensInfo("1x", mainId, 1.0f))
        lenses.add(LensInfo("2", mainId, 2.0f))
        lenses.add(LensInfo("3", mainId, 3.0f))
        lenses.add(LensInfo("5", mainId, 5.0f))

        return lenses
    }

    fun findFrontCameraId(context: Context): String? {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_FRONT
            }
        } catch (_: Exception) { null }
    }
}
