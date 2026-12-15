package com.unioncnc.laserguide

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.*

data class ProcessResult(
    val displayBitmap: Bitmap,
    val maskBitmap: Bitmap,
    val liveText: String,
    val justCentered: Boolean
)

class LaserProcessor {
    companion object {
        const val W = 960
        const val H = 720
        private const val V_MIN = 80.0
    }

    private val kernel by lazy {
        Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
    }
    private var wasCentered = false

    fun process(rgbaInput: Mat, s: LaserSettings): ProcessResult {
        val frame = Mat()
        Imgproc.resize(rgbaInput, frame, Size(W.toDouble(), H.toDouble()))

        val bgr = Mat()
        Imgproc.cvtColor(frame, bgr, Imgproc.COLOR_RGBA2BGR)

        val cxOrig = s.centerX
        val cyOrig = s.centerY
        val tolOrig = s.centerTol
        val roiROrig = s.roiRadius

        val zoomActive = s.enlargeCircle
        val zoomFactor = if (zoomActive) 2.0 else 1.0

        val cx: Int
        val cy: Int
        val roiR: Int
        val tol: Int

        if (zoomActive) {
            val cropW = (W / zoomFactor).toInt()
            val cropH = (H / zoomFactor).toInt()
            val x1 = max(0, min(W - cropW, (cxOrig - cropW / 2.0).toInt()))
            val y1 = max(0, min(H - cropH, (cyOrig - cropH / 2.0).toInt()))
            val cropped = Mat(bgr, Rect(x1, y1, cropW, cropH)).clone()
            Imgproc.resize(cropped, bgr, Size(W.toDouble(), H.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            cropped.release()

            cx = ((cxOrig - x1) * W.toDouble() / cropW).toInt()
            cy = ((cyOrig - y1) * H.toDouble() / cropH).toInt()
            roiR = (roiROrig * zoomFactor).toInt()
            tol = (tolOrig * zoomFactor).toInt()
        } else {
            cx = cxOrig
            cy = cyOrig
            roiR = roiROrig
            tol = tolOrig
        }

        val hsv = Mat()
        Imgproc.cvtColor(bgr, hsv, Imgproc.COLOR_BGR2HSV)

        val mask = maskHsv(hsv, s.sMin.toDouble())
        val roi = Mat.zeros(mask.size(), CvType.CV_8UC1)
        Imgproc.circle(roi, Point(cx.toDouble(), cy.toDouble()), roiR, Scalar(255.0), -1)
        Core.bitwise_and(mask, roi, mask)
        roi.release()

        // Center markers
        val roiColor = if (zoomActive) Scalar(255.0, 200.0, 0.0) else Scalar(180.0, 180.0, 60.0)
        val roiThickness = if (zoomActive) 2 else 1
        Imgproc.circle(bgr, Point(cx.toDouble(), cy.toDouble()), roiR, roiColor, roiThickness, Imgproc.LINE_AA)
        Imgproc.circle(bgr, Point(cx.toDouble(), cy.toDouble()), tol, Scalar(255.0, 255.0, 0.0), 2, Imgproc.LINE_AA)
        Imgproc.drawMarker(bgr, Point(cx.toDouble(), cy.toDouble()), Scalar(255.0, 255.0, 0.0), Imgproc.MARKER_CROSS, 15, 1)

        if (zoomActive) {
            Imgproc.putText(bgr, "ZOOM ${zoomFactor.toInt()}x", Point(10.0, 60.0),
                Imgproc.FONT_HERSHEY_SIMPLEX, 0.8, Scalar(255.0, 200.0, 0.0), 2, Imgproc.LINE_AA)
        }

        val (det, stats) = findBeam(mask, hsv, s, zoomFactor)
        val (nTotal, nArea, nShape) = stats
        var justCentered = false
        val liveText: String
        val modeTxt = if (s.useWhiteCore) "White+Red" else "Red only"
        val zoomTxt = if (zoomActive) " (Zoom ${zoomFactor.toInt()}x)" else ""

        if (det != null) {
            val (bx, by, contour, area, coreFound, coverage) = det
            val bi = Point(bx.roundToInt().toDouble(), by.roundToInt().toDouble())
            val ex = bx - cx
            val ey = by - cy
            val dist = hypot(ex, ey)
            val centered = dist <= tol

            if (centered && !wasCentered) {
                justCentered = true
            }
            wasCentered = centered

            val color = if (centered) Scalar(0.0, 220.0, 0.0) else Scalar(0.0, 60.0, 255.0)
            Imgproc.drawContours(bgr, listOf(contour), -1, color, 1)

            val pt2f = MatOfPoint2f(*contour.toArray())
            val centerOut = Point()
            val radiusOut = FloatArray(1)
            Imgproc.minEnclosingCircle(pt2f, centerOut, radiusOut)
            pt2f.release()
            Imgproc.circle(bgr, centerOut, radiusOut[0].toInt() + 4, color, 2, Imgproc.LINE_AA)
            Imgproc.circle(bgr, bi, 3, color, -1)

            if (s.useWhiteCore && coreFound) {
                Imgproc.circle(bgr, bi, 5, Scalar(255.0, 255.0, 255.0), 2, Imgproc.LINE_AA)
                Imgproc.circle(bgr, bi, 2, Scalar(255.0, 255.0, 255.0), -1, Imgproc.LINE_AA)
                val haloVisualR = (s.haloRMax * zoomFactor).toInt()
                Imgproc.circle(bgr, bi, haloVisualR, Scalar(0.0, 220.0, 0.0), 1, Imgproc.LINE_AA)
                Imgproc.putText(bgr, "Halo ${coverage.toInt()}%",
                    Point(bi.x + 10, bi.y - 10),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 0.45, Scalar(0.0, 220.0, 0.0), 1, Imgproc.LINE_AA)
            }

            if (!centered) {
                Imgproc.arrowedLine(bgr, bi, Point(cx.toDouble(), cy.toDouble()),
                    Scalar(0.0, 200.0, 255.0), 2, Imgproc.LINE_AA, 0, 0.20)
            }

            // HUD
            val hudW = 480
            val hudH = 100
            val hudX = (W - hudW) / 2
            val hudY = H - hudH - 10
            val overlay = bgr.clone()
            Imgproc.rectangle(overlay, Point(hudX.toDouble(), hudY.toDouble()),
                Point((hudX + hudW).toDouble(), (hudY + hudH).toDouble()),
                Scalar(20.0, 20.0, 20.0), -1)
            Core.addWeighted(overlay, 0.88, bgr, 0.12, 0.0, bgr)
            overlay.release()
            Imgproc.rectangle(bgr, Point(hudX.toDouble(), hudY.toDouble()),
                Point((hudX + hudW).toDouble(), (hudY + hudH).toDouble()),
                Scalar(120.0, 120.0, 120.0), 1)

            if (centered) {
                Imgproc.putText(bgr, "CENTERED", Point((hudX + 110).toDouble(), (hudY + 65).toDouble()),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 1.4, Scalar(0.0, 220.0, 0.0), 3, Imgproc.LINE_AA)
                Imgproc.putText(bgr, "OK", Point((hudX + 380).toDouble(), (hudY + 65).toDouble()),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 1.0, Scalar(0.0, 220.0, 0.0), 2, Imgproc.LINE_AA)
            } else {
                Imgproc.putText(bgr, "NOT CENTERED", Point((hudX + 115).toDouble(), (hudY + 42).toDouble()),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 0.9, Scalar(0.0, 60.0, 255.0), 2, Imgproc.LINE_AA)
                val dir = buildString {
                    if (ex < -tol) append("LEFT ") else if (ex > tol) append("RIGHT ")
                    if (ey < -tol) append("UP ") else if (ey > tol) append("DOWN ")
                }.trim()
                Imgproc.putText(bgr, "$dir  |  ${"%.1f".format(dist)} px",
                    Point((hudX + 80).toDouble(), (hudY + 80).toDouble()),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 0.7, Scalar(0.0, 200.0, 255.0), 2, Imgproc.LINE_AA)
            }

            val coreTxt = if (coreFound) "✓ white + halo ${coverage.toInt()}%" else "✗ red only"
            val blobsLbl = if (s.lang == "ar") "النقاط" else "Blobs"
            liveText = "Mode: $modeTxt\n" +
                "dx  : ${"%+.1f".format(ex)} px\n" +
                "dy  : ${"%+.1f".format(ey)} px\n" +
                "Dist: ${"%.1f".format(dist)} px\n" +
                "Area: ${area.toInt()} px²\n" +
                "ROI : $roiR px$zoomTxt\n" +
                "Core: $coreTxt\n" +
                "$blobsLbl: $nTotal  (✓ $nArea | ✗ $nShape)"
        } else {
            wasCentered = false
            Imgproc.putText(bgr, "NO LASER IN ROI", Point(10.0, 28.0),
                Imgproc.FONT_HERSHEY_SIMPLEX, 0.7, Scalar(0.0, 60.0, 255.0), 2, Imgproc.LINE_AA)
            val noLaser = if (s.lang == "ar") "لا يوجد ليزر داخل ROI" else "No laser in ROI"
            val blobsLbl = if (s.lang == "ar") "النقاط" else "Blobs"
            liveText = "Mode: $modeTxt\n$noLaser\nROI : $roiR px$zoomTxt\n$blobsLbl: $nTotal  (✓ $nArea | ✗ $nShape)"
        }

        Imgproc.putText(bgr, "union |  01093087546", Point(10.0, (H - 10).toDouble()),
            Imgproc.FONT_HERSHEY_SIMPLEX, 0.45, Scalar(150.0, 150.0, 150.0), 1, Imgproc.LINE_AA)

        val rgbaOut = Mat()
        Imgproc.cvtColor(bgr, rgbaOut, Imgproc.COLOR_BGR2RGBA)
        val dispBmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(rgbaOut, dispBmp)

        val maskSmall = Mat()
        Imgproc.resize(mask, maskSmall, Size(160.0, 120.0))
        val maskRgba = Mat()
        Imgproc.cvtColor(maskSmall, maskRgba, Imgproc.COLOR_GRAY2RGBA)
        val maskBmp = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(maskRgba, maskBmp)

        frame.release()
        bgr.release()
        hsv.release()
        mask.release()
        rgbaOut.release()
        maskSmall.release()
        maskRgba.release()

        return ProcessResult(dispBmp, maskBmp, liveText, justCentered)
    }

    private fun maskHsv(hsv: Mat, sMin: Double): Mat {
        val m1 = Mat()
        val m2 = Mat()
        val m = Mat()
        Core.inRange(hsv, Scalar(0.0, sMin, V_MIN), Scalar(12.0, 255.0, 255.0), m1)
        Core.inRange(hsv, Scalar(168.0, sMin, V_MIN), Scalar(180.0, 255.0, 255.0), m2)
        Core.bitwise_or(m1, m2, m)
        m1.release()
        m2.release()
        Imgproc.GaussianBlur(m, m, Size(5.0, 5.0), 0.0)
        Imgproc.morphologyEx(m, m, Imgproc.MORPH_OPEN, kernel)
        Imgproc.morphologyEx(m, m, Imgproc.MORPH_CLOSE, kernel)
        return m
    }

    private fun maskWhite(hsv: Mat, s: LaserSettings): Mat {
        val m = Mat()
        Core.inRange(
            hsv,
            Scalar(0.0, 0.0, s.whiteMin.toDouble()),
            Scalar(180.0, s.whiteSMax.toDouble(), 255.0),
            m
        )
        Imgproc.GaussianBlur(m, m, Size(3.0, 3.0), 0.0)
        Imgproc.morphologyEx(m, m, Imgproc.MORPH_OPEN, kernel, Point(-1.0, -1.0), 1)
        Imgproc.morphologyEx(m, m, Imgproc.MORPH_CLOSE, kernel, Point(-1.0, -1.0), 2)
        return m
    }

    private fun verifyLaserHalo(
        redMask: Mat, cx: Double, cy: Double, s: LaserSettings, zoom: Double
    ): Pair<Boolean, Double> {
        val hh = redMask.rows()
        val ww = redMask.cols()
        val rIn = (s.haloRMin * zoom).toInt()
        val rOut = (s.haloRMax * zoom).toInt()
        val need = s.haloCoverage.toDouble()
        if (rOut <= rIn) return false to 0.0

        val buf = ByteArray(hh * ww)
        redMask.get(0, 0, buf)

        val nDirs = 120
        var hits = 0
        for (i in 0 until nDirs) {
            val theta = (2.0 * PI * i) / nDirs
            val dx = cos(theta)
            val dy = sin(theta)
            var found = false
            for (r in rIn..rOut) {
                val x = (cx + dx * r).roundToInt()
                val y = (cy + dy * r).roundToInt()
                if (x in 0 until ww && y in 0 until hh) {
                    if ((buf[y * ww + x].toInt() and 0xFF) > 0) {
                        found = true
                        break
                    }
                }
            }
            if (found) hits++
        }
        val coverage = 100.0 * hits / nDirs
        return (coverage >= need) to coverage
    }

    private data class BeamDetection(
        val bx: Double,
        val by: Double,
        val contour: MatOfPoint,
        val area: Double,
        val coreFound: Boolean,
        val coverage: Double
    )

    private fun findBeam(
        maskRed: Mat, hsv: Mat, s: LaserSettings, zoom: Double
    ): Pair<BeamDetection?, Triple<Int, Int, Int>> {
        val cnts = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(maskRed.clone(), cnts, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        hierarchy.release()
        if (cnts.isEmpty()) return null to Triple(0, 0, 0)

        val areaMin = s.minArea * zoom * zoom
        val aspectMin = s.aspectMin.toDouble()
        val filt = s.filterShape
        val nTotal = cnts.size
        var nArea = 0
        var nShape = 0
        var best: MatOfPoint? = null
        var bestArea = 0.0

        for (c in cnts) {
            val a = Imgproc.contourArea(c)
            if (a < areaMin) continue
            nArea++
            if (filt) {
                val rect = Imgproc.boundingRect(c)
                if (rect.width == 0 || rect.height == 0) continue
                val ratio = min(rect.width, rect.height).toDouble() / max(rect.width, rect.height).toDouble()
                if (ratio < aspectMin) {
                    nShape++
                    continue
                }
            }
            if (a > bestArea) {
                bestArea = a
                best = c
            }
        }

        if (best == null) return null to Triple(nTotal, nArea, nShape)

        val m = Imgproc.moments(best)
        if (m.m00 == 0.0) return null to Triple(nTotal, nArea, nShape)
        val redCx = m.m10 / m.m00
        val redCy = m.m01 / m.m00

        if (s.useWhiteCore) {
            val white = maskWhite(hsv, s)
            val redBin = Mat.zeros(maskRed.size(), CvType.CV_8UC1)
            Imgproc.drawContours(redBin, listOf(best), -1, Scalar(255.0), -1)
            val whiteInRed = Mat()
            Core.bitwise_and(white, redBin, whiteInRed)

            val wcnts = ArrayList<MatOfPoint>()
            val wh = Mat()
            Imgproc.findContours(whiteInRed, wcnts, wh, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            wh.release()
            white.release()
            redBin.release()
            whiteInRed.release()

            val minWhiteArea = 5.0 * zoom * zoom
            val sorted = wcnts.sortedByDescending { Imgproc.contourArea(it) }
            for (wc in sorted) {
                val warea = Imgproc.contourArea(wc)
                if (warea < minWhiteArea) continue
                val wc2f = MatOfPoint2f(*wc.toArray())
                val perim = Imgproc.arcLength(wc2f, true)
                wc2f.release()
                if (perim < 1.0) continue
                val circularity = 4.0 * PI * warea / (perim * perim)
                if (circularity < 0.35) continue

                val mw = Imgproc.moments(wc)
                if (mw.m00 == 0.0) continue
                val wx = mw.m10 / mw.m00
                val wy = mw.m01 / mw.m00

                val (ok, coverage) = verifyLaserHalo(maskRed, wx, wy, s, zoom)
                if (ok) {
                    return BeamDetection(wx, wy, best, bestArea, true, coverage) to Triple(nTotal, nArea, nShape)
                }
            }
        }

        return BeamDetection(redCx, redCy, best, bestArea, false, 0.0) to Triple(nTotal, nArea, nShape)
    }
}
