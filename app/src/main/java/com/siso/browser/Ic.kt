package com.siso.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.util.AttributeSet
import androidx.core.graphics.PathParser

/**
 * Bộ icon nét mảnh (viền bo tròn, lưới 24x24) thay cho các ký tự dùng làm icon trong app.
 * Mọi TextView trong package này (lớp TextView ngay dưới) tự đổi ký tự icon thành hình vẽ,
 * icon lấy đúng màu chữ và cỡ chữ của TextView nên không phải sửa từng chỗ.
 */
object Ic {
    private class P(val d: String, val fill: Boolean)

    private val defs: Map<String, List<P>> = mapOf(
        "left" to listOf(P("M19 12H5", false), P("M9.5 7.5L5 12l4.5 4.5", false)),
        "right" to listOf(P("M5 12h14", false), P("M14.5 7.5L19 12l-4.5 4.5", false)),
        "up" to listOf(P("M12 19V5", false), P("M7.5 9.5L12 5l4.5 4.5", false)),
        "down" to listOf(P("M12 5v14", false), P("M7.5 14.5L12 19l4.5-4.5", false)),
        "ne" to listOf(P("M7 17L17 7", false), P("M9.5 7H17v7.5", false)),
        "se" to listOf(P("M7 7l10 10", false), P("M17 9.5V17H9.5", false)),
        "sw" to listOf(P("M17 7L7 17", false), P("M7 9.5V17h7.5", false)),
        "nw" to listOf(P("M17 17L7 7", false), P("M7 14.5V7h7.5", false)),
        "x" to listOf(P("M18 6L6 18", false), P("M6 6l12 12", false)),
        "check" to listOf(P("M20 6L9 17l-5-5", false)),
        "plus" to listOf(P("M12 5v14", false), P("M5 12h14", false)),
        "home" to listOf(P("M3 11.5L12 4l9 7.5", false), P("M5.5 10v10.5h13V10", false), P("M10 20.5V15h4v5.5", false)),
        "edit" to listOf(P("M16.5 3.5l4 4L8 20l-5 1 1-5z", false), P("M14 6l4 4", false)),
        "play" to listOf(P("M6 3l14 9-14 9z", false)),
        "playl" to listOf(P("M18 3L4 12l14 9z", false)),
        "pause" to listOf(P("M9 5v14", false), P("M15 5v14", false)),
        "dot" to listOf(P("M5.5 12a6.5 6.5 0 1 0 13.0 0a6.5 6.5 0 1 0 -13.0 0z", true)),
        "ring" to listOf(P("M5 12a7 7 0 1 0 14 0a7 7 0 1 0 -14 0z", false)),
        "stop" to listOf(P("M7.5 6h9.0a1.5 1.5 0 0 1 1.5 1.5v9.0a1.5 1.5 0 0 1 -1.5 1.5h-9.0a1.5 1.5 0 0 1 -1.5 -1.5v-9.0a1.5 1.5 0 0 1 1.5 -1.5z", false)),
        "dl" to listOf(P("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", false), P("M7 10l5 5 5-5", false), P("M12 15V3", false)),
        "ul" to listOf(P("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", false), P("M17 8l-5-5-5 5", false), P("M12 3v12", false)),
        "save" to listOf(P("M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11l5 5v11a2 2 0 0 1-2 2z", false), P("M17 21v-8H7v8", false), P("M7 3v5h8", false)),
        "folder" to listOf(P("M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z", false)),
        "contrast" to listOf(P("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", false), P("M12 2a10 10 0 0 1 0 20z", true)),
        "target" to listOf(P("M2.5 12a9.5 9.5 0 1 0 19.0 0a9.5 9.5 0 1 0 -19.0 0z", false), P("M8.5 12a3.5 3.5 0 1 0 7.0 0a3.5 3.5 0 1 0 -7.0 0z", true)),
        "cross" to listOf(P("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0z", false), P("M22 12h-4", false), P("M6 12H2", false), P("M12 6V2", false), P("M12 22v-4", false)),
        "menu" to listOf(P("M3 12h18", false), P("M3 6h18", false), P("M3 18h18", false)),
        "layout" to listOf(P("M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", false), P("M3 9h18", false), P("M9 21V9", false)),
        "grid" to listOf(P("M3 3h7v7H3z", false), P("M14 3h7v7h-7z", false), P("M14 14h7v7h-7z", false), P("M3 14h7v7H3z", false)),
        "card" to listOf(P("M3 4h18a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-18a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2z", false), P("M1 10h22", false)),
        "pin" to listOf(P("M12 17v5", false), P("M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z", false)),
        "mappin" to listOf(P("M12 21.5S5.5 15 5.5 10a6.5 6.5 0 0 1 13 0c0 5-6.5 11.5-6.5 11.5z", false), P("M9.5 10a2.5 2.5 0 1 0 5.0 0a2.5 2.5 0 1 0 -5.0 0z", false)),
        "layers" to listOf(P("M12 2L2 7l10 5 10-5z", false), P("M2 17l10 5 10-5", false), P("M2 12l10 5 10-5", false)),
        "bag" to listOf(P("M2 3h3l2.7 12.4a1 1 0 0 0 1 .8h9.6a1 1 0 0 0 1-.76L21 7H6", false), P("M8.2 20a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0z", false), P("M16.2 20a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0z", false)),
        "leaf" to listOf(P("M11 20A7 7 0 0 1 9.8 6.1C15.5 5 17 4.48 19 2c1 2 2 4.18 2 8 0 5.5-4.78 10-10 10z", false), P("M2 21c0-3 1.85-5.36 5.08-6C9.5 14.52 12 13 13 12", false)),
        "repeat" to listOf(P("M20 11a8 8 0 0 0-14.3-4.4", false), P("M4 4v3.5h3.5", false), P("M4 13a8 8 0 0 0 14.3 4.4", false), P("M20 20v-3.5h-3.5", false)),
        "music" to listOf(P("M9 18V5l12-2v13", false), P("M3 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", false), P("M15 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", false)),
        "vol" to listOf(P("M11 5L6 9H2v6h4l5 4z", false), P("M19.07 4.93a10 10 0 0 1 0 14.14", false), P("M15.54 8.46a5 5 0 0 1 0 7.07", false)),
        "mic" to listOf(P("M12 1a3 3 0 0 0-3 3v8a3 3 0 0 0 6 0V4a3 3 0 0 0-3-3z", false), P("M19 10v2a7 7 0 0 1-14 0v-2", false), P("M12 19v4", false), P("M8 23h8", false)),
        "users" to listOf(P("M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2", false), P("M5 7a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", false), P("M23 21v-2a4 4 0 0 0-3-3.87", false), P("M16 3.13a4 4 0 0 1 0 7.75", false)),
        "star" to listOf(P("M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01z", false)),
        "starf" to listOf(P("M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01z", true)),
        "gear" to listOf(P("M19.08 9.84 L21.48 10.50 L21.48 13.50 L19.08 14.16 L18.53 15.47 L19.77 17.64 L17.64 19.77 L15.47 18.53 L14.16 19.08 L13.50 21.48 L10.50 21.48 L9.84 19.08 L8.53 18.53 L6.36 19.77 L4.23 17.64 L5.47 15.47 L4.92 14.16 L2.52 13.50 L2.52 10.50 L4.92 9.84 L5.47 8.53 L4.23 6.36 L6.36 4.23 L8.53 5.47 L9.84 4.92 L10.50 2.52 L13.50 2.52 L14.16 4.92 L15.47 5.47 L17.64 4.23 L19.77 6.36 L18.53 8.53z", false), P("M8.8 12a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0z", false)),
        "zap" to listOf(P("M13 2L3 14h9l-1 8 10-12h-9z", false)),
        "shield" to listOf(P("M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z", false)),
        "key" to listOf(P("M7.8 6.5a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z", false), P("M10.9 6.2a1.1 1.1 0 1 0 2.2 0a1.1 1.1 0 1 0 -2.2 0z", false), P("M12 10.7V21.5", false), P("M12 17h3", false), P("M12 20h2.5", false)),
        "shot" to listOf(P("M8 3H5a2 2 0 0 0-2 2v3", false), P("M21 8V5a2 2 0 0 0-2-2h-3", false), P("M16 21h3a2 2 0 0 0 2-2v-3", false), P("M3 16v3a2 2 0 0 0 2 2h3", false)),
        "camera" to listOf(P("M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z", false), P("M8 13a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", false)),
        "monitor" to listOf(P("M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2z", false), P("M8 21h8", false), P("M12 17v4", false)),
        "undo" to listOf(P("M9 14L4 9l5-5", false), P("M4 9h10.5a5.5 5.5 0 0 1 0 11H11", false)),
        "redo" to listOf(P("M1 4v6h6", false), P("M3.51 15a9 9 0 1 0 2.13-9.36L1 10", false)),
        "search" to listOf(P("M4.0 10.5a6.5 6.5 0 1 0 13.0 0a6.5 6.5 0 1 0 -13.0 0z", false), P("M15.5 15.5L21 21", false)),
        "spark" to listOf(P("M12 2l2.4 7.6L22 12l-7.6 2.4L12 22l-2.4-7.6L2 12l7.6-2.4z", false)),
        "send" to listOf(P("M22 2L11 13", false), P("M22 2l-7 20-4-9-9-4z", false)),
        "move" to listOf(P("M5 9l-3 3 3 3", false), P("M9 5l3-3 3 3", false), P("M15 19l-3 3-3-3", false), P("M19 9l3 3-3 3", false), P("M2 12h20", false), P("M12 2v20", false)),
        "info" to listOf(P("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", false), P("M12 16v-4", false), P("M12 8h.01", false)),
        "clock" to listOf(P("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", false), P("M12 6v6l4 2", false)),
        "hour" to listOf(P("M5 22h14", false), P("M5 2h14", false), P("M17 22v-4.172a2 2 0 0 0-.586-1.414L12 12l-4.414 4.414A2 2 0 0 0 7 17.828V22", false), P("M7 2v4.172a2 2 0 0 0 .586 1.414L12 12l4.414-4.414A2 2 0 0 0 17 6.172V2", false)),
        "power" to listOf(P("M18.36 6.64a9 9 0 1 1-12.73 0", false), P("M12 2v10", false)),
        "kbd" to listOf(P("M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2z", false), P("M6 8h.01", false), P("M10 8h.01", false), P("M14 8h.01", false), P("M18 8h.01", false), P("M8 12h.01", false), P("M12 12h.01", false), P("M16 12h.01", false), P("M7 16h10", false)),
        "glasses" to listOf(P("M2 15a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", false), P("M14 15a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", false), P("M14 15a2 2 0 0 0-4 0", false), P("M2.5 13L5 7c.7-1.3 1.4-2 3-2", false), P("M21.5 13L19 7c-.7-1.3-1.5-2-3-2", false)),
        "alert" to listOf(P("M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z", false), P("M12 9v4", false), P("M12 17h.01", false)),
        "link" to listOf(P("M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71", false), P("M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71", false)),
        "signal" to listOf(P("M4 20v-3", false), P("M8 20v-5", false), P("M12 20v-8", false), P("M16 20V9", false), P("M20 20V4", false)),
        "copy" to listOf(P("M15 9V3H3v12h6", false), P("M10.5 9h9.0a1.5 1.5 0 0 1 1.5 1.5v9.0a1.5 1.5 0 0 1 -1.5 1.5h-9.0a1.5 1.5 0 0 1 -1.5 -1.5v-9.0a1.5 1.5 0 0 1 1.5 -1.5z", false)),
        "grip" to listOf(P("M21 15l-6 6", false), P("M21 9L9 21", false)),
        "chevd" to listOf(P("M6 9l6 6 6-6", false)),
        "chevu" to listOf(P("M18 15l-6-6-6 6", false)),
        "trash" to listOf(P("M3 6h18", false), P("M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2", false), P("M10 11v6", false), P("M14 11v6", false)),
        "mouse" to listOf(P("M12 2h0a7 7 0 0 1 7 7v6a7 7 0 0 1 -7 7h0a7 7 0 0 1 -7 -7v-6a7 7 0 0 1 7 -7z", false), P("M12 6v4", false)),
        "gamepad" to listOf(P("M6 11h4", false), P("M8 9v4", false), P("M15 12h.01", false), P("M18 10h.01", false), P("M17.32 5H6.68a4 4 0 0 0-3.978 3.59C2.604 9.416 2 14.456 2 16a3 3 0 0 0 3 3c1 0 1.5-.5 2-1l1.414-1.414A2 2 0 0 1 9.828 16h4.344a2 2 0 0 1 1.414.586L17 18c.5.5 1 1 2 1a3 3 0 0 0 3-3c0-1.545-.604-6.584-.685-7.258A4 4 0 0 0 17.32 5z", false)),
        "film" to listOf(P("M4.2 2h15.6a2.2 2.2 0 0 1 2.2 2.2v15.6a2.2 2.2 0 0 1 -2.2 2.2h-15.6a2.2 2.2 0 0 1 -2.2 -2.2v-15.6a2.2 2.2 0 0 1 2.2 -2.2z", false), P("M7 2v20", false), P("M17 2v20", false), P("M2 12h20", false), P("M2 7h5", false), P("M2 17h5", false), P("M17 17h5", false), P("M17 7h5", false)),
        "sort" to listOf(P("M12 4v16", false), P("M8.5 7.5L12 4l3.5 3.5", false), P("M8.5 16.5L12 20l3.5-3.5", false)),
        "sun" to listOf(P("M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", false), P("M12 2.5v2", false), P("M12 19.5v2", false), P("M4.9 4.9l1.4 1.4", false), P("M17.7 17.7l1.4 1.4", false), P("M2.5 12h2", false), P("M19.5 12h2", false), P("M4.9 19.1l1.4-1.4", false), P("M17.7 6.3l1.4-1.4", false)),
        "moon" to listOf(P("M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z", false)),
        "rotcw" to listOf(P("M23 4v6h-6", false), P("M20.49 15a9 9 0 1 1-2.12-9.36L23 10", false)),
        "redo2" to listOf(P("M15 14l5-5-5-5", false), P("M20 9H9.5a5.5 5.5 0 0 0 0 11H13", false))
    )

