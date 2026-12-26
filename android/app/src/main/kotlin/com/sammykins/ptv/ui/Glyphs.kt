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

private const val STAR = "M12 4l2.500 5.200 5.700.8-4.100 4 1 5.700-5.100-2.700-5.100 2.700 1-5.700-4.100-4 5.700-.8z"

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

    val Settings = solid(
        "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59" +
        "-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.2" +
        "4-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.6" +
        "4.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.2" +
        "4.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22" +
        ".07-.47-.12-.61l-2.01-1.58zM12 15.600c-1.980 0-3.600-1.620-3.600-3.600s1.620-3.600 3.600-3.600 3.600 1.620 3.600 3.600-1.620 3.600-3.600 3.600z",
        size = 24f,
    )

    val Following = solid("M12 22c1.100 0 2-.9 2-2h-4c0 1.100.9 2 2 2zm6-6v-5c0-3.070-1.630-5.640-4.500-6.320V4c0-.83-.67-1.500-1.500-1.500s-1.500.67-1.500 1.500v.68C7.640 5.360 6 7.920 6 11v5l-2 2v1h16v-1l-2-2z", size = 24f)

    val Follow = solid(
        "M12 22c1.100 0 2-.9 2-2h-4c0 1.100.9 2 2 2zm6-6v-5c0-3.070-1.630-5.640-4.500-6.320V4c0-.83-.67-1.500-1.500-1.500s-1.500.67-1.500 1.500v.68C7.640 5.360 6 7.920 6 11v5" +
        "l-2 2v1h16v-1l-2-2zm-2 1H8v-6c0-2.480 1.510-4.500 4-4.500s4 2.020 4 4.500v6z",
        size = 24f,
    )

    val Live = stroked("M1.5 9.5h.01M1.5 5.5a4 4 0 0 1 4 4M1.5 1.5a8 8 0 0 1 8 8", size = 11f, width = 1.6f)
    val Back = stroked("M19 12H5M11 18l-6-6 6-6", size = 24f, width = 2f)
    val Search = stroked("M17 10.500a6.500 6.500 0 1 1-13 0a6.500 6.500 0 1 1 13 0zM15.500 15.500l5 5", size = 24f, width = 2.2f)
    val Recent = stroked("M20.500 12a8.500 8.500 0 1 1-17 0a8.500 8.500 0 1 1 17 0zM12 7.500V12l3 2", size = 24f, width = 2f)
    val Home = stroked("M4 11l8-7 8 7v9h-5.500v-6h-5v6H4z", size = 24f, width = 2f)
    val Work = stroked("M4 8h16v11H4zM9 8V5h6v3M4 13h16", size = 24f, width = 2f)
    val Address = stroked("M12 21s6.500-6.200 6.500-11a6.500 6.500 0 0 0-13 0c0 4.800 6.500 11 6.500 11zM12 12.300a2.300 2.300 0 1 0 0-4.600 2.300 2.300 0 0 0 0 4.600z", size = 24f, width = 2f)
    val Here = stroked("M12 5a7 7 0 1 0 0 14a7 7 0 0 0 0-14zM12 2v3M12 19v3M2 12h3M19 12h3", size = 24f, width = 2f)
    val Stop = stroked("M7 4h10v9H7zM12 13v7", size = 24f, width = 2f)
    val Remove = stroked("M6 6l12 12M18 6L6 18", size = 24f, width = 2f)
    val Star = stroked(STAR, size = 24f, width = 2f)
    val Starred = stroked(STAR, size = 24f, width = 2f, filled = true)
    val Done = stroked("M32 49l11 11 22-23", size = 96f, width = 7f)
    val Turn = stroked("M7 7h12M15 3l4 4-4 4M17 17H5M9 13l-4 4 4 4", size = 24f, width = 2f)

    fun of(kind: Kind) =
        when (kind) {
            Kind.Train -> Train
            Kind.Tram -> Tram
            Kind.Bus, Kind.Coach -> Bus
        }

    private fun solid(
        path: String,
        size: Float = 16f,
    ) = ImageVector
        .Builder(defaultWidth = size.dp, defaultHeight = size.dp, viewportWidth = size, viewportHeight = size)
        .addPath(addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black))
        .build()

    private fun stroked(
        path: String,
        size: Float,
        width: Float,
        filled: Boolean = false,
    ) = ImageVector
        .Builder(defaultWidth = size.dp, defaultHeight = size.dp, viewportWidth = size, viewportHeight = size)
        .addPath(
            addPathNodes(path),
            fill = if (filled) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
