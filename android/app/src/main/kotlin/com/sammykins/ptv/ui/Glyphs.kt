package com.sammykins.ptv.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Kind

object Glyphs {
    private val Train = solid(
        "M5 .8h6A3 3 0 0 1 14 3.800v6.400a3 3 0 0 1-3 3H5a3 3 0 0 1-3-3V3.800A3 3 0 0 1 5 .8zM4.200 3.600v3.800h7.600V3" +
        ".600zM5.200 9.100a1.100 1.100 0 1 0 0 2.200a1.100 1.100 0 0 0 0-2.200zM10.800 9.100a1.100 1.100 0 1 0 0 2.200a" +
        "1.100 1.100 0 0 0 0-2.200zM4.300 13.900h2l-1.100 1.900h-2.200zM9.700 13.900h2l1.300 1.900h-2.200z",
    )

    private val Tram = solid(
        "M4.600 0h5.200v1.100H8.900l1.900 1.500L8.900 4.100h4.300a1.600 1.600 0 0 1 1.500 1.100L16 9.300v2.400a1 1 0 0 " +
        "1-1 1h-1.500a1.750 1.750 0 0 1-3.400 0H5.900a1.750 1.750 0 0 1-3.400 0H1a1 1 0 0 1-1-1V9.300l1.300-4.100a1.600" +
        " 1.600 0 0 1 1.500-1.100h4.200l2-1.500-1.900-1.500H4.600zM2.900 5.700L1.900 8.900h3.200V5.700zM6.300 5.700v3.2" +
        "00h3.400V5.700zM10.900 5.700v3.200h3.200l-1-3.200zM0 14.900h16v1.100H0z",
    )

    private val Bus = solid(
        "M2 2.200h11.500a2 2 0 0 1 2 1.700l.5 4.400v3.200a1 1 0 0 1-1 1h-.6a2.600 2.600 0 0 0-5.100 0H6.700a2.600 2.600" +
        " 0 0 0-5.100 0H1a1 1 0 0 1-1-1V4.200a2 2 0 0 1 2-2zM1.700 4.200v3.300h3.100V4.200zM6.300 4.200v3.300h3.100V4.2" +
        "00zM10.900 4.200v3.300h3.300l-.4-3.300zM4.150 11.300a1.800 1.800 0 1 0 0 3.600a1.800 1.800 0 0 0 0-3.600zM11.8" +
        "50 11.300a1.800 1.800 0 1 0 0 3.600a1.800 1.800 0 0 0 0-3.600z",
    )

    val Live = stroked("M1.5 9.5h.01M1.5 5.5a4 4 0 0 1 4 4M1.5 1.5a8 8 0 0 1 8 8", size = 11f, width = 1.6f)
    val Back = stroked("M19 12H5M11 18l-6-6 6-6", size = 24f, width = 2f)
    val Search = stroked("M17 10.500a6.500 6.500 0 1 1-13 0a6.500 6.500 0 1 1 13 0zM15.500 15.500l5 5", size = 24f, width = 2.2f)
    val Recent = stroked("M20.500 12a8.500 8.500 0 1 1-17 0a8.500 8.500 0 1 1 17 0zM12 7.500V12l3 2", size = 24f, width = 2f)
    val Done = stroked("M32 49l11 11 22-23", size = 96f, width = 7f)
    val Turn = stroked("M7 7h12M15 3l4 4-4 4M17 17H5M9 13l-4 4 4 4", size = 24f, width = 2f)

    fun of(kind: Kind) =
        when (kind) {
            Kind.Train -> Train
            Kind.Tram -> Tram
            Kind.Bus, Kind.Coach -> Bus
        }

    private fun solid(path: String) =
        ImageVector
            .Builder(defaultWidth = 14.dp, defaultHeight = 14.dp, viewportWidth = 16f, viewportHeight = 16f)
            .addPath(addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black))
            .build()

    private fun stroked(
        path: String,
        size: Float,
        width: Float,
    ) = ImageVector
        .Builder(defaultWidth = size.dp, defaultHeight = size.dp, viewportWidth = size, viewportHeight = size)
        .addPath(
            addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