    /** Mã ký tự -> tên icon. */
    private val glyphs: Map<Int, String> = mapOf(
        0x2190 to "left",  // left
        0x2192 to "right",  // right
        0x2191 to "up",  // up
        0x2193 to "down",  // down
        0x2197 to "ne",  // ne
        0x2198 to "se",  // se
        0x2199 to "sw",  // sw
        0x2196 to "nw",  // nw
        0x2715 to "x",  // x
        0x2713 to "check",  // check
        0xFF0B to "plus",  // plus
        0x2302 to "home",  // home
        0x2710 to "edit",  // edit
        0x270E to "edit",  // edit
        0x25B6 to "play",  // play
        0x25B7 to "play",  // play
        0x25C0 to "playl",  // playl
        0x25CF to "dot",  // dot
        0x25CB to "ring",  // ring
        0x25A0 to "stop",  // stop
        0x23F9 to "stop",  // stop
        0x21E9 to "dl",  // dl
        0x21EA to "ul",  // ul
        0x1F4BE to "save",  // save
        0x1F4C1 to "folder",  // folder
        0x25D0 to "contrast",  // contrast
        0x25C9 to "target",  // target
        0x25CE to "cross",  // cross
        0x2630 to "menu",  // menu
        0x25A4 to "layout",  // layout
        0x25A6 to "grid",  // grid
        0x1F4B3 to "card",  // card
        0x1F4CC to "pin",  // pin
        0x2316 to "mappin",  // mappin
        0x25C7 to "layers",  // layers
        0x25C6 to "bag",  // bag
        0x25C8 to "leaf",  // leaf
        0x21C4 to "repeat",  // repeat
        0x266B to "music",  // music
        0x266A to "vol",  // vol
        0x1F50A to "vol",  // vol
        0x266C to "mic",  // mic
        0x1F3A4 to "mic",  // mic
        0x26A5 to "users",  // users
        0x2606 to "star",  // star
        0x2605 to "starf",  // starf
        0x2699 to "gear",  // gear
        0x26A1 to "zap",  // zap
        0x2691 to "shield",  // shield
        0x26BF to "key",  // key
        0x25EB to "shot",  // shot
        0x2702 to "shot",  // shot
        0x1F4F7 to "camera",  // camera
        0x25AD to "monitor",  // monitor
        0x21A9 to "undo",  // undo
        0x21BA to "redo",  // redo
        0x2315 to "search",  // search
        0x2726 to "spark",  // spark
        0x27A4 to "send",  // send
        0x2725 to "move",  // move
        0x24D8 to "info",  // info
        0x25F7 to "clock",  // clock
        0x25F4 to "clock",  // clock
        0x23F3 to "hour",  // hour
        0x23FB to "power",  // power
        0x2328 to "kbd",  // kbd
        0x1F576 to "glasses",  // glasses
        0x26A0 to "alert",  // alert
        0x26AF to "link",  // link
        0x25A5 to "signal",  // signal
        0x2750 to "copy",  // copy
        0x25E2 to "grip",  // grip
        0x25BC to "chevd",  // chevd
        0x25BE to "chevd",  // chevd
        0x25B2 to "chevu",  // chevu
        0x25B4 to "chevu",  // chevu
        0x232B to "trash",  // trash
        0x1F5B1 to "mouse",  // mouse
        0x1F3AE to "gamepad",  // gamepad
        0x1F3AC to "film",  // film
        0x2195 to "sort",  // sort
        0x21C5 to "sort",  // sort
        0x263C to "sun",  // sun
        0x263E to "moon",  // moon
        0x21BB to "rotcw",  // rotcw
        0x21B7 to "redo2",  // redo2
        0x21B6 to "undo",  // undo
        0x1F4BB to "monitor",  // monitor
        0x1F9F9 to "trash",  // trash
    )

    private val cache = HashMap<String, List<Pair<Path, Boolean>>>()

    private fun parts(name: String): List<Pair<Path, Boolean>>? {
        cache[name]?.let { return it }
        val src = defs[name] ?: return null
        val out = ArrayList<Pair<Path, Boolean>>()
        for (p in src) {
            try { out.add(Pair(PathParser.createPathFromPathData(p.d), p.fill)) } catch (e: Exception) { }
        }
        cache[name] = out
        return out
    }

    private fun isArrow(cp: Int) = cp == 0x2190 || cp == 0x2192 || cp == 0x2191 || cp == 0x2193

    /** Mũi tên đơn chỉ đổi khi nó đứng làm nút/nhãn (đầu hoặc cuối chữ, hoặc trước con số); còn "A → B" giữa câu thì giữ nguyên. */
    private fun arrowOk(s: CharSequence, i: Int, end: Int): Boolean {
        var a = i - 1
        while (a >= 0 && s[a].isWhitespace()) a--
        if (a < 0) return true
        var b = end
        while (b < s.length && s[b].isWhitespace()) b++
        if (b >= s.length) return true
        return end < s.length && s[end].isDigit()
    }

    fun cs(src: CharSequence): CharSequence = convert(src) ?: src

    fun convert(src: CharSequence?, force: Boolean = false): CharSequence? {
        if (src == null || src.isEmpty()) return src
        if (src.length == 2 && src[0] == 'I' && src[1] == 'I') {
            val sb = SpannableStringBuilder(src)
            sb.setSpan(IconSpan("pause"), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return sb
        }
        var any = false
        for (k in 0 until src.length) { if (src[k].code >= 0x2190) { any = true; break } }
        if (!any) return src
        var sb: SpannableStringBuilder? = null
        var i = 0
        while (i < src.length) {
            val cp = Character.codePointAt(src, i)
            val n = Character.charCount(cp)
            val name = glyphs[cp]
            var end = i + n
            while (end < src.length && (src[end] == '\uFE0E' || src[end] == '\uFE0F')) end++
            if (name != null && (force || !isArrow(cp) || arrowOk(src, i, end))) {
                if (sb == null) sb = SpannableStringBuilder(src)
                sb.setSpan(IconSpan(name), i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            i = end
        }
        return sb ?: src
    }

    /** Vẽ icon (rộng 1,2 lần cỡ chữ) bắt đầu từ x, căn giữa theo chiều dọc tại cy. */
    fun drawIcon(canvas: Canvas, name: String, x: Float, cy: Float, paint: Paint) {
        val ps = parts(name) ?: return
        val w = paint.textSize * 1.2f
        val size = paint.textSize * 1.1f
        val sc = size / 24f
        val outline = paint.style != Paint.Style.FILL
        val p = Paint(paint)
        p.isFakeBoldText = false
        p.isAntiAlias = true
        p.strokeWidth = if (outline) 1.7f + paint.strokeWidth / sc else 1.7f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        canvas.save()
        canvas.translate(x + (w - size) / 2f, cy - size / 2f)
        canvas.scale(sc, sc)
        for (pr in ps) {
            p.style = if (pr.second && !outline) Paint.Style.FILL else Paint.Style.STROKE
            canvas.drawPath(pr.first, p)
        }
        canvas.restore()
    }

    private fun pieces(s: String, f: (String, String?) -> Unit) {
        var start = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            var end = i + Character.charCount(cp)
            while (end < s.length && (s[end] == '\uFE0E' || s[end] == '\uFE0F')) end++
            val name = glyphs[cp]
            if (name != null) {
                if (i > start) f(s.substring(start, i), null)
                f(s.substring(i, end), name)
                start = end
            }
            i = end
        }
        if (start < s.length) f(s.substring(start), null)
    }

    /** Đo chiều rộng chữ có icon, dùng cho chữ vẽ bằng Canvas (paint căn trái). */
    fun measure(s: String, paint: Paint): Float {
        var w = 0f
        pieces(s) { t, ic -> w += if (ic != null) paint.textSize * 1.2f else paint.measureText(t) }
        return w
    }

    /** Vẽ chữ có icon bằng Canvas, thay cho canvas.drawText (paint căn trái). */
    fun draw(cv: Canvas, s: String, x: Float, y: Float, paint: Paint) {
        var cx = x
        val m = paint.fontMetrics
        pieces(s) { t, ic ->
            if (ic != null) {
                drawIcon(cv, ic, cx, y + (m.ascent + m.descent) / 2f, paint)
                cx += paint.textSize * 1.2f
            } else {
                cv.drawText(t, cx, y, paint)
                cx += paint.measureText(t)
            }
        }
    }

    private class IconSpan(val name: String) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            if (fm != null) paint.getFontMetricsInt(fm)
            return (paint.textSize * 1.2f).toInt()
        }

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val m = paint.fontMetrics
            drawIcon(canvas, name, x, y + (m.ascent + m.descent) / 2f, paint)
        }
    }
}

/** Thay cho android.widget.TextView trong toàn package: tự đổi ký tự icon trong chữ thành icon nét mảnh. */
open class TextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle
) : android.widget.TextView(context, attrs, defStyleAttr) {
    override fun setText(text: CharSequence?, type: android.widget.TextView.BufferType?) {
        super.setText(Ic.convert(text), type)
    }
}
